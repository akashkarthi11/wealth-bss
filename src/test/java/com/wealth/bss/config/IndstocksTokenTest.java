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

import com.sun.net.httpserver.HttpServer;

// The automatic token call is checked against a local server; nothing here reaches INDstocks.
class IndstocksTokenTest {

	private HttpServer server;
	private String base;
	private final AtomicReference<String> sent = new AtomicReference<>();
	private final AtomicReference<String> key = new AtomicReference<>();
	private volatile int code = 200;
	private volatile String answer = "{\"token\":\"day-token\"}";

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			key.set(exchange.getRequestHeaders().getFirst("x-api-key"));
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
	void theClientIdMpinAndTheCurrentCodeAreSentAndTheTokenIsReturned() {
		String token = new IndstocksClient().generateToken(base + "/", "client-1", "123456", "JBSWY3DPEHPK3PXP", 59_000L);
		assertEquals("day-token", token);
		assertEquals("client-1", key.get());
		assertTrue(sent.get().startsWith("POST /generate/token "));
		assertTrue(sent.get().contains("\"mpin\":\"123456\"") && sent.get().contains("\"totp\":\"" + UpstoxClient.totpCode("JBSWY3DPEHPK3PXP", 59_000L) + "\""));
	}

	@Test
	void aFourHundredIsARefusalAndAServerErrorOrAMissingTokenIsNot() {
		code = 401;
		answer = "{\"message\":\"bad code\"}";
		assertTrue(assertThrows(UpstoxClient.Failure.class, () -> new IndstocksClient().generateToken(base, "c", "1234", "JBSWY3DPEHPK3PXP", 0L)).refused());
		code = 500;
		assertFalse(assertThrows(UpstoxClient.Failure.class, () -> new IndstocksClient().generateToken(base, "c", "1234", "JBSWY3DPEHPK3PXP", 0L)).refused());
		code = 200;
		answer = "{}";
		assertFalse(assertThrows(UpstoxClient.Failure.class, () -> new IndstocksClient().generateToken(base, "c", "1234", "JBSWY3DPEHPK3PXP", 0L)).refused());
	}

	@Test
	void theHoldingsAreReadFromTheDocumentedFieldsAndARefusalIsToldApart() {
		answer = "{\"status\":\"success\",\"data\":[{\"security_id\":\"18520\",\"symbol\":\"CUPID\",\"isin\":\"INE509F01029\",\"total_qty\":2,\"avg_price\":217.3,\"t1_qty\":1},{\"symbol\":\"\"}]}";
		java.util.List<IndstocksClient.Holding> list = new IndstocksClient().holdings(base, "tok");
		assertEquals(1, list.size());
		assertEquals("CUPID", list.get(0).symbol());
		assertEquals(0, new java.math.BigDecimal("2").compareTo(list.get(0).quantity()));
		assertEquals(0, new java.math.BigDecimal("217.3").compareTo(list.get(0).averagePrice()));
		assertTrue(sent.get().startsWith("GET /portfolio/holdings"));
		code = 401;
		assertTrue(assertThrows(UpstoxClient.Failure.class, () -> new IndstocksClient().holdings(base, "tok")).refused());
		code = 500;
		assertFalse(assertThrows(UpstoxClient.Failure.class, () -> new IndstocksClient().holdings(base, "tok")).refused());
	}

	@Test
	void usStocksAreReadPageByPageFromTheGlobalPortfolioAndSoldOutRowsAreLeftOut() {
		answer = "{\"status\":\"success\",\"data\":{\"holdings\":[{\"symbol\":\"VTI\",\"quantity\":0.0265,\"avg_price\":374.89,\"is_active\":true},{\"symbol\":\"OLD\",\"quantity\":0,\"avg_price\":1,\"is_active\":false}],\"has_more\":false}}";
		java.util.List<IndstocksClient.Holding> list = new IndstocksClient().usHoldings(base, "tok");
		assertEquals(1, list.size());
		assertEquals("VTI", list.get(0).symbol());
		assertEquals(0, new java.math.BigDecimal("0.0265").compareTo(list.get(0).quantity()));
		assertTrue(sent.get().startsWith("GET /global/v1/portfolio"));
		code = 403;
		assertTrue(assertThrows(UpstoxClient.Failure.class, () -> new IndstocksClient().usHoldings(base, "tok")).refused());
	}
}
