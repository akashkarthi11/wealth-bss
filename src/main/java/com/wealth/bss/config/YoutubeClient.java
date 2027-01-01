package com.wealth.bss.config;

import java.net.URLEncoder;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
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
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.constants.WealthServiceConstants;

// YouTube Data API reads for Video ideas: a search, the videos' titles and views, the channels' subscribers. Public figures only; nothing about any user is sent.
// The key goes in the X-Goog-Api-Key header, never in the address, and is never logged. Every call is counted once as outside usage (provider youtube-data).
// access() asks Google whether a channel's kept sign-in still works; the sign-in and the token it gives are never logged.
// The calls that take a token act for the channel itself: open an upload, read an own video, playlist, first comment. An upload address is never logged.
// The channel's own numbers (search phrases, origins of views) come from YouTube Analytics with a token that has the numbers right.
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
	private static final String AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth";
	// What Connect with Google asks for: upload, manage (captions, playlists, comments) and the channel's numbers.
	private static final String CONNECT_SCOPE = "https://www.googleapis.com/auth/youtube.upload https://www.googleapis.com/auth/youtube.force-ssl https://www.googleapis.com/auth/yt-analytics.readonly";
	// Google's words for a sign-in that is over: ended or taken back, or its client is gone.
	private static final Set<String> SIGNIN_OVER = Set.of("invalid_grant", "invalid_client", "unauthorized_client", "deleted_client");

	private static final String GOOGLE_API = "https://www.googleapis.com";
	private static final String UPLOAD = "/upload/youtube/v3";
	private static final String ANALYTICS_API = "https://youtubeanalytics.googleapis.com";
	private static final String REPORTS = "/v2/reports";
	private static final Pattern OWN_CHANNEL_ID = Pattern.compile("^UC[A-Za-z0-9_-]{22}$");
	// YouTube gives at most this many search phrases in one answer.
	private static final int SEARCH_ROWS_MAX = 25;
	private static final String JSON_TYPE = "application/json; charset=UTF-8";
	// YouTube's category "Education", as every video of the laptop's maker has.
	private static final String CATEGORY = "27";
	private static final int RESUME_INCOMPLETE = 308;
	private static final int NOT_FOUND = 404;
	private static final int GONE = 410;
	private static final int DESCRIPTION_BYTES = 5000;
	private static final Pattern REASON = Pattern.compile("^[A-Za-z]{1,40}$");
	private static final Pattern LANGUAGE = Pattern.compile("^[a-z]{2}$");
	private static final Pattern PLAYLIST_ID = Pattern.compile("^[A-Za-z0-9_-]{10,60}$");
	private static final Set<String> IMAGE_TYPES = Set.of("image/png", "image/jpeg");
	public static final Set<String> VIDEO_TYPES = Set.of("video/mp4", "video/quicktime", "video/webm", "video/x-matroska");
	private static final ObjectMapper JSON = new ObjectMapper();

	private final ExternalApiCaller caller;
	private final String tokenUrl;
	private final String apiRoot;
	private final String analyticsRoot;

	public YoutubeClient() {
		this(new ExternalApiCaller(null));
	}

	@Autowired
	public YoutubeClient(ExternalApiCaller caller) {
		this(caller, TOKEN_URL, GOOGLE_API);
	}

	// A test points the sign-in address at a local server.
	YoutubeClient(ExternalApiCaller caller, String tokenUrl) {
		this(caller, tokenUrl, GOOGLE_API);
	}

	// A test points the calls made with a token at a local server too.
	YoutubeClient(ExternalApiCaller caller, String tokenUrl, String apiRoot) {
		this(caller, tokenUrl, apiRoot, ANALYTICS_API);
	}

	// And the reads of the channel's own numbers.
	YoutubeClient(ExternalApiCaller caller, String tokenUrl, String apiRoot, String analyticsRoot) {
		this.caller = caller;
		this.tokenUrl = tokenUrl;
		this.apiRoot = apiRoot;
		this.analyticsRoot = analyticsRoot;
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

	// Google's page where the owner allows the app to act for a channel. Nothing is sent from here; the state comes back with Google's answer.
	public String consentUrl(String clientId, String redirectUri, String state) {
		return consentUrl(clientId, redirectUri, state, CONNECT_SCOPE);
	}

	// The same page asking for other rights (Google's scope addresses, a space between them): the blog's own permission.
	public String consentUrl(String clientId, String redirectUri, String state, String scope) {
		if (blank(clientId) || blank(redirectUri) || blank(state) || blank(scope)) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The Google sign-in is not set up");
		}
		return AUTH_URL + "?client_id=" + encode(clientId) + "&redirect_uri=" + encode(redirectUri) + "&response_type=code&scope=" + encode(scope) + "&access_type=offline&prompt=consent&state=" + encode(state);
	}

	// What Google gives for the one-time code of a connect: the lasting sign-in (empty when Google gave none), a first token and the rights that were allowed.
	public record Granted(String refreshToken, String token, String scope) {

		// The sign-in and the token stay out of any text made from the record.
		@Override
		public String toString() {
			return "Granted[" + scope + "]";
		}
	}

	// Swaps the one-time code of a connect for a sign-in. Never tried twice: Google takes a code once.
	public Granted exchange(String clientId, String clientSecret, String redirectUri, String code) {
		if (blank(clientId) || blank(clientSecret) || blank(redirectUri) || blank(code)) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The Google sign-in is not set up");
		}
		String form = "client_id=" + encode(clientId) + "&client_secret=" + encode(clientSecret) + "&redirect_uri=" + encode(redirectUri) + "&code=" + encode(code) + "&grant_type=authorization_code";
		HttpRequest request = ExternalApiCaller.request(ExternalApiCaller.root(LABEL, tokenUrl)).header("Content-Type", "application/x-www-form-urlencoded").POST(BodyPublishers.ofString(form)).build();
		return caller.send(new ExternalApiCaller.Call(WealthServiceConstants.YOUTUBE_PROVIDER, LABEL, "token.connect", request, false), reply -> {
			int status = reply.status();
			if (!reply.ok()) {
				throw new ExternalApiException(status == TOO_MANY ? Code.SLOW_DOWN : status >= 500 ? Code.REMOTE_ERROR : Code.REFUSED, status, "Google answered HTTP " + status + " to the YouTube connect");
			}
			JsonNode answer = reply.json();
			String token = answer.path("access_token").asText("");
			if (token.isEmpty()) {
				throw new ExternalApiException(Code.MAPPING_FAILED, status, "Google sent an answer that could not be read");
			}
			return new Granted(answer.path("refresh_token").asText(""), token, answer.path("scope").asText(""));
		});
	}

	// The YouTube channel a sign-in acts for.
	public record OwnChannel(String id, String title) {
	}

	// The channel the token acts for; null when the Google account has no YouTube channel. CONFIG_ERROR when the YouTube Data API is off for the app's Google project.
	public OwnChannel ownChannel(String token) {
		HttpRequest request = signed(API + "/channels?part=snippet&mine=true", token).GET().build();
		return caller.send(new ExternalApiCaller.Call(WealthServiceConstants.YOUTUBE_PROVIDER, LABEL, "channels.mine", request, true), reply -> {
			if (!reply.ok()) {
				JsonNode error = reply.json().path("error");
				Set<String> reasons = new HashSet<>();
				error.path("errors").forEach(one -> reasons.add(one.path("reason").asText("")));
				error.path("details").forEach(one -> reasons.add(one.path("reason").asText("")));
				if (reply.status() == FORBIDDEN && reasons.stream().anyMatch(OFF_REASONS::contains)) {
					throw new ExternalApiException(Code.CONFIG_ERROR, reply.status(), "YouTube Data API is not switched on for the app's Google project");
				}
				throw signedRefusal(reply);
			}
			JsonNode item = reply.json().path("items").path(0);
			String id = item.path("id").asText("");
			return id.isEmpty() ? null : new OwnChannel(id, item.path("snippet").path("title").asText(""));
		});
	}

	// One video as YouTube lists it; views is 0 when YouTube hides the count.
	public record Video(String id, String title, String channelId, String channel, Instant publishedAt, long views) {
	}

	// The channel's public videos added up; videos = how many YouTube showed (a private one is not shown to a key).
	public record Totals(int videos, long views, long likes, long comments, String channelId) {
	}

	// The ids of the videos YouTube finds most fitting for the words, published after the time given: in the country (two letters, such as IN), 4 to 20 minutes long (so no Shorts), at most max (50 at most).
	public List<String> search(String baseUrl, String key, String query, Instant publishedAfter, int max, String country) {
		String url = root(baseUrl, key) + API + "/search?part=id&type=video&videoDuration=medium&order=relevance&regionCode=" + encode(country) + "&maxResults=" + Math.max(1, Math.min(PAGE, max))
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

	// A title and description in one language.
	public record Text(String title, String description) {
	}

	// What a new video is opened with. language = the language of the sound; texts = title and description in other languages, by language code.
	// bytes = the size of the file (0 = not said); fileType such as video/mp4.
	public record NewVideo(String title, String description, List<String> tags, String language, Instant publishAt, Map<String, Text> texts, long bytes, String fileType) {
	}

	// A video as the channel that owns it sees it; publishAt is null when no public time is set.
	public record OwnVideo(String id, String channelId, String title, String privacy, Instant publishAt, String uploadStatus) {
	}

	// What an upload address says: still waiting for the file, done (with the video's id), or no longer there.
	public record Session(State state, String videoId) {

		public enum State {
			WAITING, DONE, GONE
		}
	}

	// How far a file sent to an upload address is. have: the bytes YouTube holds.
	public record Sent(Session.State state, long have, String videoId) {
	}

	private static final Pattern RANGE = Pattern.compile("^bytes=0-(\\d+)$");
	private static final int PIECE_SECONDS = 300;
	private final HttpClient uploader = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NEVER).build();

	// Sends the next bytes of a file of this size to its upload address; no bytes = only asks how far it is. No sign-in is sent: the address is the proof.
	public Sent send(String address, byte[] bytes, long offset, long total) {
		String root = ExternalApiCaller.root(LABEL, apiRoot) + UPLOAD + "/videos?";
		if (address == null || !address.startsWith(root) || total < 1 || offset < 0 || offset + bytes.length > total) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The upload address is not usable");
		}
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofSeconds(PIECE_SECONDS)).header("Accept", JSON_TYPE);
		if (bytes.length == 0) {
			request.header("Content-Range", "bytes */" + total).PUT(BodyPublishers.noBody());
		} else {
			request.header("Content-Range", "bytes " + offset + "-" + (offset + bytes.length - 1) + "/" + total).PUT(BodyPublishers.ofByteArray(bytes));
		}
		HttpResponse<String> reply;
		try {
			reply = uploader.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		} catch (java.io.IOException e) {
			throw new ExternalApiException(Code.UNREACHABLE, "YouTube could not be reached for the upload");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new ExternalApiException(Code.TIMEOUT, "The upload was stopped");
		}
		int status = reply.statusCode();
		if (status == RESUME_INCOMPLETE) {
			java.util.regex.Matcher range = RANGE.matcher(reply.headers().firstValue("Range").orElse(""));
			return new Sent(Session.State.WAITING, range.matches() ? Long.parseLong(range.group(1)) + 1 : 0, null);
		}
		if (status == NOT_FOUND || status == GONE) {
			return new Sent(Session.State.GONE, 0, null);
		}
		if (status / 100 != 2) {
			throw new ExternalApiException(ExternalApiCaller.codeOf(status), status, "YouTube answered HTTP " + status + " for the upload");
		}
		try {
			String id = JSON.readTree(reply.body()).path("id").asText("");
			if (VIDEO_ID.matcher(id).matches()) {
				return new Sent(Session.State.DONE, total, id);
			}
		} catch (java.io.IOException e) {
			// Falls through to the refusal below.
		}
		throw new ExternalApiException(Code.MAPPING_FAILED, status, "YouTube sent an answer that could not be read");
	}

	// Opens an upload for a video that is always Private, with the time YouTube makes it public. Returns the address the file is sent to.
	// Sending to that address needs no sign-in (seen 2026-12-28): the address itself is the proof, so it is handed out and never logged.
	public String openVideo(String token, NewVideo video) {
		return openVideo(token, video, false);
	}

	// aiMark tells YouTube the video has AI-made content that looks real; YouTube then shows its own label.
	public String openVideo(String token, NewVideo video, boolean aiMark) {
		if (video == null || video.publishAt() == null || blank(video.title()) || blank(video.description()) || !language(video.language()) || !VIDEO_TYPES.contains(video.fileType())) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The video's details are not complete");
		}
		ObjectNode body = JSON.createObjectNode();
		ObjectNode snippet = body.putObject("snippet").put("title", video.title()).put("description", video.description()).put("categoryId", CATEGORY)
				.put("defaultLanguage", video.language()).put("defaultAudioLanguage", video.language());
		ArrayNode tags = snippet.putArray("tags");
		(video.tags() == null ? List.<String>of() : video.tags()).forEach(tags::add);
		ObjectNode status = body.putObject("status").put("privacyStatus", "private").put("selfDeclaredMadeForKids", false).put("publishAt", video.publishAt().truncatedTo(ChronoUnit.SECONDS).toString());
		if (aiMark) {
			status.put("containsSyntheticMedia", true);
		}
		boolean translated = video.texts() != null && !video.texts().isEmpty();
		if (translated) {
			ObjectNode texts = body.putObject("localizations");
			video.texts().forEach((code, text) -> {
				if (!language(code) || text == null || blank(text.title()) || blank(text.description())) {
					throw new ExternalApiException(Code.CONFIG_ERROR, "The video's details are not complete");
				}
				texts.putObject(code).put("title", text.title()).put("description", text.description());
			});
		}
		HttpRequest.Builder request = signed(UPLOAD + "/videos?uploadType=resumable&part=snippet,status" + (translated ? ",localizations" : ""), token).header("Content-Type", JSON_TYPE)
				.header("X-Upload-Content-Type", video.fileType());
		if (video.bytes() > 0) {
			request.header("X-Upload-Content-Length", String.valueOf(video.bytes()));
		}
		return open("videos.insert", request.POST(BodyPublishers.ofString(body.toString())).build());
	}

	// Opens an upload for the thumbnail of an own video; the address the picture is sent to.
	public String openThumbnail(String token, String videoId, String imageType) {
		if (!IMAGE_TYPES.contains(imageType)) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "A thumbnail is a PNG or JPG picture");
		}
		HttpRequest request = signed(UPLOAD + "/thumbnails/set?uploadType=resumable&videoId=" + videoId(videoId), token).header("X-Upload-Content-Type", imageType).POST(BodyPublishers.noBody()).build();
		return open("thumbnails.set", request);
	}

	// Opens an upload for a captions file (SRT) of an own video in one language; the address the file is sent to.
	public String openCaptions(String token, String videoId, String language) {
		if (!language(language)) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The captions language is not usable");
		}
		ObjectNode body = JSON.createObjectNode();
		body.putObject("snippet").put("videoId", videoId(videoId)).put("language", language).put("name", "").put("isDraft", false);
		HttpRequest request = signed(UPLOAD + "/captions?uploadType=resumable&part=snippet", token).header("Content-Type", JSON_TYPE).header("X-Upload-Content-Type", "application/octet-stream")
				.POST(BodyPublishers.ofString(body.toString())).build();
		return open("captions.insert", request);
	}

	// Asks a video's upload address how far it is. No sign-in is sent: the address is the proof.
	public Session session(String address) {
		String root = ExternalApiCaller.root(LABEL, apiRoot) + UPLOAD + "/videos?";
		if (address == null || !address.startsWith(root)) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The upload address is not usable");
		}
		HttpRequest request = ExternalApiCaller.request(address).header("Content-Range", "bytes */*").PUT(BodyPublishers.noBody()).build();
		return caller.send(new ExternalApiCaller.Call(WealthServiceConstants.YOUTUBE_PROVIDER, LABEL, "upload.status", request, true), reply -> {
			int status = reply.status();
			if (status == RESUME_INCOMPLETE) {
				return new Session(Session.State.WAITING, null);
			}
			if (status == NOT_FOUND || status == GONE) {
				return new Session(Session.State.GONE, null);
			}
			if (!reply.ok()) {
				throw new ExternalApiException(ExternalApiCaller.codeOf(status), status, "YouTube answered HTTP " + status + " for the upload");
			}
			String id = reply.json().path("id").asText("");
			if (!VIDEO_ID.matcher(id).matches()) {
				throw new ExternalApiException(Code.MAPPING_FAILED, status, "YouTube sent an answer that could not be read");
			}
			return new Session(Session.State.DONE, id);
		});
	}

	// One video as its own channel sees it, private ones too; null when YouTube shows none with that id to this sign-in.
	public OwnVideo video(String token, String videoId) {
		HttpRequest request = signed(API + "/videos?part=snippet,status&id=" + videoId(videoId), token).GET().build();
		JsonNode items = items("videos.own", request, true);
		if (items.isEmpty()) {
			return null;
		}
		JsonNode item = items.get(0);
		JsonNode status = item.path("status");
		return new OwnVideo(item.path("id").asText(""), item.path("snippet").path("channelId").asText(""), item.path("snippet").path("title").asText(""), status.path("privacyStatus").asText(""),
				instant(status.path("publishAt").asText("")), status.path("uploadStatus").asText(""));
	}

	// What adding a line to a video's description did.
	public enum Added {
		ADDED, THERE, TOO_LONG
	}

	// Puts a line after the first paragraph of the description of an own video, in every language it has. An update replaces the whole
	// snippet, so every field that can be changed is sent back. mark = the part that says the line is already there (the link).
	public Added addToDescription(String token, String videoId, String line, String mark) {
		if (blank(line) || blank(mark)) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The line for the description is empty");
		}
		JsonNode items = items("videos.texts", signed(API + "/videos?part=snippet,localizations&id=" + videoId(videoId), token).GET().build(), true);
		if (items.isEmpty()) {
			throw new ExternalApiException(Code.REFUSED, NOT_FOUND, "YouTube shows no such video to this channel");
		}
		JsonNode old = items.get(0).path("snippet");
		if (old.path("description").asText("").contains(mark)) {
			return Added.THERE;
		}
		ObjectNode body = JSON.createObjectNode().put("id", videoId);
		ObjectNode snippet = body.putObject("snippet").put("title", old.path("title").asText("")).put("categoryId", old.path("categoryId").asText(CATEGORY));
		String description = withLine(old.path("description").asText(""), line);
		if (description == null) {
			return Added.TOO_LONG;
		}
		snippet.put("description", description);
		if (old.path("tags").isArray()) {
			snippet.set("tags", old.path("tags"));
		}
		for (String field : List.of("defaultLanguage", "defaultAudioLanguage")) {
			if (!old.path(field).asText("").isEmpty()) {
				snippet.put(field, old.path(field).asText());
			}
		}
		JsonNode texts = items.get(0).path("localizations");
		if (texts.isObject() && !texts.isEmpty()) {
			ObjectNode all = body.putObject("localizations");
			for (Map.Entry<String, JsonNode> one : texts.properties()) {
				String text = withLine(one.getValue().path("description").asText(""), line);
				if (text == null) {
					return Added.TOO_LONG;
				}
				all.putObject(one.getKey()).put("title", one.getValue().path("title").asText("")).put("description", text);
			}
		}
		String part = body.has("localizations") ? "snippet,localizations" : "snippet";
		one("videos.update", signed(API + "/videos?part=" + part, token).header("Content-Type", JSON_TYPE).PUT(BodyPublishers.ofString(body.toString())).build());
		return Added.ADDED;
	}

	// The description with the line as its second paragraph; null when YouTube's limit of 5,000 bytes would be passed.
	private static String withLine(String description, String line) {
		int cut = description.indexOf("\n\n");
		String out = cut < 0 ? description + "\n\n" + line : description.substring(0, cut) + "\n\n" + line + description.substring(cut);
		return out.getBytes(StandardCharsets.UTF_8).length > DESCRIPTION_BYTES ? null : out;
	}

	// The id of the channel's playlist with exactly this title; a public one is made when there is none.
	public String playlist(String token, String title, String description) {
		if (blank(title)) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The playlist has no title");
		}
		for (JsonNode item : items("playlists.list", signed(API + "/playlists?part=snippet&mine=true&maxResults=" + PAGE, token).GET().build(), true)) {
			if (title.equals(item.path("snippet").path("title").asText(""))) {
				return playlistId(item.path("id").asText(""));
			}
		}
		ObjectNode body = JSON.createObjectNode();
		body.putObject("snippet").put("title", title).put("description", description == null ? "" : description);
		body.putObject("status").put("privacyStatus", "public");
		HttpRequest request = signed(API + "/playlists?part=snippet,status", token).header("Content-Type", JSON_TYPE).POST(BodyPublishers.ofString(body.toString())).build();
		return playlistId(one("playlists.insert", request).path("id").asText(""));
	}

	// Puts an own video into an own playlist; false when it was already there.
	public boolean addToPlaylist(String token, String playlistId, String videoId) {
		String list = playlistId(playlistId);
		String video = videoId(videoId);
		if (!items("playlistItems.list", signed(API + "/playlistItems?part=contentDetails&maxResults=1&playlistId=" + list + "&videoId=" + video, token).GET().build(), true).isEmpty()) {
			return false;
		}
		ObjectNode body = JSON.createObjectNode();
		ObjectNode snippet = body.putObject("snippet").put("playlistId", list);
		snippet.putObject("resourceId").put("kind", "youtube#video").put("videoId", video);
		one("playlistItems.insert", signed(API + "/playlistItems?part=snippet", token).header("Content-Type", JSON_TYPE).POST(BodyPublishers.ofString(body.toString())).build());
		return true;
	}

	// Posts a comment as the channel on its own video; the comment's id.
	public String comment(String token, String videoId, String text) {
		if (blank(text)) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The comment is empty");
		}
		ObjectNode body = JSON.createObjectNode();
		body.putObject("snippet").put("videoId", videoId(videoId)).putObject("topLevelComment").putObject("snippet").put("textOriginal", text);
		String id = one("commentThreads.insert", signed(API + "/commentThreads?part=snippet", token).header("Content-Type", JSON_TYPE).POST(BodyPublishers.ofString(body.toString())).build()).path("id").asText("");
		if (id.isBlank()) {
			throw new ExternalApiException(Code.MAPPING_FAILED, "YouTube sent an answer that could not be read");
		}
		return id;
	}

	// One line of a channel's own numbers as YouTube names it: a search phrase or a kind of origin, with its views.
	public record Line(String name, long views) {
	}

	// What people typed into YouTube's search before they watched the channel's videos, most views first; at most max phrases.
	public List<Line> searchTerms(String token, String channelId, LocalDate from, LocalDate to, int max) {
		return report("reports.searches", token, channelId, from, to,
				"&dimensions=insightTrafficSourceDetail&filters=" + encode("insightTrafficSourceType==YT_SEARCH") + "&sort=-views&maxResults=" + Math.max(1, Math.min(max, SEARCH_ROWS_MAX)));
	}

	// The channel's views by where they came from, under YouTube's own names (YT_SEARCH, EXT_URL and so on).
	public List<Line> origins(String token, String channelId, LocalDate from, LocalDate to) {
		return report("reports.origins", token, channelId, from, to, "&dimensions=insightTrafficSourceType");
	}

	// One read of YouTube Analytics for the channel named. Google answers 403 when the sign-in is not that channel's or lacks the numbers right.
	private List<Line> report(String endpoint, String token, String channelId, LocalDate from, LocalDate to, String more) {
		if (blank(token) || channelId == null || !OWN_CHANNEL_ID.matcher(channelId).matches() || from == null || to == null || to.isBefore(from)) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The YouTube numbers cannot be asked for");
		}
		String address = ExternalApiCaller.root(LABEL, analyticsRoot) + REPORTS + "?ids=" + encode("channel==" + channelId) + "&startDate=" + from + "&endDate=" + to + "&metrics=views" + more;
		HttpRequest request = ExternalApiCaller.request(address).header("Authorization", "Bearer " + token).GET().build();
		return caller.send(new ExternalApiCaller.Call(WealthServiceConstants.YOUTUBE_PROVIDER, LABEL, endpoint, request, true), reply -> {
			if (!reply.ok()) {
				throw numbersRefusal(reply);
			}
			JsonNode answer = reply.json();
			// A table without its column names is not YouTube's answer; saving it would empty the lists.
			if (!answer.path("columnHeaders").isArray()) {
				throw new ExternalApiException(Code.MAPPING_FAILED, reply.status(), "YouTube sent an answer that could not be read");
			}
			List<Line> lines = new ArrayList<>();
			// No row is an answer too: nothing was watched that way yet.
			for (JsonNode row : answer.path("rows")) {
				String name = row.path(0).asText("");
				if (!name.isBlank()) {
					lines.add(new Line(name, Math.max(0L, row.path(1).asLong(0L))));
				}
			}
			return lines;
		});
	}

	// Why YouTube Analytics refused; the API switched off in the app's Google project is told apart, the rest as for any call with a token.
	private static ExternalApiException numbersRefusal(ExternalApiCaller.Reply reply) {
		JsonNode error = reply.json().path("error");
		Set<String> reasons = new HashSet<>();
		error.path("errors").forEach(one -> reasons.add(one.path("reason").asText("")));
		error.path("details").forEach(one -> reasons.add(one.path("reason").asText("")));
		if (reply.status() == FORBIDDEN && reasons.stream().anyMatch(OFF_REASONS::contains)) {
			return new ExternalApiException(Code.CONFIG_ERROR, reply.status(), "YouTube Analytics API is not switched on for the app's Google project");
		}
		return signedRefusal(reply);
	}

	// A request that carries the channel's token; a blank token is never sent.
	private HttpRequest.Builder signed(String path, String token) {
		if (blank(token)) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The YouTube sign-in is not usable");
		}
		try {
			return ExternalApiCaller.request(ExternalApiCaller.root(LABEL, apiRoot) + path).header("Authorization", "Bearer " + token);
		} catch (IllegalArgumentException e) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The YouTube sign-in is not usable");
		}
	}

	// Sends an opening call; the upload address YouTube names in its Location header. Never tried twice: each one is counted by YouTube.
	private String open(String endpoint, HttpRequest request) {
		String root = ExternalApiCaller.root(LABEL, apiRoot) + UPLOAD + "/";
		return caller.send(new ExternalApiCaller.Call(WealthServiceConstants.YOUTUBE_PROVIDER, LABEL, endpoint, request, false), reply -> {
			if (!reply.ok()) {
				throw signedRefusal(reply);
			}
			if (reply.location() == null || !reply.location().startsWith(root)) {
				throw new ExternalApiException(Code.MAPPING_FAILED, reply.status(), "YouTube gave no upload address");
			}
			return reply.location();
		});
	}

	// The "items" list of an answer to a call made with a token.
	private JsonNode items(String endpoint, HttpRequest request, boolean retry) {
		return caller.send(new ExternalApiCaller.Call(WealthServiceConstants.YOUTUBE_PROVIDER, LABEL, endpoint, request, retry), reply -> {
			if (!reply.ok()) {
				throw signedRefusal(reply);
			}
			JsonNode items = reply.json().path("items");
			if (!items.isArray()) {
				throw new ExternalApiException(Code.MAPPING_FAILED, reply.status(), "YouTube sent an answer that could not be read");
			}
			return items;
		});
	}

	// The answer to a write made with a token; a write is never tried twice.
	private JsonNode one(String endpoint, HttpRequest request) {
		return caller.send(new ExternalApiCaller.Call(WealthServiceConstants.YOUTUBE_PROVIDER, LABEL, endpoint, request, false), reply -> {
			if (!reply.ok()) {
				throw signedRefusal(reply);
			}
			return reply.json();
		});
	}

	// Why YouTube refused a call made with a token; only the status and the reason code of the answer are read.
	private static ExternalApiException signedRefusal(ExternalApiCaller.Reply reply) {
		int status = reply.status();
		String reason = reply.json().path("error").path("errors").path(0).path("reason").asText("");
		if (status == UNAUTHORIZED) {
			return new ExternalApiException(Code.AUTH_REFUSED, status, "YouTube did not accept the sign-in");
		}
		if (status == TOO_MANY || status == FORBIDDEN && LIMIT_REASONS.contains(reason)) {
			return new ExternalApiException(Code.SLOW_DOWN, status, "YouTube's free daily limit is used up");
		}
		String said = REASON.matcher(reason).matches() ? " (" + reason + ")" : "";
		return new ExternalApiException(status >= 500 ? Code.REMOTE_ERROR : Code.REFUSED, status, "YouTube answered HTTP " + status + said);
	}

	private static String videoId(String id) {
		if (id == null || !VIDEO_ID.matcher(id).matches()) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The video id is not usable");
		}
		return id;
	}

	private static String playlistId(String id) {
		if (id == null || !PLAYLIST_ID.matcher(id).matches()) {
			throw new ExternalApiException(Code.MAPPING_FAILED, "YouTube sent a playlist that could not be read");
		}
		return id;
	}

	private static boolean language(String code) {
		return code != null && LANGUAGE.matcher(code).matches();
	}

	private static boolean blank(String value) {
		return value == null || value.isBlank();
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
