package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

// The Groww calls are checked against a local server; nothing here reaches Groww.
class GrowwClientTest {

	private HttpServer server;
	private String base;
	private final AtomicReference<String> sent = new AtomicReference<>();
	private final AtomicReference<String> auth = new AtomicReference<>();
	private final AtomicReference<String> version = new AtomicReference<>();
	private volatile int code = 200;
	private volatile String answer = "{\"token\":\"day-token\"}";

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
			version.set(exchange.getRequestHeaders().getFirst("X-API-VERSION"));
			sent.set(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath() + " " + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			byte[] body = answer.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(code, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
		base = "http://127.0.0.1:" + server.getAddress().getPort();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	@Test
	void theApiKeyIsTheBearerAndTheTotpCodeMadeFromTheSecretIsSent() {
		assertEquals("day-token", new GrowwClient().generateToken(base + "/", "the-api-key", "JBSWY3DPEHPK3PXP", 59_000L));
		assertEquals("Bearer the-api-key", auth.get());
		assertTrue(sent.get().startsWith("POST /v1/token/api/access "));
		assertTrue(sent.get().contains("\"key_type\":\"totp\"") && sent.get().contains("\"totp\":\"" + UpstoxClient.totpCode("JBSWY3DPEHPK3PXP", 59_000L) + "\""));
	}

	@Test
	void aFourHundredIsARefusalAndAServerErrorOrAMissingTokenIsNot() {
		code = 401;
		answer = "{\"error\":{\"code\":\"GA003\",\"message\":\"bad\"}}";
		assertTrue(assertThrows(ExternalApiException.class, () -> new GrowwClient().generateToken(base, "k", "JBSWY3DPEHPK3PXP", 0L)).refused());
		code = 500;
		assertFalse(assertThrows(ExternalApiException.class, () -> new GrowwClient().generateToken(base, "k", "JBSWY3DPEHPK3PXP", 0L)).refused());
		code = 200;
		answer = "{}";
		assertFalse(assertThrows(ExternalApiException.class, () -> new GrowwClient().generateToken(base, "k", "JBSWY3DPEHPK3PXP", 0L)).refused());
	}

	@Test
	void theHoldingsAreReadFromThePayloadWithTheBearerTokenAndTheApiVersion() {
		answer = "{\"status\":\"SUCCESS\",\"payload\":{\"holdings\":[{\"isin\":\"INE545U01014\",\"trading_symbol\":\"RELIANCE\",\"quantity\":10,\"average_price\":100,\"t1_quantity\":3},{\"trading_symbol\":\"\"}]}}";
		List<GrowwClient.Holding> list = new GrowwClient().holdings(base, "tok");
		assertEquals(1, list.size());
		assertEquals("RELIANCE", list.get(0).symbol());
		assertEquals("INE545U01014", list.get(0).isin());
		assertEquals(0, new java.math.BigDecimal("10").compareTo(list.get(0).quantity()));
		assertEquals("Bearer tok", auth.get());
		assertEquals("1.0", version.get());
		assertTrue(sent.get().startsWith("GET /v1/holdings/user"));
		code = 403;
		assertTrue(assertThrows(ExternalApiException.class, () -> new GrowwClient().holdings(base, "tok")).refused());
	}
}
