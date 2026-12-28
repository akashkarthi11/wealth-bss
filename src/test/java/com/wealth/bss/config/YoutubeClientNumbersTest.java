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
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.config.YoutubeClient.Line;
import com.wealth.bss.nexus.service.IfApiUsageService;

// The reads of a channel's own numbers, against a local server that answers like YouTube Analytics; no real token and no real channel.
class YoutubeClientNumbersTest {

	private static final String TOKEN = "made-up-token-for-tests";
	private static final String CHANNEL = "UCabcdefghijklmnopqrstuv";
	private static final LocalDate FROM = LocalDate.of(2005, 2, 14);
	private static final LocalDate TO = LocalDate.of(2026, 12, 28);
	private static final String HEADERS = "\"columnHeaders\":[{\"name\":\"insightTrafficSourceType\",\"columnType\":\"DIMENSION\"},{\"name\":\"views\",\"columnType\":\"METRIC\"}]";
	// The answers Google gave on 2026-12-28, cut to the parts that matter.
	private static final String NOT_THIS_CHANNEL = "{\"error\":{\"code\":403,\"message\":\"Forbidden\",\"errors\":[{\"message\":\"Forbidden\",\"domain\":\"global\",\"reason\":\"forbidden\"}]}}";
	private static final String NO_NUMBERS_RIGHT = "{\"error\":{\"code\":403,\"message\":\"Insufficient Permission\",\"errors\":[{\"reason\":\"insufficientPermissions\"}],\"status\":\"PERMISSION_DENIED\"}}";
	private static final String BAD_TOKEN = "{\"error\":{\"code\":401,\"message\":\"Request had invalid authentication credentials.\",\"status\":\"UNAUTHENTICATED\"}}";

	private HttpServer server;
	private IfApiUsageService usage;
	private YoutubeClient client;
	private final List<String> addresses = new CopyOnWriteArrayList<>();
	private final List<String> signins = new CopyOnWriteArrayList<>();
	private volatile int code = 200;
	private volatile String answer = "{\"kind\":\"youtubeAnalytics#resultTable\"," + HEADERS + ",\"rows\":[]}";

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			addresses.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().toString());
			signins.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
			byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(code, bytes.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(bytes);
			}
			exchange.close();
		});
		server.start();
		String base = "http://127.0.0.1:" + server.getAddress().getPort();
		usage = mock(IfApiUsageService.class);
		client = new YoutubeClient(new ExternalApiCaller(usage), base + "/token", base, base + "/");
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private ExternalApiException refused(int status, String body) {
		code = status;
		answer = body;
		return assertThrows(ExternalApiException.class, () -> client.origins(TOKEN, CHANNEL, FROM, TO));
	}

	@Test
	void theSearchPhrasesAreAskedForTheChannelNamedWithTheTokenInItsHeader() {
		answer = "{" + HEADERS + ",\"rows\":[[\"sip vs fd\",12],[\"  \",9],[\"\u0b9a\u0bbf\u0baa\u0bcd\",3],[\"minus\",-4]]}";

		List<Line> lines = client.searchTerms(TOKEN, CHANNEL, FROM, TO, 10);

		assertEquals(List.of(new Line("sip vs fd", 12), new Line("\u0b9a\u0bbf\u0baa\u0bcd", 3), new Line("minus", 0)), lines);
		assertEquals(List.of("GET /v2/reports?ids=channel%3D%3D" + CHANNEL + "&startDate=2005-02-14&endDate=2026-12-28&metrics=views&dimensions=insightTrafficSourceDetail"
				+ "&filters=insightTrafficSourceType%3D%3DYT_SEARCH&sort=-views&maxResults=10"), addresses);
		assertEquals(List.of("Bearer " + TOKEN), signins);
		assertFalse(addresses.get(0).contains(TOKEN));
		verify(usage).recordExternal(eq("youtube-data"), eq("reports.searches"), eq(true), anyLong());
	}

	@Test
	void neverMoreThanTwentyFivePhrasesOrFewerThanOne() {
		client.searchTerms(TOKEN, CHANNEL, FROM, TO, 500);
		client.searchTerms(TOKEN, CHANNEL, FROM, TO, 0);
		assertTrue(addresses.get(0).endsWith("&maxResults=25"));
		assertTrue(addresses.get(1).endsWith("&maxResults=1"));
	}

	@Test
	void theOriginsComeUnderYoutubesOwnNames() {
		// What Google answered for the owner's channel on 2026-12-28.
		answer = "{\"kind\":\"youtubeAnalytics#resultTable\"," + HEADERS + ",\"rows\":[[\"NO_LINK_OTHER\",0],[\"SUBSCRIBER\",1],[\"YT_CHANNEL\",3],[\"EXT_URL\",2]]}";

		List<Line> lines = client.origins(TOKEN, CHANNEL, FROM, TO);

		assertEquals(List.of(new Line("NO_LINK_OTHER", 0), new Line("SUBSCRIBER", 1), new Line("YT_CHANNEL", 3), new Line("EXT_URL", 2)), lines);
		assertEquals(List.of("GET /v2/reports?ids=channel%3D%3D" + CHANNEL + "&startDate=2005-02-14&endDate=2026-12-28&metrics=views&dimensions=insightTrafficSourceType"), addresses);
		verify(usage).recordExternal(eq("youtube-data"), eq("reports.origins"), eq(true), anyLong());
	}

	@Test
	void noRowsIsAnEmptyListAndAnAnswerWithoutItsColumnsIsNotRead() {
		assertEquals(List.of(), client.origins(TOKEN, CHANNEL, FROM, TO));
		answer = "{" + HEADERS + "}";
		assertEquals(List.of(), client.searchTerms(TOKEN, CHANNEL, FROM, TO, 10));
		answer = "{\"rows\":[[\"YT_SEARCH\",5]]}";
		assertEquals(Code.MAPPING_FAILED, assertThrows(ExternalApiException.class, () -> client.origins(TOKEN, CHANNEL, FROM, TO)).code());
		answer = "<html>not json</html>";
		assertEquals(Code.MAPPING_FAILED, assertThrows(ExternalApiException.class, () -> client.origins(TOKEN, CHANNEL, FROM, TO)).code());
	}

	@Test
	void aRefusalSaysWhy() {
		ExternalApiException other = refused(403, NOT_THIS_CHANNEL);
		assertEquals(Code.REFUSED, other.code());
		assertEquals(403, other.httpStatus());
		assertEquals(Code.REFUSED, refused(403, NO_NUMBERS_RIGHT).code());
		assertEquals(Code.AUTH_REFUSED, refused(401, BAD_TOKEN).code());
		assertEquals(Code.SLOW_DOWN, refused(403, "{\"error\":{\"code\":403,\"errors\":[{\"reason\":\"quotaExceeded\"}]}}").code());
		assertEquals(Code.SLOW_DOWN, refused(429, "{}").code());
		assertEquals(Code.REMOTE_ERROR, refused(503, "{}").code());
		assertFalse(String.valueOf(other.getMessage()).contains(TOKEN));
	}

	@Test
	void theApiSwitchedOffInTheGoogleProjectIsToldApart() {
		ExternalApiException off = refused(403, "{\"error\":{\"code\":403,\"message\":\"YouTube Analytics API has not been used in project 1 before or it is disabled.\","
				+ "\"errors\":[{\"reason\":\"accessNotConfigured\"}],\"status\":\"PERMISSION_DENIED\",\"details\":[{\"reason\":\"SERVICE_DISABLED\"}]}}");
		assertEquals(Code.CONFIG_ERROR, off.code());
		assertEquals(403, off.httpStatus());
		assertEquals(Code.CONFIG_ERROR, refused(403, "{\"error\":{\"code\":403,\"details\":[{\"reason\":\"SERVICE_DISABLED\"}]}}").code());
	}

	@Test
	void nothingIsSentWithoutATokenAUsableChannelIdOrUsableDays() {
		for (String channel : new String[] { null, "", "MINE", "UCshort", CHANNEL + "x", "UC abcdefghijklmnopqrstu", CHANNEL.replace("UC", "UU"), "UCabcdefghijklmnopqrst;v" }) {
			assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.origins(TOKEN, channel, FROM, TO)).code());
		}
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.origins(" ", CHANNEL, FROM, TO)).code());
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.searchTerms(null, CHANNEL, FROM, TO, 10)).code());
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.origins(TOKEN, CHANNEL, TO, FROM)).code());
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.origins(TOKEN, CHANNEL, null, TO)).code());
		assertTrue(addresses.isEmpty());
	}
}
