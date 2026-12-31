package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.wealth.bss.config.ExternalApiException.Code;

// The Search Console calls are checked against a local server that answers like Google; nothing reaches the real one and the token is made up.
class SearchConsoleClientTest {

	private static final String TOKEN = "made-up-token-for-tests";
	private static final String SITE = "https://digital-notes.blogspot.com/";
	private static final String SITE_IN_PATH = "https%3A%2F%2Fdigital-notes.blogspot.com%2F";
	private static final String PAGE = SITE + "2026/12/a-post.html";
	private static final ObjectMapper JSON = new ObjectMapper();

	private record Seen(String method, String address, String authorization, String body) {
	}

	private record Answer(int status, String body) {
	}

	private HttpServer server;
	private SearchConsoleClient client;
	private final List<Seen> seen = new CopyOnWriteArrayList<>();
	private volatile Function<Seen, Answer> answers = one -> new Answer(200, "{}");

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			Seen one = new Seen(exchange.getRequestMethod(), exchange.getRequestURI().getRawPath(), exchange.getRequestHeaders().getFirst("Authorization"),
					new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			seen.add(one);
			byte[] bytes = answers.apply(one).body().getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(answers.apply(one).status(), bytes.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(bytes);
			}
			exchange.close();
		});
		server.start();
		String root = "http://127.0.0.1:" + server.getAddress().getPort();
		client = new SearchConsoleClient(new ExternalApiCaller(null), root, root);
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	@Test
	void theBlogIsAddedAndItsSitemapSent() {
		client.sendSitemap(TOKEN, SITE, SITE + "sitemap.xml");
		assertEquals(2, seen.size());
		assertEquals("PUT", seen.get(0).method());
		assertEquals("/webmasters/v3/sites/" + SITE_IN_PATH, seen.get(0).address());
		assertEquals("Bearer " + TOKEN, seen.get(0).authorization());
		assertEquals("PUT", seen.get(1).method());
		assertEquals("/webmasters/v3/sites/" + SITE_IN_PATH + "/sitemaps/" + SITE_IN_PATH + "sitemap.xml", seen.get(1).address());
	}

	@Test
	void googlesWordsForAPageAreRead() throws IOException {
		answers = one -> new Answer(200, "{\"inspectionResult\":{\"indexStatusResult\":{\"coverageState\":\"Submitted and indexed\"}}}");
		assertEquals("Submitted and indexed", client.coverage(TOKEN, SITE, PAGE));
		assertEquals("POST", seen.get(0).method());
		assertEquals("/v1/urlInspection/index:inspect", seen.get(0).address());
		JsonNode body = JSON.readTree(seen.get(0).body());
		assertEquals(PAGE, body.path("inspectionUrl").asText());
		assertEquals(SITE, body.path("siteUrl").asText());
	}

	@Test
	void anAnswerWithoutWordsIsEmpty() {
		assertEquals("", client.coverage(TOKEN, SITE, PAGE));
	}

	@Test
	void aSitemapIsNotSentWhenTheBlogIsNotAccepted() {
		answers = one -> new Answer(403, "{\"error\":{\"code\":403,\"errors\":[{\"reason\":\"forbidden\"}]}}");
		assertEquals(Code.REFUSED, assertThrows(ExternalApiException.class, () -> client.sendSitemap(TOKEN, SITE, SITE + "sitemap.xml")).code());
		assertEquals(1, seen.size());
	}

	@Test
	void theRefusalsAreToldApart() {
		answers = one -> new Answer(403, "{\"error\":{\"code\":403,\"details\":[{\"reason\":\"SERVICE_DISABLED\"}]}}");
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.coverage(TOKEN, SITE, PAGE)).code());
		answers = one -> new Answer(401, "{\"error\":{\"code\":401}}");
		assertTrue(assertThrows(ExternalApiException.class, () -> client.coverage(TOKEN, SITE, PAGE)).refused());
		answers = one -> new Answer(403, "{\"error\":{\"code\":403,\"errors\":[{\"reason\":\"quotaExceeded\"}]}}");
		assertEquals(Code.SLOW_DOWN, assertThrows(ExternalApiException.class, () -> client.coverage(TOKEN, SITE, PAGE)).code());
	}

	@Test
	void aRefusalNeverCarriesTheAnswerBody() {
		answers = one -> new Answer(400, "{\"error\":{\"code\":400,\"message\":\"secret words of the answer\"}}");
		assertEquals("Google Search Console answered HTTP 400", assertThrows(ExternalApiException.class, () -> client.coverage(TOKEN, SITE, PAGE)).getMessage());
	}

	@Test
	void aBlankTokenIsNeverSent() {
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.sendSitemap(" ", SITE, SITE + "sitemap.xml")).code());
		assertTrue(seen.isEmpty());
	}
}
