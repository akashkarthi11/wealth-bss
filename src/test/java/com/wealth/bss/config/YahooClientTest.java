package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;
import com.wealth.bss.config.AngelOneClient.Candle;

// Checked against a local server that answers like Yahoo's public chart endpoint.
class YahooClientTest {

	private HttpServer server;
	private String base;
	private final AtomicReference<String> seenPath = new AtomicReference<>();
	private final AtomicReference<String> seenUserAgent = new AtomicReference<>();
	private volatile String answer = "{\"chart\":{\"result\":[{\"timestamp\":[1764115200,1764201600],\"indicators\":{\"quote\":[{\"close\":[101.5,null]}]}}],\"error\":null}}";
	private volatile int code = 200;

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/v8/finance/chart/HAL.NS", exchange -> {
			seenPath.set(exchange.getRequestURI().toString());
			seenUserAgent.set(exchange.getRequestHeaders().getFirst("User-Agent"));
			byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(code, bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		});
		server.start();
		base = "http://127.0.0.1:" + server.getAddress().getPort();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private final YahooClient client = new YahooClient();

	@Test
	void dailyClosesAreReadOldestFirstAndAGapCloseIsLeftOut() {
		List<Candle> candles = client.dailyCloses(base, "HAL.NS", LocalDate.of(2025, 11, 26), LocalDate.of(2025, 11, 27));

		// the range is the two India days whole: midnight of the first to midnight after the last
		assertEquals("/v8/finance/chart/HAL.NS?period1=1764095400&period2=1764268200&interval=1d", seenPath.get());
		assertEquals("Mozilla/5.0", seenUserAgent.get());
		assertEquals(1, candles.size(), "the null close is left out");
		assertEquals(LocalDate.of(2025, 11, 26), candles.get(0).day(), "the bar's own time, read as a day in India");
		assertEquals(0, new java.math.BigDecimal("101.5").compareTo(candles.get(0).close()));
	}

	@Test
	void aCloseWrittenOutLongIsRoundedToThePriceThatWasMeant() {
		answer = "{\"chart\":{\"result\":[{\"timestamp\":[1764115200],\"indicators\":{\"quote\":[{\"close\":[101.30000305175781]}]}}],\"error\":null}}";

		assertEquals(new java.math.BigDecimal("101.3000"), client.dailyCloses(base, "HAL.NS", LocalDate.of(2025, 11, 26), LocalDate.of(2025, 11, 27)).get(0).close());
	}

	@Test
	void noResultIsAnEmptyListAndAChartErrorOrARefusalIsAFailure() {
		answer = "{\"chart\":{\"result\":[],\"error\":null}}";
		assertTrue(client.dailyCloses(base, "HAL.NS", LocalDate.of(2025, 11, 26), LocalDate.of(2025, 11, 27)).isEmpty());

		answer = "{\"chart\":{\"result\":null,\"error\":{\"description\":\"No data found, symbol may be delisted\"}}}";
		assertEquals("No data found, symbol may be delisted",
				assertThrows(IllegalStateException.class, () -> client.dailyCloses(base, "HAL.NS", LocalDate.of(2025, 11, 26), LocalDate.of(2025, 11, 27))).getMessage());

		answer = "not json";
		code = 500;
		assertTrue(assertThrows(IllegalStateException.class, () -> client.dailyCloses(base, "HAL.NS", LocalDate.of(2025, 11, 26), LocalDate.of(2025, 11, 27))).getMessage().contains("HTTP 500"));
	}

	@Test
	void aZeroOrNegativeCloseIsLeftOut() {
		answer = "{\"chart\":{\"result\":[{\"timestamp\":[1764115200,1764201600],\"indicators\":{\"quote\":[{\"close\":[0,-1]}]}}],\"error\":null}}";
		assertTrue(client.dailyCloses(base, "HAL.NS", LocalDate.of(2025, 11, 26), LocalDate.of(2025, 11, 27)).isEmpty());
	}

	@Test
	void everyCallIsCountedOnceWithItsResult() {
		com.wealth.bss.nexus.service.IfApiUsageService usage = org.mockito.Mockito.mock(com.wealth.bss.nexus.service.IfApiUsageService.class);
		YahooClient counted = new YahooClient(usage);

		counted.dailyCloses(base, "HAL.NS", LocalDate.of(2025, 11, 26), LocalDate.of(2025, 11, 27));
		org.mockito.Mockito.verify(usage).recordExternal(org.mockito.ArgumentMatchers.eq("yahoo"), org.mockito.ArgumentMatchers.eq("candles"),
				org.mockito.ArgumentMatchers.eq(true), org.mockito.ArgumentMatchers.anyLong());

		code = 500;
		assertThrows(IllegalStateException.class, () -> counted.dailyCloses(base, "HAL.NS", LocalDate.of(2025, 11, 26), LocalDate.of(2025, 11, 27)));
		org.mockito.Mockito.verify(usage).recordExternal(org.mockito.ArgumentMatchers.eq("yahoo"), org.mockito.ArgumentMatchers.eq("candles"),
				org.mockito.ArgumentMatchers.eq(false), org.mockito.ArgumentMatchers.anyLong());
	}
}
