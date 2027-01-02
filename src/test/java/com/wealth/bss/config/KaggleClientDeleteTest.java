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
	private volatile int code = 200;
	private volatile String answer = "{}";

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			calls.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " " + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(code, bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		});
		server.start();
		String root = "http://127.0.0.1:" + server.getAddress().getPort();
		client = new KaggleClient(new ExternalApiCaller(null), root + "/old", root + "/v1");
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	@Test
	void theNotebookIsRemovedAtTheNewerAddressByItsOwnerAndName() {
		assertEquals(KaggleClient.Answer.OK, client.delete("meera-k", KEY, "wealth-render-worker").answer());
		assertEquals(List.of("POST /v1/kernels.KernelsApiService/DeleteKernel {\"userName\":\"meera-k\",\"kernelSlug\":\"wealth-render-worker\"}"), calls);
		assertFalse(calls.get(0).contains(KEY));
	}

	@Test
	void kagglesOwnWordsAreKeptWhenItWillNotRemoveIt() {
		code = 403;
		answer = "{\"error\":{\"code\":403,\"message\":\"Permission 'kernels.delete' was denied\",\"status\":\"PERMISSION_DENIED\"}}";
		KaggleClient.Result result = client.delete("meera-k", KEY, "wealth-render-worker");
		assertEquals(KaggleClient.Answer.KEY_REFUSED, result.answer());
		assertEquals("Permission 'kernels.delete' was denied", result.note());
	}

	@Test
	void aNotebookThatIsNotThereIsReportedAsRefused() {
		code = 404;
		answer = "{\"error\":{\"code\":404,\"message\":\"Not found\"}}";
		assertEquals(KaggleClient.Answer.REFUSED, client.delete("meera-k", KEY, "wealth-render-worker").answer());
		assertEquals(1, calls.size());
	}
}
