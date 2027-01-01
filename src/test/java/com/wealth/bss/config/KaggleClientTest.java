package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

// Checked against a local server that answers like Kaggle; nothing here reaches the real one. The keys are made up.
class KaggleClientTest {

	private static final String OLD_KEY = "0123456789abcdef".repeat(2);
	private static final String NEW_KEY = "KGAT_" + OLD_KEY;

	private HttpServer server;
	private KaggleClient client;
	private final AtomicReference<String> path = new AtomicReference<>();
	private final AtomicReference<String> proof = new AtomicReference<>();
	private final AtomicReference<String> body = new AtomicReference<>();
	private volatile int code = 200;
	private volatile String answer = "[]";

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			path.set(exchange.getRequestURI().toString());
			proof.set(exchange.getRequestHeaders().getFirst("Authorization"));
			body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(code, bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		});
		server.start();
		client = new KaggleClient(new ExternalApiCaller(null), "http://127.0.0.1:" + server.getAddress().getPort() + "/api/v1/");
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	@Test
	void anOldKeyGoesAsNameAndKeyInTheHeaderOnly() {
		assertEquals(KaggleClient.Answer.OK, client.check("meera-k", OLD_KEY).answer());
		assertEquals("/api/v1/kernels/list?user=meera-k&pageSize=1", path.get());
		assertEquals("Basic " + Base64.getEncoder().encodeToString(("meera-k:" + OLD_KEY).getBytes(StandardCharsets.UTF_8)), proof.get());
		assertFalse(path.get().contains(OLD_KEY));
	}

	@Test
	void aNewKeyGoesAsABearerToken() {
		assertEquals(KaggleClient.Answer.OK, client.check("meera-k", NEW_KEY).answer());
		assertEquals("Bearer " + NEW_KEY, proof.get());
	}

	@Test
	void aKeyKaggleDoesNotKnowIsToldApartFromOtherRefusals() {
		code = 401;
		answer = "{\"code\":401,\"message\":\"Unauthenticated\"}";
		assertEquals(KaggleClient.Answer.KEY_REFUSED, client.check("meera-k", OLD_KEY).answer());
		code = 429;
		answer = "{\"message\":\"Too many requests\"}";
		KaggleClient.Result result = client.check("meera-k", OLD_KEY);
		assertEquals(KaggleClient.Answer.REFUSED, result.answer());
		assertEquals("Too many requests", result.note());
	}

	@Test
	void theScriptIsPushedPrivateWithACardAndInternet() throws IOException {
		answer = "{\"ref\":\"/meera-k/wealth-render-worker\",\"url\":\"https://www.kaggle.com/code/meera-k/wealth-render-worker\",\"versionNumber\":3,\"error\":null}";
		KaggleClient.Result result = client.push("meera-k", OLD_KEY, "wealth-render-worker", "Wealth render worker", "print('hello')");
		assertEquals(KaggleClient.Answer.OK, result.answer());
		assertEquals("/api/v1/kernels/push", path.get());
		JsonNode sent = new ObjectMapper().readTree(body.get());
		assertEquals("meera-k/wealth-render-worker", sent.path("slug").asText());
		assertEquals("Wealth render worker", sent.path("newTitle").asText());
		assertEquals("print('hello')", sent.path("text").asText());
		assertEquals("python", sent.path("language").asText());
		assertEquals("script", sent.path("kernelType").asText());
		assertTrue(sent.path("isPrivate").asBoolean());
		assertTrue(sent.path("enableGpu").asBoolean());
		assertTrue(sent.path("enableInternet").asBoolean());
		assertFalse(body.get().contains(OLD_KEY));
	}

	@Test
	void aPushAnsweredWithAnErrorIsARefusalWithKagglesWords() {
		answer = "{\"error\":\"Maximum weekly GPU quota of 30 hours reached.\"}";
		KaggleClient.Result result = client.push("meera-k", OLD_KEY, "wealth-render-worker", "Wealth render worker", "print('hello')");
		assertEquals(KaggleClient.Answer.REFUSED, result.answer());
		assertEquals("Maximum weekly GPU quota of 30 hours reached.", result.note());
	}

	@Test
	void theStatusGivesKagglesWordInSmallLettersAndItsFailure() {
		answer = "{\"status\":\"ERROR\",\"failureMessage\":\"The kernel ran out of memory\"}";
		KaggleClient.Status status = client.status("meera-k", OLD_KEY, "wealth-render-worker");
		assertEquals("/api/v1/kernels/status?userName=meera-k&kernelSlug=wealth-render-worker", path.get());
		assertEquals(KaggleClient.Answer.OK, status.answer());
		assertEquals("error", status.status());
		assertEquals("The kernel ran out of memory", status.failure());
	}

	@Test
	void theLogGivesTheLastLinesAndHidesARenderKey() {
		answer = "{\"files\":[],\"log\":\"[{\\\"stream_name\\\":\\\"stdout\\\",\\\"time\\\":1.5,\\\"data\\\":\\\"start rk_ABCDEFGHIJKLMNOP\\\\n\\\"},{\\\"data\\\":\\\"The trial stopped: no disk\\\\n\\\"}]\"}";
		String log = client.log("meera-k", OLD_KEY, "wealth-render-worker");
		assertEquals("/api/v1/kernels/output?userName=meera-k&kernelSlug=wealth-render-worker", path.get());
		assertEquals("start rk_(hidden) The trial stopped: no disk", log);
		answer = "{\"log\":\"plain words\"}";
		assertEquals("plain words", client.log("meera-k", OLD_KEY, "wealth-render-worker"));
		code = 404;
		assertEquals("", client.log("meera-k", OLD_KEY, "wealth-render-worker"));
	}

	@Test
	void aLongAnswerIsCutShort() {
		code = 400;
		answer = "{\"message\":\"" + "x".repeat(500) + "\"}";
		assertEquals(200, client.check("meera-k", OLD_KEY).note().length());
	}

	@Test
	void aDeadOrUnsafeAddressIsUnreachableAndNeverThrows() {
		server.stop(0);
		assertEquals(KaggleClient.Answer.UNREACHABLE, client.check("meera-k", OLD_KEY).answer());
		assertEquals(KaggleClient.Answer.UNREACHABLE, client.status("meera-k", OLD_KEY, "wealth-render-worker").answer());
		KaggleClient plain = new KaggleClient(new ExternalApiCaller(null), "http://kaggle.example/api/v1");
		assertEquals(KaggleClient.Answer.UNREACHABLE, plain.push("meera-k", OLD_KEY, "s", "t", "x").answer());
	}
}
