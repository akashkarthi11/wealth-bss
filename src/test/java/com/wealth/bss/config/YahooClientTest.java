package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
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
	void dailyBarsCarryOpenHighLowCloseAndVolumeAndALeftOutGapDay() {
		answer = "{\"chart\":{\"result\":[{\"timestamp\":[1764115200,1764201600],\"indicators\":{\"quote\":[{\"open\":[100.0,null],\"high\":[103.5,104],\"low\":[99.25,100],\"close\":[101.5,102],\"volume\":[5000,6000]}]}}],\"error\":null}}";

		List<com.wealth.bss.config.AngelOneClient.Bar> bars = client.dailyBars(base, "HAL.NS", LocalDate.of(2025, 11, 26), LocalDate.of(2025, 11, 27));

		assertEquals(1, bars.size(), "a day with a missing price is left out");
		assertEquals("2025-11-26T00:00:00+05:30", bars.get(0).time());
		assertEquals(0, new java.math.BigDecimal("103.5").compareTo(bars.get(0).high()));
		assertEquals(0, new java.math.BigDecimal("99.25").compareTo(bars.get(0).low()));
		assertEquals(5000L, bars.get(0).volume());
	}

	@Test
	void fifteenMinuteBarsAreTheSessionsCandlesWithTheirIndiaStartTime() {
		// 2025-11-26: 09:00 (before the open), 09:15, 09:30 (no price), 15:15, 15:30 (the closing tick)
		answer = "{\"chart\":{\"result\":[{\"timestamp\":[1764127800,1764128700,1764129600,1764150300,1764151200],\"indicators\":{\"quote\":[{\"open\":[99,100.0,null,102,103],\"high\":[99.5,101.25,102,104,103],"
				+ "\"low\":[98,99.5,100,101.5,103],\"close\":[99,101,101,103.5,103],\"volume\":[10,5000,6000,7000,0]}]}}],\"error\":null}}";

		List<com.wealth.bss.config.AngelOneClient.Bar> bars = client.quarterBars(base, "HAL.NS", LocalDate.of(2025, 11, 26), LocalDate.of(2025, 11, 26));

		assertEquals("/v8/finance/chart/HAL.NS?period1=1764095400&period2=1764181800&interval=15m", seenPath.get());
		assertEquals(2, bars.size(), "only whole-priced candles that start inside the session");
		assertEquals("2025-11-26T09:15:00+05:30", bars.get(0).time());
		assertEquals(0, new java.math.BigDecimal("101.25").compareTo(bars.get(0).high()));
		assertEquals(5000L, bars.get(0).volume());
		assertEquals("2025-11-26T15:15:00+05:30", bars.get(1).time());
		assertEquals(0, new java.math.BigDecimal("103.5").compareTo(bars.get(1).close()));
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

	// 26 Nov 2025 in India: bars at 09:15 and 15:15 that day, one the day before and one the day after.
	private static final String HOURLY = "{\"chart\":{\"result\":[{\"timestamp\":[1764063900,1764128700,1764150300,1764215100],"
			+ "\"indicators\":{\"quote\":[{\"close\":[99.0,104.2,105.62000274658203,111.0]}]}}],\"error\":null}}";

	@Test
	void theLastTradeOfADayIsItsLastHourlyBarWithAPrice() {
		answer = HOURLY;
		assertEquals(new java.math.BigDecimal("105.6200"), client.lastTradeOfDay(base, "HAL.NS", LocalDate.of(2025, 11, 26)));
		// that one India day whole, by the hour
		assertEquals("/v8/finance/chart/HAL.NS?period1=1764095400&period2=1764181800&interval=1h", seenPath.get());

		answer = HOURLY.replace("105.62000274658203", "null");
		assertEquals(new java.math.BigDecimal("104.2000"), client.lastTradeOfDay(base, "HAL.NS", LocalDate.of(2025, 11, 26)), "a bar with no price is passed over");
	}

	@Test
	void aDayWithNoHourlyBarsHasNoLastTradeAndARefusalIsAFailure() {
		answer = "{\"chart\":{\"result\":[{\"meta\":{\"symbol\":\"HAL.NS\"},\"indicators\":{\"quote\":[{}]}}],\"error\":null}}";
		assertNull(client.lastTradeOfDay(base, "HAL.NS", LocalDate.of(2025, 11, 29)), "a weekend: Yahoo answers with no bars");
		answer = HOURLY;
		assertNull(client.lastTradeOfDay(base, "HAL.NS", LocalDate.of(2025, 11, 29)), "bars of other days are not that day's");

		answer = "{\"chart\":{\"result\":null,\"error\":{\"description\":\"1h data not available\"}}}";
		code = 422;
		assertTrue(assertThrows(IllegalStateException.class, () -> client.lastTradeOfDay(base, "HAL.NS", LocalDate.of(2023, 1, 2))).getMessage().contains("HTTP 422"));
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
