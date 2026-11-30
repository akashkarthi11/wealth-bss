package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.wealth.bss.nexus.service.IfApiUsageService;

// The client against a local server that answers like NSE's filing index, including its redirect, with the allowed-address rule opened to the local server only.
class NseFilingClientTest {

	private HttpServer server;
	private String base;
	private final AtomicReference<String> query = new AtomicReference<>();
	private final AtomicReference<String> referer = new AtomicReference<>();
	private final AtomicReference<String> agent = new AtomicReference<>();
	private volatile String indexAnswer = "{\"data\":[]}";
	private volatile int indexCode = 200;
	private volatile String xbrlAnswer = "<xbrl/>";
	private IfApiUsageService usage;
	private NseFilingClient client;

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		// NSE moved its address: the old path answers with a redirect to the new one
		server.createContext("/old/api/integrated-filing-results", exchange -> {
			exchange.getResponseHeaders().add("Location", base + "/new/api/integrated-filing-results?" + exchange.getRequestURI().getRawQuery());
			exchange.sendResponseHeaders(301, -1);
			exchange.close();
		});
		server.createContext("/new/api/integrated-filing-results", exchange -> {
			query.set(exchange.getRequestURI().getRawQuery());
			referer.set(exchange.getRequestHeaders().getFirst("Referer"));
			agent.set(exchange.getRequestHeaders().getFirst("User-Agent"));
			reply(exchange, indexCode, indexAnswer);
		});
		server.createContext("/xbrl", exchange -> reply(exchange, 200, xbrlAnswer));
		server.start();
		base = "http://127.0.0.1:" + server.getAddress().getPort();
		usage = mock(IfApiUsageService.class);
		client = new NseFilingClient(usage, base + "/old/api/integrated-filing-results", uri -> uri != null && "127.0.0.1".equals(uri.getHost()));
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private void reply(HttpExchange exchange, int code, String body) throws IOException {
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		exchange.sendResponseHeaders(code, bytes.length);
		exchange.getResponseBody().write(bytes);
		exchange.close();
	}

	private String row(String symbol, String quarter, String consolidated, String created, String revised, String xbrl) {
		return "{\"symbol\":\"" + symbol + "\",\"type\":\"Integrated Filing- Financials\",\"qe_Date\":\"" + quarter + "\",\"consolidated\":\"" + consolidated + "\",\"cmName\":\"Hindustan Aeronautics Limited\","
				+ "\"smName\":\"HAL\",\"creation_Date\":\"" + created + "\",\"revised_Date\":" + (revised == null ? "null" : "\"" + revised + "\"") + ",\"xbrl\":\"" + xbrl + "\",\"seq_Id\":\"212713\","
				+ "\"type_Sub\":\"Original\",\"audited\":\"Audited\",\"revision_Remark\":null}";
	}

	@Test
	void theNewestReportingPeriodWinsThenTheConsolidatedFilingAndTheCompanyNameComesFromNse() {
		indexAnswer = "{\"data\":[" + row("HAL", "30-JUN-2026", "Consolidated", "12-Aug-2026 10:00:00", null, base + "/xbrl/june.xml") + ","
				+ row("HAL", "30-SEP-2026", "Non-Consolidated", "12-Nov-2026 15:38:17", null, base + "/xbrl/sept-standalone.xml") + ","
				+ row("HAL", "30-SEP-2026", "Consolidated", "12-Nov-2026 15:38:17", null, base + "/xbrl/sept.xml") + ","
				+ row("HAL", "31-MAR-2026", "Consolidated", "20-May-2026 10:00:00", null, base + "/xbrl/march.xml") + "]}";

		NseFilingClient.Filing filing = client.latestFiling("hal").orElseThrow();

		assertEquals(base + "/xbrl/sept.xml", filing.xbrlUrl());
		assertEquals("2026-09", filing.period());
		assertEquals(java.time.LocalDate.of(2026, 9, 30), filing.periodEnd());
		assertEquals("Hindustan Aeronautics Limited", filing.company());
		assertEquals("Consolidated", filing.consolidated());
		assertEquals("HAL", filing.symbol());
		assertEquals("2026-11-12T10:08:17Z", filing.filedAt(), "15:38:17 Indian time");
		assertTrue(query.get().contains("symbol=hal") && query.get().contains("type=Integrated%20Filing-%20Financials") && query.get().contains("index=equities"), query.get());
		assertEquals("https://www.nseindia.com/companies-listing/corporate-integrated-filing", referer.get());
		assertTrue(agent.get().startsWith("Mozilla/5.0"));
	}

	@Test
	void aLaterRevisionOfTheSamePeriodWins() {
		indexAnswer = "{\"data\":[" + row("HAL", "30-SEP-2026", "Consolidated", "12-Nov-2026 15:38:17", null, base + "/xbrl/original.xml") + ","
				+ row("HAL", "30-SEP-2026", "Consolidated", "12-Nov-2026 15:38:17", "14-Nov-2026 09:00:00", base + "/xbrl/revised.xml") + "]}";

		assertEquals(base + "/xbrl/revised.xml", client.latestFiling("HAL").orElseThrow().xbrlUrl());
	}

	@Test
	void rowsOfAnotherSymbolOrWithoutAnAllowedAddressOrADateAreLeftOut() {
		indexAnswer = "{\"data\":[" + row("BEL", "30-SEP-2026", "Consolidated", "12-Nov-2026 15:38:17", null, base + "/xbrl/bel.xml") + ","
				+ row("HAL", "30-SEP-2026", "Consolidated", "12-Nov-2026 15:38:17", null, "https://evil.example.com/x.xml") + ","
				+ row("HAL", "not a date", "Consolidated", "12-Nov-2026 15:38:17", null, base + "/xbrl/bad-date.xml") + ","
				+ row("HAL", "30-JUN-2026", "Consolidated", "12-Aug-2026 10:00:00", null, base + "/xbrl/june.xml") + "]}";

		assertEquals(base + "/xbrl/june.xml", client.latestFiling("HAL").orElseThrow().xbrlUrl());
	}

	@Test
	void noRowsMeansNoFilingAndAnotherShapeOrARefusalIsAFailure() {
		assertFalse(client.latestFiling("TATAGOLD").isPresent());

		indexAnswer = "{\"unexpected\":true}";
		assertTrue(assertThrows(IllegalStateException.class, () -> client.latestFiling("HAL")).getMessage().contains("another shape"));
		indexAnswer = "not json";
		assertTrue(assertThrows(IllegalStateException.class, () -> client.latestFiling("HAL")).getMessage().contains("JSON"));
		indexCode = 403;
		assertTrue(assertThrows(IllegalStateException.class, () -> client.latestFiling("HAL")).getMessage().contains("HTTP 403"));
	}

	@Test
	void anXbrlDocumentIsDownloadedOnlyFromAnAllowedAddress() {
		xbrlAnswer = "<xbrl>ok</xbrl>";

		assertEquals("<xbrl>ok</xbrl>", client.xbrl(base + "/xbrl/x.xml"));
		assertEquals("The filing address is not an NSE https address", assertThrows(IllegalStateException.class, () -> client.xbrl("https://evil.example.com/x.xml")).getMessage());
		assertEquals("The filing address is not an NSE https address", assertThrows(IllegalStateException.class, () -> client.xbrl("http://www.nseindia.com/x.xml")).getMessage(), "http is not allowed");
		assertEquals("The filing address is not valid", assertThrows(IllegalStateException.class, () -> client.xbrl("a b c")).getMessage());
	}

	@Test
	void theRealAddressRuleAllowsOnlyHttpsOnNseHosts() {
		assertTrue(NseFilingClient.isNseAddress(URI.create("https://nsearchives.nseindia.in/corporate/xbrl/a.xml")));
		assertTrue(NseFilingClient.isNseAddress(URI.create("https://www.nseindia.com/api/x")));
		assertTrue(NseFilingClient.isNseAddress(URI.create("https://NSEARCHIVES.nseindia.com/a")));
		assertFalse(NseFilingClient.isNseAddress(URI.create("http://nsearchives.nseindia.com/a")));
		assertFalse(NseFilingClient.isNseAddress(URI.create("https://nseindia.com.evil.example/a")));
		assertFalse(NseFilingClient.isNseAddress(URI.create("https://evil.example/nseindia.com")));
		assertFalse(NseFilingClient.isNseAddress(null));
	}

	@Test
	void everyCallIsCountedOnceWithItsResult() {
		indexAnswer = "{\"data\":[]}";
		client.latestFiling("HAL");
		verify(usage).recordExternal(eq("nse-filings"), eq("filings"), eq(true), anyLong());

		indexCode = 500;
		assertThrows(IllegalStateException.class, () -> client.latestFiling("HAL"));
		verify(usage).recordExternal(eq("nse-filings"), eq("filings"), eq(false), anyLong());
		verify(usage, org.mockito.Mockito.never()).recordExternal(any(), eq("xbrl"), org.mockito.ArgumentMatchers.anyBoolean(), anyLong());
	}
}
