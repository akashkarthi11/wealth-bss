package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;
import com.wealth.bss.config.ExternalApiException.Code;

// Connect with Google is checked against a local server that answers like Google; nothing reaches the real one and every value is made up.
class YoutubeClientConnectTest {

	private static final String CLIENT = "made-up-client";
	private static final String SECRET = "made-up-secret";
	private static final String REDIRECT = "https://app.example/my-connections/gmail/callback";
	private static final String CODE = "made-up-code/with+signs";
	private static final String TOKEN = "made-up-token-for-tests";
	private static final String REFRESH = "made-up-refresh";

	// One request as the server saw it.
	private record Seen(String method, String address, String authorization, String body) {
	}

	private HttpServer server;
	private YoutubeClient client;
	private final List<Seen> seen = new CopyOnWriteArrayList<>();
	private volatile int status = 200;
	private volatile Function<Seen, String> answers = one -> "{}";

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			Seen one = new Seen(exchange.getRequestMethod(), exchange.getRequestURI().toString(), exchange.getRequestHeaders().getFirst("Authorization"),
					new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			seen.add(one);
			byte[] bytes = answers.apply(one).getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
			if (bytes.length > 0) {
				try (OutputStream out = exchange.getResponseBody()) {
					out.write(bytes);
				}
			}
			exchange.close();
		});
		server.start();
		String base = "http://127.0.0.1:" + server.getAddress().getPort();
		client = new YoutubeClient(new ExternalApiCaller(null), base + "/token", base);
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	@Test
	void googlesPageAsksForUploadManageAndNumbersAndALastingSignin() {
		String url = client.consentUrl(CLIENT, REDIRECT, "yt.made+up/state=");

		assertTrue(url.startsWith("https://accounts.google.com/o/oauth2/v2/auth?client_id=" + CLIENT + "&"));
		String decoded = URLDecoder.decode(url, StandardCharsets.UTF_8);
		assertTrue(decoded.contains("&redirect_uri=" + REDIRECT + "&"));
		assertTrue(decoded.contains("&scope=https://www.googleapis.com/auth/youtube.upload https://www.googleapis.com/auth/youtube.force-ssl https://www.googleapis.com/auth/yt-analytics.readonly&"));
		assertTrue(url.contains("&response_type=code&"));
		assertTrue(url.contains("&access_type=offline&prompt=consent&"));
		// The state is carried whole, with its signs encoded.
		assertTrue(url.endsWith("&state=yt.made%2Bup%2Fstate%3D"));
		assertFalse(url.contains(SECRET));
		assertTrue(seen.isEmpty());
	}

	@Test
	void aPageWithoutClientReturnAddressOrStateIsNotMade() {
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.consentUrl("", REDIRECT, "s")).code());
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.consentUrl(CLIENT, " ", "s")).code());
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.consentUrl(CLIENT, REDIRECT, null)).code());
	}

	@Test
	void theCodeIsSwappedOnceForTheSigninItsTokenAndRights() {
		answers = one -> "{\"access_token\":\"" + TOKEN + "\",\"refresh_token\":\"" + REFRESH + "\",\"scope\":\"https://www.googleapis.com/auth/youtube.upload\",\"expires_in\":3599}";

		YoutubeClient.Granted granted = client.exchange(CLIENT, SECRET, REDIRECT, CODE);

		assertEquals(1, seen.size());
		assertEquals("POST", seen.get(0).method());
		assertEquals("/token", seen.get(0).address());
		assertNull(seen.get(0).authorization());
		assertEquals("client_id=" + CLIENT + "&client_secret=" + SECRET + "&redirect_uri=https%3A%2F%2Fapp.example%2Fmy-connections%2Fgmail%2Fcallback&code=made-up-code%2Fwith%2Bsigns&grant_type=authorization_code",
				seen.get(0).body());
		assertEquals(REFRESH, granted.refreshToken());
		assertEquals(TOKEN, granted.token());
		assertEquals("https://www.googleapis.com/auth/youtube.upload", granted.scope());
		// Neither the sign-in nor the token is in the record's text.
		assertEquals("Granted[https://www.googleapis.com/auth/youtube.upload]", granted.toString());
	}

	@Test
	void anAnswerWithoutALastingSigninComesBackEmptyAndOneWithoutATokenIsAFailure() {
		answers = one -> "{\"access_token\":\"" + TOKEN + "\",\"scope\":\"x\"}";
		assertEquals("", client.exchange(CLIENT, SECRET, REDIRECT, CODE).refreshToken());
		answers = one -> "{\"refresh_token\":\"" + REFRESH + "\"}";
		assertEquals(Code.MAPPING_FAILED, assertThrows(ExternalApiException.class, () -> client.exchange(CLIENT, SECRET, REDIRECT, CODE)).code());
	}

	@Test
	void aCodeGoogleRefusesIsNeverTriedTwiceAndTheReasonCarriesNoSecret() {
		answers = one -> "{\"error\":\"invalid_grant\",\"error_description\":\"Bad Request\"}";
		status = 400;
		ExternalApiException used = assertThrows(ExternalApiException.class, () -> client.exchange(CLIENT, SECRET, REDIRECT, CODE));
		assertEquals(Code.REFUSED, used.code());
		status = 503;
		assertEquals(Code.REMOTE_ERROR, assertThrows(ExternalApiException.class, () -> client.exchange(CLIENT, SECRET, REDIRECT, CODE)).code());
		status = 429;
		assertEquals(Code.SLOW_DOWN, assertThrows(ExternalApiException.class, () -> client.exchange(CLIENT, SECRET, REDIRECT, CODE)).code());

		assertEquals(3, seen.size());
		assertFalse(used.getMessage().contains(SECRET));
		assertFalse(used.getMessage().contains(CODE));
	}

	@Test
	void anIncompleteSwapSendsNothing() {
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.exchange(CLIENT, "", REDIRECT, CODE)).code());
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.exchange(CLIENT, SECRET, REDIRECT, " ")).code());
		assertTrue(seen.isEmpty());
	}

	@Test
	void theChannelOfASigninIsReadWithItsToken() {
		answers = one -> "{\"items\":[{\"id\":\"UCmadeupchannel0000000001\",\"snippet\":{\"title\":\"Digital Intelligence\"}}]}";

		YoutubeClient.OwnChannel own = client.ownChannel(TOKEN);

		assertEquals("GET", seen.get(0).method());
		assertEquals("/youtube/v3/channels?part=snippet&mine=true", seen.get(0).address());
		assertEquals("Bearer " + TOKEN, seen.get(0).authorization());
		assertEquals("UCmadeupchannel0000000001", own.id());
		assertEquals("Digital Intelligence", own.title());
	}

	@Test
	void aGoogleAccountWithoutAChannelIsNone() {
		answers = one -> "{\"items\":[]}";
		assertNull(client.ownChannel(TOKEN));
		answers = one -> "{\"kind\":\"youtube#channelListResponse\"}";
		assertNull(client.ownChannel(TOKEN));
	}

	@Test
	void aGoogleProjectWithTheYouTubeApiOffIsToldApartFromOtherRefusals() {
		status = 403;
		answers = one -> "{\"error\":{\"code\":403,\"errors\":[{\"reason\":\"accessNotConfigured\"}]}}";
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.ownChannel(TOKEN)).code());
		answers = one -> "{\"error\":{\"code\":403,\"details\":[{\"reason\":\"SERVICE_DISABLED\"}]}}";
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.ownChannel(TOKEN)).code());
		answers = one -> "{\"error\":{\"code\":403,\"errors\":[{\"reason\":\"quotaExceeded\"}]}}";
		assertEquals(Code.SLOW_DOWN, assertThrows(ExternalApiException.class, () -> client.ownChannel(TOKEN)).code());
		answers = one -> "{\"error\":{\"code\":403,\"errors\":[{\"reason\":\"insufficientPermissions\"}]}}";
		ExternalApiException right = assertThrows(ExternalApiException.class, () -> client.ownChannel(TOKEN));
		assertEquals(Code.REFUSED, right.code());
		assertFalse(right.getMessage().contains(TOKEN));
		status = 401;
		answers = one -> "{\"error\":{\"code\":401}}";
		assertEquals(Code.AUTH_REFUSED, assertThrows(ExternalApiException.class, () -> client.ownChannel(TOKEN)).code());
	}

	@Test
	void noTokenSendsNothing() {
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.ownChannel(" ")).code());
		assertTrue(seen.isEmpty());
	}
}
