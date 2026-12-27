package com.wealth.bss.config;

import java.net.URLEncoder;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.constants.WealthServiceConstants;

// YouTube Data API reads for Video ideas: a search, the videos' titles and views, the channels' subscribers. Public figures only; nothing about any user is sent.
// The key goes in the X-Goog-Api-Key header, never in the address, and is never logged. Every call is counted once as outside usage (provider youtube-data).
// access() asks Google whether a channel's kept sign-in still works; the sign-in and the token it gives are never logged.
@Component
public class YoutubeClient {

	private static final String LABEL = "YouTube";
	private static final String KEY_HEADER = "X-Goog-Api-Key";
	private static final String API = "/youtube/v3";
	private static final int PAGE = 50;
	private static final int UNAUTHORIZED = 401;
	private static final int BAD_REQUEST = 400;
	private static final int FORBIDDEN = 403;
	private static final int TOO_MANY = 429;
	private static final Pattern VIDEO_ID = Pattern.compile("^[A-Za-z0-9_-]{11}$");
	private static final Pattern CHANNEL_ID = Pattern.compile("^[A-Za-z0-9_-]{10,40}$");
	private static final Set<String> KEY_REASONS = Set.of("API_KEY_INVALID", "keyInvalid");
	private static final Set<String> LIMIT_REASONS = Set.of("quotaExceeded", "dailyLimitExceeded", "rateLimitExceeded");
	private static final Set<String> OFF_REASONS = Set.of("accessNotConfigured", "SERVICE_DISABLED");
	private static final String TOKEN_URL = "https://oauth2.googleapis.com/token";
	// Google's words for a sign-in that is over: ended or taken back, or its client is gone.
	private static final Set<String> SIGNIN_OVER = Set.of("invalid_grant", "invalid_client", "unauthorized_client", "deleted_client");

	private final ExternalApiCaller caller;
	private final String tokenUrl;

	public YoutubeClient() {
		this(new ExternalApiCaller(null));
	}

	@Autowired
	public YoutubeClient(ExternalApiCaller caller) {
		this(caller, TOKEN_URL);
	}

	// A test points the sign-in address at a local server.
	YoutubeClient(ExternalApiCaller caller, String tokenUrl) {
		this.caller = caller;
		this.tokenUrl = tokenUrl;
	}

	// What Google gives for a kept sign-in: a short-lived token and the rights it carries (Google's scope addresses, a space between them).
	public record Access(String token, String scope) {

		// The token stays out of any text made from the record.
		@Override
		public String toString() {
			return "Access[" + scope + "]";
		}
	}

	// A fresh token from a channel's kept sign-in. AUTH_REFUSED only when Google says the sign-in is over; any other failure leaves that open.
	public Access access(String clientId, String clientSecret, String refreshToken) {
		if (clientId == null || clientId.isBlank() || clientSecret == null || clientSecret.isBlank() || refreshToken == null || refreshToken.isBlank()) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The YouTube sign-in is not usable");
		}
		String form = "client_id=" + encode(clientId) + "&client_secret=" + encode(clientSecret) + "&refresh_token=" + encode(refreshToken) + "&grant_type=refresh_token";
		HttpRequest request = ExternalApiCaller.request(ExternalApiCaller.root(LABEL, tokenUrl)).header("Content-Type", "application/x-www-form-urlencoded").POST(BodyPublishers.ofString(form)).build();
		return caller.send(new ExternalApiCaller.Call(WealthServiceConstants.YOUTUBE_PROVIDER, LABEL, "token", request, false), reply -> {
			JsonNode answer = reply.json();
			int status = reply.status();
			if (!reply.ok()) {
				if ((status == BAD_REQUEST || status == UNAUTHORIZED) && SIGNIN_OVER.contains(answer.path("error").asText(""))) {
					throw new ExternalApiException(Code.AUTH_REFUSED, status, "Google no longer accepts the YouTube sign-in");
				}
				throw new ExternalApiException(status == TOO_MANY ? Code.SLOW_DOWN : status >= 500 ? Code.REMOTE_ERROR : Code.REFUSED, status, "Google answered HTTP " + status + " to the YouTube sign-in");
			}
			String token = answer.path("access_token").asText("");
			if (token.isEmpty()) {
				throw new ExternalApiException(Code.MAPPING_FAILED, status, "Google sent an answer that could not be read");
			}
			return new Access(token, answer.path("scope").asText(""));
		});
	}

	// One video as YouTube lists it; views is 0 when YouTube hides the count.
	public record Video(String id, String title, String channelId, String channel, Instant publishedAt, long views) {
	}

	// The channel's public videos added up; videos = how many YouTube showed (a private one is not shown to a key).
	public record Totals(int videos, long views, long likes, long comments, String channelId) {
	}

	// The ids of the videos YouTube finds most fitting for the words, published after the time given: India, 4 to 20 minutes long (so no Shorts), at most max (50 at most).
	public List<String> search(String baseUrl, String key, String query, Instant publishedAfter, int max) {
		String url = root(baseUrl, key) + API + "/search?part=id&type=video&videoDuration=medium&order=relevance&regionCode=IN&maxResults=" + Math.max(1, Math.min(PAGE, max))
				+ "&publishedAfter=" + encode(publishedAfter.truncatedTo(ChronoUnit.SECONDS).toString()) + "&q=" + encode(query == null ? "" : query);
		List<String> ids = new ArrayList<>();
		for (JsonNode item : read("search", url, key)) {
			String id = item.path("id").path("videoId").asText("");
			if (VIDEO_ID.matcher(id).matches() && !ids.contains(id)) {
				ids.add(id);
			}
		}
		return ids;
	}

	// Title, channel, day and views of each video, 50 ids a call (every id asked for comes back, so no page size is sent); an id YouTube does not know is left out.
	public List<Video> videos(String baseUrl, String key, List<String> ids) {
		String root = root(baseUrl, key);
		List<String> asked = ids.stream().filter(id -> id != null && VIDEO_ID.matcher(id).matches()).distinct().toList();
		List<Video> result = new ArrayList<>();
		for (int from = 0; from < asked.size(); from += PAGE) {
			String url = root + API + "/videos?part=snippet,statistics&id=" + encode(String.join(",", asked.subList(from, Math.min(asked.size(), from + PAGE))));
			for (JsonNode item : read("videos", url, key)) {
				JsonNode snippet = item.path("snippet");
				Instant published = instant(snippet.path("publishedAt").asText(""));
				String id = item.path("id").asText("");
				if (published != null && VIDEO_ID.matcher(id).matches()) {
					result.add(new Video(id, snippet.path("title").asText(""), snippet.path("channelId").asText(""), snippet.path("channelTitle").asText(""), published,
							count(item.path("statistics").path("viewCount"))));
				}
			}
		}
		return result;
	}

	// Views, likes and comments of all the videos together, 50 ids a call; a hidden count is 0.
	public Totals totals(String baseUrl, String key, List<String> ids) {
		String root = root(baseUrl, key);
		List<String> asked = ids.stream().filter(id -> id != null && VIDEO_ID.matcher(id).matches()).distinct().toList();
		int videos = 0;
		long views = 0;
		long likes = 0;
		long comments = 0;
		String channelId = "";
		for (int from = 0; from < asked.size(); from += PAGE) {
			String url = root + API + "/videos?part=snippet,statistics&id=" + encode(String.join(",", asked.subList(from, Math.min(asked.size(), from + PAGE))));
			for (JsonNode item : read("videos", url, key)) {
				JsonNode statistics = item.path("statistics");
				videos++;
				views += count(statistics.path("viewCount"));
				likes += count(statistics.path("likeCount"));
				comments += count(statistics.path("commentCount"));
				channelId = channelId.isEmpty() ? item.path("snippet").path("channelId").asText("") : channelId;
			}
		}
		return new Totals(videos, views, likes, comments, channelId);
	}

	// Subscribers of each channel, 50 ids a call; 0 when the channel hides the count.
	public Map<String, Long> subscribers(String baseUrl, String key, List<String> channelIds) {
		String root = root(baseUrl, key);
		List<String> asked = channelIds.stream().filter(id -> id != null && CHANNEL_ID.matcher(id).matches()).distinct().toList();
		Map<String, Long> result = new LinkedHashMap<>();
		for (int from = 0; from < asked.size(); from += PAGE) {
			String url = root + API + "/channels?part=statistics&maxResults=" + PAGE + "&id=" + encode(String.join(",", asked.subList(from, Math.min(asked.size(), from + PAGE))));
			for (JsonNode item : read("channels", url, key)) {
				result.put(item.path("id").asText(""), count(item.path("statistics").path("subscriberCount")));
			}
		}
		return result;
	}

	// The address for a call that carries the key: a blank key is never sent.
	private static String root(String baseUrl, String key) {
		if (key == null || key.isBlank()) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The YouTube key is not usable");
		}
		return ExternalApiCaller.root(LABEL, baseUrl);
	}

	// One read with the key in its header; the "items" list of the answer. An answer that is not 2xx is a failure with a plain reason.
	private JsonNode read(String endpoint, String url, String key) {
		HttpRequest request;
		try {
			request = ExternalApiCaller.request(url).header(KEY_HEADER, key).GET().build();
		} catch (IllegalArgumentException e) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The YouTube key is not usable");
		}
		return caller.send(new ExternalApiCaller.Call(WealthServiceConstants.YOUTUBE_PROVIDER, LABEL, endpoint, request, true), reply -> {
			if (!reply.ok()) {
				throw refusal(reply);
			}
			JsonNode items = reply.json().path("items");
			if (!items.isArray()) {
				throw new ExternalApiException(Code.MAPPING_FAILED, reply.status(), "YouTube sent an answer that could not be read");
			}
			return items;
		});
	}

	// Why YouTube refused, in words for the screen; only the reason codes of the answer are read.
	private static ExternalApiException refusal(ExternalApiCaller.Reply reply) {
		int status = reply.status();
		JsonNode error = reply.json().path("error");
		Set<String> reasons = new HashSet<>();
		error.path("errors").forEach(one -> reasons.add(one.path("reason").asText("")));
		error.path("details").forEach(one -> reasons.add(one.path("reason").asText("")));
		if (status == UNAUTHORIZED || status == BAD_REQUEST && reasons.stream().anyMatch(KEY_REASONS::contains)) {
			return new ExternalApiException(Code.AUTH_REFUSED, status, "YouTube refused the key");
		}
		if (status == TOO_MANY || status == FORBIDDEN && reasons.stream().anyMatch(LIMIT_REASONS::contains)) {
			return new ExternalApiException(Code.SLOW_DOWN, status, "YouTube's free daily limit is used up");
		}
		if (status == FORBIDDEN) {
			return new ExternalApiException(Code.AUTH_REFUSED, status,
					reasons.stream().anyMatch(OFF_REASONS::contains) ? "YouTube Data API is not switched on for this key" : "YouTube did not accept the key from this server");
		}
		return new ExternalApiException(ExternalApiCaller.codeOf(status), status, "YouTube answered HTTP " + status);
	}

	private static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8);
	}

	private static Instant instant(String value) {
		try {
			return Instant.parse(value);
		} catch (DateTimeParseException e) {
			return null;
		}
	}

	// YouTube sends counts as text; a missing or odd one is 0.
	private static long count(JsonNode node) {
		try {
			return Math.max(0L, Long.parseLong(node.asText("0").trim()));
		} catch (NumberFormatException e) {
			return 0L;
		}
	}
}
