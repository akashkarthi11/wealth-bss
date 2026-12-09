package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

// The Exa call is checked against a local server that answers like Exa; nothing here reaches the real one.
class ExaClientTest {

	private HttpServer server;
	private String base;
	private final AtomicReference<String> path = new AtomicReference<>();
	private final AtomicReference<String> key = new AtomicReference<>();
	private final AtomicReference<String> body = new AtomicReference<>();
	private volatile int code = 200;
	private volatile String answer = "{\"requestId\":\"r1\",\"results\":[{\"title\":\"A bond\",\"url\":\"https://a.example/bond\",\"summary\":\"{\\\"couponPercent\\\":9.75}\"}]}";

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			path.set(exchange.getRequestURI().toString());
			key.set(exchange.getRequestHeaders().getFirst("x-api-key"));
			body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			reply(exchange, code, answer);
		});
		server.start();
		base = "http://127.0.0.1:" + server.getAddress().getPort();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	@Test
	void theKeyGoesInAHeaderAndTheBodyAsksForASummaryOfEachPageInTheGivenShape() throws IOException {
		JsonNode results = new ExaClient().search(base + "/", "secret-key", "INE00XL07015 bond", 6, "the question", BondTermsReader.schema());

		assertEquals("/search", path.get());
		assertEquals("secret-key", key.get());
		JsonNode sent = new ObjectMapper().readTree(body.get());
		assertEquals("INE00XL07015 bond", sent.path("query").asText());
		assertEquals("auto", sent.path("type").asText());
		assertEquals(6, sent.path("numResults").asInt());
		assertEquals("the question", sent.path("contents").path("summary").path("query").asText());
		assertTrue(sent.path("contents").path("summary").path("schema").path("properties").has("maturityDate"));
		assertFalse(body.get().contains("secret-key"));
		assertEquals(1, results.size());
		assertEquals("https://a.example/bond", results.get(0).path("url").asText());
	}

	@Test
	void aRefusalSaysWhyWithoutTheKeyOrExasOwnWords() {
		answer = "{\"requestId\":\"r2\",\"error\":\"bad secret-key\",\"tag\":\"INVALID_API_KEY\"}";
		code = 401;
		IllegalStateException wrongKey = assertThrows(IllegalStateException.class, () -> new ExaClient().search(base, "secret-key", "q", 3, "s", BondTermsReader.schema()));
		assertTrue(wrongKey.getMessage().contains("did not accept the key"));
		assertFalse(wrongKey.getMessage().contains("secret-key"));
		code = 402;
		assertTrue(assertThrows(IllegalStateException.class, () -> new ExaClient().search(base, "k", "q", 3, "s", BondTermsReader.schema())).getMessage().contains("no search credit"));
		code = 429;
		assertTrue(assertThrows(IllegalStateException.class, () -> new ExaClient().search(base, "k", "q", 3, "s", BondTermsReader.schema())).getMessage().contains("busy"));
		code = 500;
		assertTrue(assertThrows(IllegalStateException.class, () -> new ExaClient().search(base, "k", "q", 3, "s", BondTermsReader.schema())).getMessage().contains("HTTP 500"));
	}

	@Test
	void anAnswerWithoutAListOfPagesOrAServerThatIsDownIsAnIllegalState() {
		answer = "{\"requestId\":\"r3\"}";
		assertThrows(IllegalStateException.class, () -> new ExaClient().search(base, "k", "q", 3, "s", BondTermsReader.schema()));
		server.stop(0);
		IllegalStateException down = assertThrows(IllegalStateException.class, () -> new ExaClient().search(base, "k", "q", 3, "s", BondTermsReader.schema()));
		assertEquals("Exa could not be reached", down.getMessage());
	}

	private static void reply(HttpExchange exchange, int status, String text) throws IOException {
		byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", "application/json");
		exchange.sendResponseHeaders(status, bytes.length);
		exchange.getResponseBody().write(bytes);
		exchange.close();
	}
}
