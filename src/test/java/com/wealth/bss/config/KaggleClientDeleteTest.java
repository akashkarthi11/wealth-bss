package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

// Removing a notebook, checked against a local server that answers like Kaggle; nothing here reaches the real one. The key is made up.
class KaggleClientDeleteTest {

	private static final String KEY = "0123456789abcdef".repeat(2);

	private HttpServer server;
	private KaggleClient client;
	private final List<String> calls = new CopyOnWriteArrayList<>();
	private volatile int postCode = 200;
	private volatile int deleteCode = 200;

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			String method = exchange.getRequestMethod();
			calls.add(method + " " + exchange.getRequestURI());
			exchange.getRequestBody().readAllBytes();
			int code = "DELETE".equals(method) ? deleteCode : postCode;
			byte[] bytes = (code == 200 ? "{}" : "{\"code\":" + code + ",\"message\":\"Not found\"}").getBytes(StandardCharsets.UTF_8);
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
	void theNotebookIsRemovedByItsOwnerAndName() {
		assertEquals(KaggleClient.Answer.OK, client.delete("meera-k", KEY, "wealth-render-worker").answer());
		assertEquals(List.of("POST /api/v1/kernels/delete/meera-k/wealth-render-worker"), calls);
		assertFalse(calls.get(0).contains(KEY));
	}

	@Test
	void whenKaggleRefusesTheFirstWayTheSecondIsTried() {
		postCode = 404;
		assertEquals(KaggleClient.Answer.OK, client.delete("meera-k", KEY, "wealth-render-worker").answer());
		assertEquals(List.of("POST /api/v1/kernels/delete/meera-k/wealth-render-worker", "DELETE /api/v1/kernels/delete/meera-k/wealth-render-worker"), calls);
	}

	@Test
	void aNotebookKaggleWillNotRemoveIsReportedAsRefused() {
		postCode = 404;
		deleteCode = 404;
		assertEquals(KaggleClient.Answer.REFUSED, client.delete("meera-k", KEY, "wealth-render-worker").answer());
		assertEquals(2, calls.size());
	}

	@Test
	void aKeyKaggleDoesNotKnowIsNotTriedASecondWay() {
		postCode = 401;
		assertEquals(KaggleClient.Answer.KEY_REFUSED, client.delete("meera-k", KEY, "wealth-render-worker").answer());
		assertEquals(1, calls.size());
	}
}
