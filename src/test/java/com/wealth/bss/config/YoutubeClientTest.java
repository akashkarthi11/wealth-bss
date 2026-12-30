package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.nexus.service.IfApiUsageService;

// The YouTube calls are checked against a local server that answers like YouTube; nothing here reaches the real one and no real key is used.
class YoutubeClientTest {

	private static final String KEY = "made-up-key-for-tests";
	private static final Instant AFTER = Instant.parse("2026-12-18T01:35:00.250Z");
	// The answer YouTube gives to a key it does not know (seen 2026-12-25), cut to the parts that matter.
	private static final String KEY_REFUSED = "{\"error\":{\"code\":400,\"message\":\"API key not valid. Please pass a valid API key.\",\"errors\":[{\"reason\":\"badRequest\"}],"
			+ "\"status\":\"INVALID_ARGUMENT\",\"details\":[{\"reason\":\"API_KEY_INVALID\"}]}}";

	private HttpServer server;
	private String base;
	private final List<String> addresses = new CopyOnWriteArrayList<>();
	private final List<String> keys = new CopyOnWriteArrayList<>();
	private volatile int code = 200;
	private volatile String answer = "{\"items\":[]}";

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			addresses.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().toString());
			keys.add(String.valueOf(exchange.getRequestHeaders().getFirst("X-Goog-Api-Key")));
			reply(exchange, code, answer);
		});
		server.start();
		base = "http://127.0.0.1:" + server.getAddress().getPort();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private static void reply(HttpExchange exchange, int status, String body) throws IOException {
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", "application/json");
		exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
		if (bytes.length > 0) {
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(bytes);
			}
		}
		exchange.close();
	}

	private ExternalApiException refused(int status, String body) {
		code = status;
		answer = body;
		return assertThrows(ExternalApiException.class, () -> new YoutubeClient().search(base, KEY, "sip", AFTER, 10, "IN"));
	}

	@Test
	void aSearchSendsTheKeyInItsHeaderNeverInTheAddressAndReturnsTheVideoIds() {
		IfApiUsageService usage = mock(IfApiUsageService.class);
		answer = "{\"items\":[{\"id\":{\"kind\":\"youtube#video\",\"videoId\":\"aaaaaaaaaa1\"}},{\"id\":{\"videoId\":\"bbbbbbbbb_-\"}},{\"id\":{\"videoId\":\"aaaaaaaaaa1\"}},"
				+ "{\"id\":{\"videoId\":\"too-short\"}},{\"id\":{\"channelId\":\"UC1234567890\"}}]}";

		List<String> ids = new YoutubeClient(new ExternalApiCaller(usage)).search(base + "/", KEY, "SIP mutual fund & more", AFTER, 10, "IN");

		assertEquals(List.of("aaaaaaaaaa1", "bbbbbbbbb_-"), ids);
		assertEquals(List.of("GET /youtube/v3/search?part=id&type=video&videoDuration=medium&order=relevance&regionCode=IN&maxResults=10&publishedAfter=2026-12-18T01%3A35%3A00Z&q=SIP+mutual+fund+%26+more"), addresses);
		assertEquals(List.of(KEY), keys);
		assertFalse(addresses.get(0).contains(KEY));
		verify(usage).recordExternal(eq("youtube-data"), eq("search"), eq(true), anyLong());
	}

	@Test
	void aSearchNeverAsksForMoreThanFiftyOrFewerThanOne() {
		YoutubeClient client = new YoutubeClient();
		client.search(base, KEY, "sip", AFTER, 500, "IN");
		client.search(base, KEY, null, AFTER, 0, "IN");
		assertTrue(addresses.get(0).contains("&maxResults=50&"));
		assertTrue(addresses.get(1).contains("&maxResults=1&"));
		assertTrue(addresses.get(1).endsWith("&q="));
	}

	@Test
	void videosAreReadWithTheirViewsFiftyIdsACall() {
		IfApiUsageService usage = mock(IfApiUsageService.class);
		answer = "{\"items\":[{\"id\":\"aaaaaaaaaa1\",\"snippet\":{\"title\":\"SIP & FD\",\"channelId\":\"UC1234567890\",\"channelTitle\":\"A channel\",\"publishedAt\":\"2026-12-20T10:00:00Z\"},"
				+ "\"statistics\":{\"viewCount\":\"420000\",\"likeCount\":\"9\"}},"
				+ "{\"id\":\"aaaaaaaaaa2\",\"snippet\":{\"title\":\"Views hidden\",\"channelId\":\"UC1234567890\",\"channelTitle\":\"A channel\",\"publishedAt\":\"2026-12-21T10:00:00Z\"},\"statistics\":{}},"
				+ "{\"id\":\"aaaaaaaaaa3\",\"snippet\":{\"title\":\"No day\",\"publishedAt\":\"soon\"},\"statistics\":{\"viewCount\":\"5\"}},"
				+ "{\"id\":\"aaaaaaaaaa4\",\"snippet\":{\"title\":\"Odd count\",\"publishedAt\":\"2026-12-21T10:00:00Z\"},\"statistics\":{\"viewCount\":\"many\"}}]}";
		List<String> ids = new ArrayList<>();
		for (int i = 10; i < 61; i++) {
			ids.add("vvvvvvvvv" + i);
		}
		ids.add("vvvvvvvvv10");
		ids.add("not an id");
		ids.add(null);

		List<YoutubeClient.Video> videos = new YoutubeClient(new ExternalApiCaller(usage)).videos(base, KEY, ids);

		assertEquals(2, addresses.size(), "51 ids are two calls");
		assertTrue(addresses.get(0).startsWith("GET /youtube/v3/videos?part=snippet,statistics&id=vvvvvvvvv10%2Cvvvvvvvvv11%2C"));
		assertTrue(addresses.get(0).endsWith("%2Cvvvvvvvvv59"));
		assertTrue(addresses.get(1).endsWith("&id=vvvvvvvvv60"));
		assertEquals(List.of(KEY, KEY), keys);
		// each call answered the same three readable videos
		assertEquals(6, videos.size());
		assertEquals(new YoutubeClient.Video("aaaaaaaaaa1", "SIP & FD", "UC1234567890", "A channel", Instant.parse("2026-12-20T10:00:00Z"), 420000L), videos.get(0));
		assertEquals(0L, videos.get(1).views());
		assertEquals("aaaaaaaaaa4", videos.get(2).id());
		assertEquals(0L, videos.get(2).views());
		verify(usage, org.mockito.Mockito.times(2)).recordExternal(eq("youtube-data"), eq("videos"), eq(true), anyLong());
	}

	@Test
	void noIdMeansNoCall() {
		YoutubeClient client = new YoutubeClient();
		assertEquals(List.of(), client.videos(base, KEY, List.of()));
		assertEquals(Map.of(), client.subscribers(base, KEY, List.of("bad id")));
		assertTrue(addresses.isEmpty());
	}

	@Test
	void subscribersAreReadPerChannelAndAHiddenCountIsZero() {
		IfApiUsageService usage = mock(IfApiUsageService.class);
		answer = "{\"items\":[{\"id\":\"UC1234567890\",\"statistics\":{\"subscriberCount\":\"250000\",\"hiddenSubscriberCount\":false}},"
				+ "{\"id\":\"UC0987654321\",\"statistics\":{\"hiddenSubscriberCount\":true}}]}";

		Map<String, Long> counts = new YoutubeClient(new ExternalApiCaller(usage)).subscribers(base, KEY, List.of("UC1234567890", "UC0987654321", "UC1234567890"));

		assertEquals(Map.of("UC1234567890", 250000L, "UC0987654321", 0L), counts);
		assertEquals(List.of("GET /youtube/v3/channels?part=statistics&maxResults=50&id=UC1234567890%2CUC0987654321"), addresses);
		assertEquals(List.of(KEY), keys);
		verify(usage).recordExternal(eq("youtube-data"), eq("channels"), eq(true), anyLong());
	}

	@Test
	void aKeyYoutubeDoesNotKnowIsARefusalInPlainWords() {
		IfApiUsageService usage = mock(IfApiUsageService.class);
		code = 400;
		answer = KEY_REFUSED;
		ExternalApiException refusal = assertThrows(ExternalApiException.class, () -> new YoutubeClient(new ExternalApiCaller(usage)).search(base, KEY, "sip", AFTER, 10, "IN"));
		assertEquals(Code.AUTH_REFUSED, refusal.code());
		assertEquals(400, refusal.httpStatus());
		assertEquals("YouTube refused the key", refusal.getMessage(), "nothing of the key or of the answer");
		assertTrue(refusal.refused());
		verify(usage).recordExternal(eq("youtube-data"), eq("search"), eq(false), anyLong());

		assertEquals(Code.AUTH_REFUSED, refused(401, "").code());
		assertEquals("YouTube refused the key", refused(400, "{\"error\":{\"errors\":[{\"reason\":\"keyInvalid\"}]}}").getMessage());
	}

	@Test
	void aUsedUpDailyLimitIsToldApartFromARefusedKey() {
		for (String reason : List.of("quotaExceeded", "dailyLimitExceeded", "rateLimitExceeded")) {
			ExternalApiException limit = refused(403, "{\"error\":{\"code\":403,\"errors\":[{\"domain\":\"youtube.quota\",\"reason\":\"" + reason + "\"}]}}");
			assertEquals(Code.SLOW_DOWN, limit.code(), reason);
			assertEquals("YouTube's free daily limit is used up", limit.getMessage());
			assertFalse(limit.refused());
		}
		assertEquals(Code.SLOW_DOWN, refused(429, "").code());
	}

	@Test
	void anApiThatIsNotSwitchedOnAndAKeyNotAllowedFromThisServerAreRefusalsWithTheirOwnWords() {
		ExternalApiException off = refused(403, "{\"error\":{\"errors\":[{\"reason\":\"accessNotConfigured\"}]}}");
		assertEquals(Code.AUTH_REFUSED, off.code());
		assertEquals("YouTube Data API is not switched on for this key", off.getMessage());
		assertEquals("YouTube Data API is not switched on for this key", refused(403, "{\"error\":{\"errors\":[{\"reason\":\"forbidden\"}],\"details\":[{\"reason\":\"SERVICE_DISABLED\"}]}}").getMessage());

		ExternalApiException blocked = refused(403, "{\"error\":{\"errors\":[{\"reason\":\"forbidden\"}],\"details\":[{\"reason\":\"API_KEY_IP_ADDRESS_BLOCKED\"}]}}");
		assertEquals(Code.AUTH_REFUSED, blocked.code());
		assertEquals("YouTube did not accept the key from this server", blocked.getMessage());
		assertEquals("YouTube did not accept the key from this server", refused(403, "not json").getMessage());
	}

	@Test
	void anyOtherAnswerThatIsNotGoodIsAFailureWithItsStatusOnly() {
		ExternalApiException bad = refused(400, "{\"error\":{\"errors\":[{\"reason\":\"invalidParameter\"}],\"message\":\"secret detail\"}}");
		assertEquals(Code.REFUSED, bad.code());
		assertEquals("YouTube answered HTTP 400", bad.getMessage());
		assertEquals(Code.REFUSED, refused(404, "").code());
		ExternalApiException down = refused(503, "<html>down</html>");
		assertEquals(Code.REMOTE_ERROR, down.code());
		assertEquals("YouTube answered HTTP 503", down.getMessage());
	}

	@Test
	void aGoodStatusWithAnAnswerThatCannotBeReadIsAMappingFailure() {
		for (String body : List.of("<html>hello</html>", "{}", "{\"items\":\"none\"}")) {
			ExternalApiException unreadable = refused(200, body);
			assertEquals(Code.MAPPING_FAILED, unreadable.code(), body);
			assertEquals("YouTube sent an answer that could not be read", unreadable.getMessage());
		}
	}

	@Test
	void aKeyIsNeverSentBlankOrToAnAddressThatIsNotHttpsOrLocalOrDown() {
		YoutubeClient client = new YoutubeClient();
		for (String key : new String[] { null, "", "  " }) {
			ExternalApiException blank = assertThrows(ExternalApiException.class, () -> client.search(base, key, "sip", AFTER, 10, "IN"));
			assertEquals(Code.CONFIG_ERROR, blank.code());
			assertEquals("The YouTube key is not usable", blank.getMessage());
		}
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.search(base, "line\nbreak", "sip", AFTER, 10, "IN")).code());
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.search("http://example.com", KEY, "sip", AFTER, 10, "IN")).code());
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.videos(null, KEY, List.of("aaaaaaaaaa1"))).code());
		assertTrue(addresses.isEmpty(), "nothing was sent");

		server.stop(0);
		ExternalApiException down = assertThrows(ExternalApiException.class, () -> client.search(base, KEY, "sip", AFTER, 10, "IN"));
		assertEquals(Code.UNREACHABLE, down.code());
		assertEquals("YouTube could not be reached", down.getMessage(), "the message never carries the key");
	}

	@Test
	void addsUpTheVideosAndCountsAHiddenFigureAsZero() {
		answer = "{\"items\":[{\"id\":\"TZVoQ9mnOrU\",\"snippet\":{\"channelId\":\"UC1\"},\"statistics\":{\"viewCount\":\"4\",\"likeCount\":\"2\",\"commentCount\":\"1\"}},{\"id\":\"oWhOSadUxR4\",\"statistics\":{\"viewCount\":\"15\"}}]}";
		assertEquals(new YoutubeClient.Totals(2, 19, 2, 1, "UC1"), new YoutubeClient().totals(base, KEY, List.of("TZVoQ9mnOrU", "oWhOSadUxR4", "not an id")));
		assertEquals(List.of("GET /youtube/v3/videos?part=snippet,statistics&id=TZVoQ9mnOrU%2CoWhOSadUxR4"), addresses);
		assertEquals(List.of(KEY), keys);
	}

	// A local stand-in for Google's sign-in address; every value here is made up.
	private YoutubeClient signinClient(IfApiUsageService usage, List<String> forms) {
		server.createContext("/token", exchange -> {
			forms.add(exchange.getRequestMethod() + " " + exchange.getRequestHeaders().getFirst("Content-Type") + " " + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			reply(exchange, code, answer);
		});
		return new YoutubeClient(new ExternalApiCaller(usage), base + "/token");
	}

	@Test
	void aKeptSigninGivesATokenAndItsRights() {
		IfApiUsageService usage = mock(IfApiUsageService.class);
		List<String> forms = new ArrayList<>();
		answer = "{\"access_token\":\"made-up-token\",\"expires_in\":3599,\"scope\":\"https://www.googleapis.com/auth/youtube.upload\",\"token_type\":\"Bearer\"}";
		YoutubeClient.Access access = signinClient(usage, forms).access("client & id", "made-up-secret", "made-up/refresh");
		assertEquals("made-up-token", access.token());
		assertEquals("https://www.googleapis.com/auth/youtube.upload", access.scope());
		assertFalse(access.toString().contains("made-up-token"));
		assertEquals(List.of("POST application/x-www-form-urlencoded client_id=client+%26+id&client_secret=made-up-secret&refresh_token=made-up%2Frefresh&grant_type=refresh_token"), forms);
		verify(usage).recordExternal(eq("youtube-data"), eq("token"), eq(true), anyLong());
	}

	@Test
	void onlyGooglesOwnWordsEndASignin() {
		List<String> forms = new ArrayList<>();
		YoutubeClient client = signinClient(null, forms);
		code = 400;
		answer = "{\"error\":\"invalid_grant\",\"error_description\":\"Token has been expired or revoked.\"}";
		ExternalApiException over = assertThrows(ExternalApiException.class, () -> client.access("a", "b", "c"));
		assertEquals(Code.AUTH_REFUSED, over.code());
		assertFalse(over.getMessage().contains("revoked"));
		code = 401;
		answer = "{\"error\":\"invalid_client\"}";
		assertEquals(Code.AUTH_REFUSED, assertThrows(ExternalApiException.class, () -> client.access("a", "b", "c")).code());
		// Anything else leaves the question open: the sign-in is not marked ended for it.
		code = 400;
		answer = "{\"error\":\"invalid_request\"}";
		assertEquals(Code.REFUSED, assertThrows(ExternalApiException.class, () -> client.access("a", "b", "c")).code());
		code = 403;
		answer = "{\"error\":\"access_denied\"}";
		assertEquals(Code.REFUSED, assertThrows(ExternalApiException.class, () -> client.access("a", "b", "c")).code());
		code = 429;
		assertEquals(Code.SLOW_DOWN, assertThrows(ExternalApiException.class, () -> client.access("a", "b", "c")).code());
		code = 503;
		answer = "busy";
		assertEquals(Code.REMOTE_ERROR, assertThrows(ExternalApiException.class, () -> client.access("a", "b", "c")).code());
		code = 200;
		answer = "{\"scope\":\"x\"}";
		assertEquals(Code.MAPPING_FAILED, assertThrows(ExternalApiException.class, () -> client.access("a", "b", "c")).code());
		assertEquals(7, forms.size());
	}

	@Test
	void anEmptySigninIsNeverSent() {
		List<String> forms = new ArrayList<>();
		YoutubeClient client = signinClient(null, forms);
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.access("a", "b", " ")).code());
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.access(null, "b", "c")).code());
		assertTrue(forms.isEmpty());
	}
}
