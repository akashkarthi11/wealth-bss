package com.wealth.bss.config;

import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wealth.bss.config.ExternalApiException.Code;

// Google's Blogger API, called with a token of the blog's own sign-in: the account's blogs, a post as a draft, its schedule and the page views.
// The token comes from YoutubeClient.access: Google's sign-in address is the same for both.
@Component
public class BloggerClient {

	// The right the app asks for: add and change posts of the account's blogs.
	public static final String SCOPE = "https://www.googleapis.com/auth/blogger";
	public static final String PROVIDER = "blogger";
	private static final String LABEL = "Blogger";
	private static final String GOOGLE_API = "https://www.googleapis.com";
	private static final String API = "/blogger/v3";
	private static final String JSON_TYPE = "application/json; charset=UTF-8";
	private static final int UNAUTHORIZED = 401;
	private static final int FORBIDDEN = 403;
	private static final int TOO_MANY = 429;
	private static final int LIVE_PAGE = 50;
	private static final int LIVE_PAGES = 4;
	private static final Pattern ID = Pattern.compile("^[0-9]{1,30}$");
	private static final Pattern REASON = Pattern.compile("^[A-Za-z]{1,40}$");
	private static final Set<String> LIMIT_REASONS = Set.of("quotaExceeded", "dailyLimitExceeded", "rateLimitExceeded", "userRateLimitExceeded");
	private static final Set<String> OFF_REASONS = Set.of("accessNotConfigured", "SERVICE_DISABLED");
	private static final ObjectMapper JSON = new ObjectMapper();

	private final ExternalApiCaller caller;
	private final String apiRoot;

	@Autowired
	public BloggerClient(ExternalApiCaller caller) {
		this(caller, GOOGLE_API);
	}

	// A test points the calls at a local server.
	BloggerClient(ExternalApiCaller caller, String apiRoot) {
		this.caller = caller;
		this.apiRoot = apiRoot;
	}

	public record Blog(String id, String name, String url) {
	}

	// A post as Blogger keeps it. status: DRAFT, SCHEDULED or LIVE. url and onlineAt are null for a draft.
	public record Post(String id, String url, Instant onlineAt, String status) {
	}

	// A post that is online, with its text and topics as Blogger keeps them.
	public record LivePost(String id, String url, String title, String content, List<String> labels) {
	}

	// The blog's online posts, newest first, at most LIVE_PAGES pages of LIVE_PAGE posts.
	public List<LivePost> livePosts(String token, String blogId) {
		List<LivePost> posts = new ArrayList<>();
		String next = "";
		for (int page = 0; page < LIVE_PAGES; page++) {
			String path = "/blogs/" + id(blogId) + "/posts?status=live&fetchBodies=true&orderBy=published&maxResults=" + LIVE_PAGE + (next.isEmpty() ? "" : "&pageToken=" + URLEncoder.encode(next, StandardCharsets.UTF_8));
			JsonNode answer = read("posts.list", signed(path, token).GET().build(), true);
			for (JsonNode item : answer.path("items")) {
				String id = item.path("id").asText("");
				String url = item.path("url").asText("").replaceFirst("^http://", "https://");
				if (ID.matcher(id).matches() && !url.isBlank()) {
					List<String> labels = new ArrayList<>();
					item.path("labels").forEach(label -> labels.add(label.asText("")));
					posts.add(new LivePost(id, url, item.path("title").asText(""), item.path("content").asText(""), labels));
				}
			}
			next = answer.path("nextPageToken").asText("");
			if (next.isEmpty()) {
				break;
			}
		}
		return posts;
	}

	// New text for a post that exists; its title, topics, time and address stay. The answer is the text as Blogger keeps it now.
	public String content(String token, String blogId, String postId, String html) {
		String body = JSON.createObjectNode().put("content", html).toString();
		HttpRequest request = signed("/blogs/" + id(blogId) + "/posts/" + id(postId), token).header("Content-Type", JSON_TYPE).method("PATCH", BodyPublishers.ofString(body)).build();
		return read("posts.patch", request, false).path("content").asText("");
	}

	// The blogs of the signed-in account. CONFIG_ERROR when the Blogger API is off for the app's Google project.
	public List<Blog> blogs(String token) {
		JsonNode answer = read("blogs.list", signed("/users/self/blogs", token).GET().build(), true);
		List<Blog> blogs = new ArrayList<>();
		for (JsonNode item : answer.path("items")) {
			String id = item.path("id").asText("");
			String url = item.path("url").asText("");
			if (ID.matcher(id).matches() && !url.isBlank()) {
				blogs.add(new Blog(id, item.path("name").asText(""), url));
			}
		}
		return blogs;
	}

	// A new post as a draft: nobody sees it until it is scheduled. Never tried twice.
	public Post draft(String token, String blogId, String title, String html, List<String> labels) {
		return post(read("posts.insert", signed("/blogs/" + id(blogId) + "/posts?isDraft=true", token).header("Content-Type", JSON_TYPE).POST(BodyPublishers.ofString(body(title, html, labels))).build(), false));
	}

	// New title, text and topics for a post that exists; its time and address stay.
	public Post change(String token, String blogId, String postId, String title, String html, List<String> labels) {
		HttpRequest request = signed("/blogs/" + id(blogId) + "/posts/" + id(postId), token).header("Content-Type", JSON_TYPE).method("PATCH", BodyPublishers.ofString(body(title, html, labels))).build();
		return post(read("posts.patch", request, false));
	}

	// Puts a draft online at the time given; Blogger does it by itself when the time is ahead.
	public Post schedule(String token, String blogId, String postId, Instant at) {
		String path = "/blogs/" + id(blogId) + "/posts/" + id(postId) + "/publish?publishDate=" + URLEncoder.encode(at.toString(), StandardCharsets.UTF_8);
		return post(read("posts.publish", signed(path, token).POST(BodyPublishers.noBody()).build(), false));
	}

	// All page views of the blog since it began.
	public long pageViews(String token, String blogId) {
		JsonNode count = read("pageviews.get", signed("/blogs/" + id(blogId) + "/pageviews?range=all", token).GET().build(), true).path("counts").path(0).path("count");
		if (!count.asText("").matches("[0-9]{1,18}")) {
			throw new ExternalApiException(Code.MAPPING_FAILED, "Blogger gave no page views");
		}
		return Long.parseLong(count.asText());
	}

	private static String body(String title, String html, List<String> labels) {
		ObjectNode body = JSON.createObjectNode().put("title", title).put("content", html);
		labels.forEach(body.putArray("labels")::add);
		return body.toString();
	}

	private static Post post(JsonNode node) {
		String id = node.path("id").asText("");
		if (!ID.matcher(id).matches()) {
			throw new ExternalApiException(Code.MAPPING_FAILED, "Blogger sent an answer that could not be read");
		}
		String url = node.path("url").asText("");
		return new Post(id, url.isBlank() ? null : url, instant(node.path("published").asText("")), node.path("status").asText(""));
	}

	private static Instant instant(String value) {
		try {
			return value.isBlank() ? null : OffsetDateTime.parse(value).toInstant();
		} catch (DateTimeParseException e) {
			return null;
		}
	}

	private static String id(String id) {
		if (id == null || !ID.matcher(id).matches()) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The blog or post id is not usable");
		}
		return id;
	}

	// A request that carries the blog's token; a blank token is never sent.
	private HttpRequest.Builder signed(String path, String token) {
		if (token == null || token.isBlank()) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The blog sign-in is not usable");
		}
		return ExternalApiCaller.request(ExternalApiCaller.root(LABEL, apiRoot) + API + path).header("Authorization", "Bearer " + token);
	}

	// The answer to a call; only the status and the reason code of a refusal are read.
	private JsonNode read(String endpoint, HttpRequest request, boolean retry) {
		return caller.send(new ExternalApiCaller.Call(PROVIDER, LABEL, endpoint, request, retry), reply -> {
			if (reply.ok()) {
				return reply.json();
			}
			int status = reply.status();
			JsonNode error = reply.json().path("error");
			Set<String> reasons = new HashSet<>();
			error.path("errors").forEach(one -> reasons.add(one.path("reason").asText("")));
			error.path("details").forEach(one -> reasons.add(one.path("reason").asText("")));
			if (status == UNAUTHORIZED) {
				throw new ExternalApiException(Code.AUTH_REFUSED, status, "Blogger did not accept the sign-in");
			}
			if (status == FORBIDDEN && reasons.stream().anyMatch(OFF_REASONS::contains)) {
				throw new ExternalApiException(Code.CONFIG_ERROR, status, "The Blogger API is not switched on for the app's Google project");
			}
			if (status == TOO_MANY || status == FORBIDDEN && reasons.stream().anyMatch(LIMIT_REASONS::contains)) {
				throw new ExternalApiException(Code.SLOW_DOWN, status, "Blogger's limit is used up for now");
			}
			String reason = reasons.stream().filter(one -> REASON.matcher(one).matches()).findFirst().map(one -> " (" + one + ")").orElse("");
			throw new ExternalApiException(status >= 500 ? Code.REMOTE_ERROR : Code.REFUSED, status, "Blogger answered HTTP " + status + reason);
		});
	}
}
