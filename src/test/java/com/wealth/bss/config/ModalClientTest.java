package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import com.sun.net.httpserver.HttpServer;

// Checked against a local server that answers like the Modal render worker; nothing here reaches Modal. The keys are made up.
class ModalClientTest {

	private static final String WORKER_KEY = "w".repeat(40);

	private HttpServer server;
	private ModalClient client;
	private final AtomicReference<String> path = new AtomicReference<>();
	private final AtomicReference<String> method = new AtomicReference<>();
	private final AtomicReference<String> proof = new AtomicReference<>();
	private final AtomicReference<String> body = new AtomicReference<>();
	private volatile int code = 200;
	private volatile String answer = "{\"ok\":true}";

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			path.set(exchange.getRequestURI().toString());
			method.set(exchange.getRequestMethod());
			proof.set(exchange.getRequestHeaders().getFirst("Authorization"));
			body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(code, bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		});
		server.start();
		client = new ModalClient(new ExternalApiCaller(null), "http://127.0.0.1:" + server.getAddress().getPort() + "/%s/");
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	@Test
	void theWorkerKeyGoesInTheHeaderOnlyAndTheWorkspaceNameInTheAddress() {
		assertEquals(KaggleClient.Answer.OK, client.check("Meera-Videos", WORKER_KEY).answer());
		assertEquals("/meera-videos/hello", path.get());
		assertEquals("Bearer " + WORKER_KEY, proof.get());
		assertFalse(path.get().contains(WORKER_KEY));
	}

	@Test
	void aStartSendsTheSiteTheRenderKeyAndTheIdleMinutes() throws IOException {
		assertEquals(KaggleClient.Answer.OK, client.start("meera-videos", WORKER_KEY, "https://wealth.example", "wrk_made-up", 10).answer());
		assertEquals("POST", method.get());
		assertEquals("/meera-videos/start", path.get());
		JsonNode sent = new ObjectMapper().readTree(body.get());
		assertEquals("https://wealth.example", sent.path("site").asText());
		assertEquals("wrk_made-up", sent.path("key").asText());
		assertEquals(10, sent.path("idle").asInt());
		assertEquals("parts", sent.path("work").asText());
		assertFalse(body.get().contains(WORKER_KEY));
	}

	@Test
	void aStartForShotsSaysSo() throws IOException {
		assertEquals(KaggleClient.Answer.OK, client.startShots("meera-videos", WORKER_KEY, "https://wealth.example", "wrk_made-up", 3).answer());
		assertEquals("shots", new ObjectMapper().readTree(body.get()).path("work").asText());
		assertFalse(new ObjectMapper().readTree(body.get()).has("high"));
		assertEquals(KaggleClient.Answer.OK, client.startShotsBig("meera-videos", WORKER_KEY, "https://wealth.example", "wrk_made-up", 3).answer());
		assertEquals("shots", new ObjectMapper().readTree(body.get()).path("work").asText());
		assertTrue(new ObjectMapper().readTree(body.get()).path("high").asBoolean());
	}

	@Test
	void aKeyTheWorkerDoesNotKnowIsToldApartFromOtherRefusals() {
		code = 401;
		answer = "{\"detail\":\"wrong key\"}";
		assertEquals(KaggleClient.Answer.KEY_REFUSED, client.check("meera-videos", WORKER_KEY).answer());
		code = 500;
		assertEquals(KaggleClient.Answer.REFUSED, client.check("meera-videos", WORKER_KEY).answer());
	}

	@Test
	void anAnswerThatDoesNotSayOkIsARefusalWithTheWorkersWords() {
		answer = "{\"ok\":false,\"note\":\"that site is not allowed\"}";
		KaggleClient.Result result = client.start("meera-videos", WORKER_KEY, "https://other.example", "wrk_made-up", 10);
		assertEquals(KaggleClient.Answer.REFUSED, result.answer());
		assertEquals("that site is not allowed", result.note());
	}

	@Test
	void idleOnlyWhenTheWorkerSaysNoMachineIsOn() {
		answer = "{\"ok\":true,\"running\":0}";
		assertTrue(client.idle("meera-videos", WORKER_KEY));
		assertEquals("/meera-videos/status", path.get());
		answer = "{\"ok\":true,\"running\":1}";
		assertFalse(client.idle("meera-videos", WORKER_KEY));
		code = 503;
		assertFalse(client.idle("meera-videos", WORKER_KEY));
	}

	@Test
	void aStopIsAPostWithNoBody() {
		assertEquals(KaggleClient.Answer.OK, client.stop("meera-videos", WORKER_KEY).answer());
		assertEquals("POST", method.get());
		assertEquals("/meera-videos/stop", path.get());
		assertEquals("", body.get());
	}

	@Test
	void anAddressThatCannotBeUsedIsNotCalled() {
		ModalClient bad = new ModalClient(new ExternalApiCaller(null), "http://%s.example.com");
		assertEquals(KaggleClient.Answer.UNREACHABLE, bad.check("meera-videos", WORKER_KEY).answer());
		assertEquals(null, path.get());
	}
}
