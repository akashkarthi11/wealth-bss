package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.wealth.bss.config.ExternalApiException.Code;

// The calls made with a channel's token are checked against a local server that answers like YouTube; nothing reaches the real one and the token is made up.
class YoutubeClientUploadTest {

	private static final String TOKEN = "made-up-token-for-tests";
	private static final String VIDEO = "abcDEF_123-";
	private static final Instant PUBLIC_AT = Instant.parse("2026-12-29T11:30:00.900Z");
	private static final ObjectMapper JSON = new ObjectMapper();

	// One request as the server saw it.
	private record Seen(String method, String address, String authorization, String range, String uploadType, String uploadLength, String contentType, String body) {
	}

	// What the server answers: status, body and (when not null) a Location header.
	private record Answer(int status, String body, String location) {
	}

	private HttpServer server;
	private String base;
	private YoutubeClient client;
	private final List<Seen> seen = new CopyOnWriteArrayList<>();
	private volatile Function<Seen, Answer> answers = one -> new Answer(200, "{\"items\":[]}", null);

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			Seen one = new Seen(exchange.getRequestMethod(), exchange.getRequestURI().toString(), exchange.getRequestHeaders().getFirst("Authorization"), exchange.getRequestHeaders().getFirst("Content-Range"),
					exchange.getRequestHeaders().getFirst("X-Upload-Content-Type"), exchange.getRequestHeaders().getFirst("X-Upload-Content-Length"), exchange.getRequestHeaders().getFirst("Content-Type"),
					new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			seen.add(one);
			Answer answer = answers.apply(one);
			byte[] bytes = answer.body().getBytes(StandardCharsets.UTF_8);
			if (answer.location() != null) {
				exchange.getResponseHeaders().add("Location", answer.location());
			}
			exchange.sendResponseHeaders(answer.status(), bytes.length == 0 ? -1 : bytes.length);
			if (bytes.length > 0) {
				try (OutputStream out = exchange.getResponseBody()) {
					out.write(bytes);
				}
			}
			exchange.close();
		});
		server.start();
		base = "http://127.0.0.1:" + server.getAddress().getPort();
		client = new YoutubeClient(new ExternalApiCaller(null), base + "/token", base);
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private String sessionAddress() {
		return base + "/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status&upload_id=made-up-session";
	}

	private YoutubeClient.NewVideo video(Map<String, YoutubeClient.Text> texts, long bytes) {
		return new YoutubeClient.NewVideo("PF withdrawal Tamil 2026", "PF withdrawal in 3 steps.\n\n#PF #EPF #Tamil", List.of("pf withdrawal", "epf"), "ta", PUBLIC_AT, texts, bytes, "video/mp4");
	}

	private ExternalApiException refused(int status, String body) {
		answers = one -> new Answer(status, body, null);
		return assertThrows(ExternalApiException.class, () -> client.openVideo(TOKEN, video(Map.of(), 0)));
	}

	@Test
	void anUploadIsOpenedPrivateWithItsPublicTimeAndTheAddressComesBack() throws IOException {
		answers = one -> new Answer(200, "", sessionAddress());
		Map<String, YoutubeClient.Text> texts = new LinkedHashMap<>();
		texts.put("en", new YoutubeClient.Text("PF withdrawal 2026", "How to take out PF."));

		String address = client.openVideo(TOKEN, video(texts, 1048576));

		assertEquals(sessionAddress(), address);
		assertEquals(1, seen.size());
		Seen one = seen.get(0);
		assertEquals("POST", one.method());
		assertEquals("/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status,localizations", one.address());
		assertEquals("Bearer " + TOKEN, one.authorization());
		assertEquals("video/mp4", one.uploadType());
		assertEquals("1048576", one.uploadLength());
		JsonNode body = JSON.readTree(one.body());
		assertEquals("private", body.path("status").path("privacyStatus").asText());
		assertEquals("2026-12-29T11:30:00Z", body.path("status").path("publishAt").asText());
		assertFalse(body.path("status").path("selfDeclaredMadeForKids").asBoolean(true));
		assertEquals("PF withdrawal Tamil 2026", body.path("snippet").path("title").asText());
		assertEquals("27", body.path("snippet").path("categoryId").asText());
		assertEquals("ta", body.path("snippet").path("defaultLanguage").asText());
		assertEquals("ta", body.path("snippet").path("defaultAudioLanguage").asText());
		assertEquals(2, body.path("snippet").path("tags").size());
		assertEquals("PF withdrawal 2026", body.path("localizations").path("en").path("title").asText());
	}

	@Test
	void aVideoInOneLanguageSendsNoOtherTextsAndNoSizeWhenNoneIsSaid() throws IOException {
		answers = one -> new Answer(200, "", sessionAddress());

		client.openVideo(TOKEN, video(Map.of(), 0));

		assertEquals("/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status", seen.get(0).address());
		assertNull(seen.get(0).uploadLength());
		assertTrue(JSON.readTree(seen.get(0).body()).path("localizations").isMissingNode());
	}

	@Test
	void anAnswerWithoutAnAddressOrWithOneElsewhereIsNotUsed() {
		answers = one -> new Answer(200, "", null);
		assertEquals(Code.MAPPING_FAILED, assertThrows(ExternalApiException.class, () -> client.openVideo(TOKEN, video(Map.of(), 0))).code());

		answers = one -> new Answer(200, "", "https://example.com/upload/youtube/v3/videos?upload_id=x");
		assertEquals(Code.MAPPING_FAILED, assertThrows(ExternalApiException.class, () -> client.openVideo(TOKEN, video(Map.of(), 0))).code());
	}

	@Test
	void whyYouTubeRefusedIsToldWithoutTheTokenAndAnOpeningIsNeverTriedTwice() {
		ExternalApiException signin = refused(401, "{\"error\":{\"code\":401,\"errors\":[{\"reason\":\"authError\"}]}}");
		assertEquals(Code.AUTH_REFUSED, signin.code());
		ExternalApiException quota = refused(403, "{\"error\":{\"code\":403,\"errors\":[{\"reason\":\"quotaExceeded\"}]}}");
		assertEquals(Code.SLOW_DOWN, quota.code());
		ExternalApiException right = refused(403, "{\"error\":{\"code\":403,\"errors\":[{\"reason\":\"insufficientPermissions\"}]}}");
		assertEquals(Code.REFUSED, right.code());
		assertEquals("YouTube answered HTTP 403 (insufficientPermissions)", right.getMessage());
		ExternalApiException odd = refused(400, "{\"error\":{\"code\":400,\"errors\":[{\"reason\":\"<script>bad reason</script>\"}]}}");
		assertEquals("YouTube answered HTTP 400", odd.getMessage());
		ExternalApiException down = refused(503, "");
		assertEquals(Code.REMOTE_ERROR, down.code());

		assertEquals(5, seen.size());
		for (ExternalApiException one : List.of(signin, quota, right, odd, down)) {
			assertFalse(one.getMessage().contains(TOKEN));
		}
	}

	@Test
	void incompleteDetailsOrNoTokenSendNothing() {
		YoutubeClient.NewVideo noTime = new YoutubeClient.NewVideo("Title", "Text", List.of(), "ta", null, Map.of(), 0, "video/mp4");
		YoutubeClient.NewVideo noTitle = new YoutubeClient.NewVideo(" ", "Text", List.of(), "ta", PUBLIC_AT, Map.of(), 0, "video/mp4");
		YoutubeClient.NewVideo oddType = new YoutubeClient.NewVideo("Title", "Text", List.of(), "ta", PUBLIC_AT, Map.of(), 0, "text/html");
		YoutubeClient.NewVideo oddLanguage = new YoutubeClient.NewVideo("Title", "Text", List.of(), "tamil", PUBLIC_AT, Map.of(), 0, "video/mp4");
		YoutubeClient.NewVideo emptyText = new YoutubeClient.NewVideo("Title", "Text", List.of(), "ta", PUBLIC_AT, Map.of("en", new YoutubeClient.Text("", "x")), 0, "video/mp4");
		for (YoutubeClient.NewVideo one : List.of(noTime, noTitle, oddType, oddLanguage, emptyText)) {
			assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.openVideo(TOKEN, one)).code());
		}
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.openVideo(" ", video(Map.of(), 0))).code());
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.video(null, VIDEO)).code());
		assertTrue(seen.isEmpty());
	}

	@Test
	void anUploadAddressIsAskedWithoutTheSignin() {
		answers = one -> new Answer(308, "", null);
		assertEquals(YoutubeClient.Session.State.WAITING, client.session(sessionAddress()).state());
		assertEquals("PUT", seen.get(0).method());
		assertEquals("bytes */*", seen.get(0).range());
		assertNull(seen.get(0).authorization());

		answers = one -> new Answer(200, "{\"kind\":\"youtube#video\",\"id\":\"" + VIDEO + "\"}", null);
		YoutubeClient.Session done = client.session(sessionAddress());
		assertEquals(YoutubeClient.Session.State.DONE, done.state());
		assertEquals(VIDEO, done.videoId());

		answers = one -> new Answer(404, "", null);
		assertEquals(YoutubeClient.Session.State.GONE, client.session(sessionAddress()).state());
		answers = one -> new Answer(410, "", null);
		assertEquals(YoutubeClient.Session.State.GONE, client.session(sessionAddress()).state());
	}

	@Test
	void anAddressThatIsNotAnUploadOfThisServerIsNeverCalled() {
		for (String address : new String[] { null, "", "https://example.com/upload/youtube/v3/videos?upload_id=x", base + "/youtube/v3/videos?id=x", base + "/upload/youtube/v3/captions?upload_id=x" }) {
			assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.session(address)).code());
		}
		assertTrue(seen.isEmpty());
	}

	@Test
	void anUploadAddressThatAnswersOddlyIsAFailureNotAVideo() {
		answers = one -> new Answer(200, "{\"id\":\"not a video id\"}", null);
		assertEquals(Code.MAPPING_FAILED, assertThrows(ExternalApiException.class, () -> client.session(sessionAddress())).code());
		answers = one -> new Answer(500, "", null);
		assertEquals(Code.REMOTE_ERROR, assertThrows(ExternalApiException.class, () -> client.session(sessionAddress())).code());
	}

	@Test
	void anOwnVideoIsReadWithItsPrivacyAndPublicTime() {
		answers = one -> new Answer(200, "{\"items\":[{\"id\":\"" + VIDEO + "\",\"snippet\":{\"channelId\":\"UCmadeupchannel000000000\",\"title\":\"PF withdrawal Tamil 2026\"},"
				+ "\"status\":{\"uploadStatus\":\"processed\",\"privacyStatus\":\"private\",\"publishAt\":\"2026-12-29T11:30:00Z\"}}]}", null);

		YoutubeClient.OwnVideo video = client.video(TOKEN, VIDEO);

		assertEquals("GET", seen.get(0).method());
		assertEquals("/youtube/v3/videos?part=snippet,status&id=" + VIDEO, seen.get(0).address());
		assertEquals("Bearer " + TOKEN, seen.get(0).authorization());
		assertEquals(VIDEO, video.id());
		assertEquals("UCmadeupchannel000000000", video.channelId());
		assertEquals("PF withdrawal Tamil 2026", video.title());
		assertEquals("private", video.privacy());
		assertEquals(Instant.parse("2026-12-29T11:30:00Z"), video.publishAt());
		assertEquals("processed", video.uploadStatus());
	}

	@Test
	void aVideoYouTubeDoesNotShowIsNoneAndAPublicOneHasNoPublicTime() {
		assertNull(client.video(TOKEN, VIDEO));

		answers = one -> new Answer(200, "{\"items\":[{\"id\":\"" + VIDEO + "\",\"snippet\":{},\"status\":{\"privacyStatus\":\"public\"}}]}", null);
		YoutubeClient.OwnVideo video = client.video(TOKEN, VIDEO);
		assertEquals("public", video.privacy());
		assertNull(video.publishAt());

		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.video(TOKEN, "not-an-id")).code());
		answers = one -> new Answer(200, "{\"kind\":\"odd\"}", null);
		assertEquals(Code.MAPPING_FAILED, assertThrows(ExternalApiException.class, () -> client.video(TOKEN, VIDEO)).code());
	}

	@Test
	void thumbnailAndCaptionsGetAnAddressEach() throws IOException {
		String thumbnail = base + "/upload/youtube/v3/thumbnails/set?upload_id=made-up-thumb";
		String captions = base + "/upload/youtube/v3/captions?upload_id=made-up-captions";
		answers = one -> new Answer(200, "", one.address().contains("thumbnails") ? thumbnail : captions);

		assertEquals(thumbnail, client.openThumbnail(TOKEN, VIDEO, "image/png"));
		assertEquals(captions, client.openCaptions(TOKEN, VIDEO, "en"));

		assertEquals("/upload/youtube/v3/thumbnails/set?uploadType=resumable&videoId=" + VIDEO, seen.get(0).address());
		assertEquals("image/png", seen.get(0).uploadType());
		assertEquals("Bearer " + TOKEN, seen.get(0).authorization());
		assertEquals("/upload/youtube/v3/captions?uploadType=resumable&part=snippet", seen.get(1).address());
		assertEquals("application/octet-stream", seen.get(1).uploadType());
		JsonNode body = JSON.readTree(seen.get(1).body()).path("snippet");
		assertEquals(VIDEO, body.path("videoId").asText());
		assertEquals("en", body.path("language").asText());
		assertFalse(body.path("isDraft").asBoolean(true));
	}

	@Test
	void anOddPictureTypeLanguageOrVideoIdSendsNothing() {
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.openThumbnail(TOKEN, VIDEO, "image/gif")).code());
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.openThumbnail(TOKEN, "bad id", "image/png")).code());
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.openCaptions(TOKEN, VIDEO, "english")).code());
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.comment(TOKEN, VIDEO, " ")).code());
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.playlist(TOKEN, "", "")).code());
		assertTrue(seen.isEmpty());
	}

	@Test
	void aPlaylistWithTheSameTitleIsUsedAndOneIsMadeWhenThereIsNone() throws IOException {
		answers = one -> "GET".equals(one.method())
				? new Answer(200, "{\"items\":[{\"id\":\"PLmadeup0001\",\"snippet\":{\"title\":\"Other\"}},{\"id\":\"PLmadeup0002\",\"snippet\":{\"title\":\"PF Basics\"}}]}", null)
				: new Answer(200, "{\"id\":\"PLmadeup0003\"}", null);

		assertEquals("PLmadeup0002", client.playlist(TOKEN, "PF Basics", "About PF"));
		assertEquals(1, seen.size());
		assertEquals("/youtube/v3/playlists?part=snippet&mine=true&maxResults=50", seen.get(0).address());

		assertEquals("PLmadeup0003", client.playlist(TOKEN, "Income Tax Basics", "About tax"));
		assertEquals(3, seen.size());
		assertEquals("POST", seen.get(2).method());
		assertEquals("/youtube/v3/playlists?part=snippet,status", seen.get(2).address());
		JsonNode body = JSON.readTree(seen.get(2).body());
		assertEquals("Income Tax Basics", body.path("snippet").path("title").asText());
		assertEquals("public", body.path("status").path("privacyStatus").asText());
	}

	@Test
	void aVideoGoesIntoAPlaylistOnce() throws IOException {
		answers = one -> new Answer(200, "GET".equals(one.method()) ? "{\"items\":[]}" : "{\"id\":\"made-up-item\"}", null);
		assertTrue(client.addToPlaylist(TOKEN, "PLmadeup0002", VIDEO));
		assertEquals("/youtube/v3/playlistItems?part=contentDetails&maxResults=1&playlistId=PLmadeup0002&videoId=" + VIDEO, seen.get(0).address());
		assertEquals("POST", seen.get(1).method());
		JsonNode body = JSON.readTree(seen.get(1).body()).path("snippet");
		assertEquals("PLmadeup0002", body.path("playlistId").asText());
		assertEquals(VIDEO, body.path("resourceId").path("videoId").asText());

		seen.clear();
		answers = one -> new Answer(200, "{\"items\":[{\"id\":\"made-up-item\"}]}", null);
		assertFalse(client.addToPlaylist(TOKEN, "PLmadeup0002", VIDEO));
		assertEquals(1, seen.size());
	}

	@Test
	void theFirstCommentIsPostedOnceAndItsIdComesBack() throws IOException {
		answers = one -> new Answer(200, "{\"id\":\"made-up-comment-id\"}", null);

		assertEquals("made-up-comment-id", client.comment(TOKEN, VIDEO, "Which PF step is unclear?"));

		assertEquals(1, seen.size());
		assertEquals("POST", seen.get(0).method());
		assertEquals("/youtube/v3/commentThreads?part=snippet", seen.get(0).address());
		JsonNode body = JSON.readTree(seen.get(0).body()).path("snippet");
		assertEquals(VIDEO, body.path("videoId").asText());
		assertEquals("Which PF step is unclear?", body.path("topLevelComment").path("snippet").path("textOriginal").asText());

		answers = one -> new Answer(403, "{\"error\":{\"errors\":[{\"reason\":\"commentsDisabled\"}]}}", null);
		ExternalApiException refused = assertThrows(ExternalApiException.class, () -> client.comment(TOKEN, VIDEO, "Which PF step is unclear?"));
		assertEquals("YouTube answered HTTP 403 (commentsDisabled)", refused.getMessage());
		answers = one -> new Answer(200, "{}", null);
		assertEquals(Code.MAPPING_FAILED, assertThrows(ExternalApiException.class, () -> client.comment(TOKEN, VIDEO, "Which PF step is unclear?")).code());
	}

	@Test
	void theAiMarkIsSentOnlyWhenItIsAskedFor() throws IOException {
		answers = one -> new Answer(200, "", sessionAddress());
		client.openVideo(TOKEN, video(new LinkedHashMap<>(), 0), true);
		client.openVideo(TOKEN, video(new LinkedHashMap<>(), 0), false);
		client.openVideo(TOKEN, video(new LinkedHashMap<>(), 0));
		assertTrue(JSON.readTree(seen.get(0).body()).path("status").path("containsSyntheticMedia").asBoolean(false));
		assertEquals("private", JSON.readTree(seen.get(0).body()).path("status").path("privacyStatus").asText());
		assertFalse(JSON.readTree(seen.get(1).body()).path("status").has("containsSyntheticMedia"));
		assertFalse(JSON.readTree(seen.get(2).body()).path("status").has("containsSyntheticMedia"));
	}
}
