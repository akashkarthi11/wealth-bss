package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.sun.net.httpserver.HttpServer;
import com.wealth.bss.common.model.dao.IfWealthAccountDao;
import com.wealth.bss.common.model.dao.IfWealthInvestmentDao;
import com.wealth.bss.common.model.entity.WealthAccountEntity;
import com.wealth.bss.common.model.entity.WealthHoldingEntity;
import com.wealth.bss.common.model.entity.WealthInstrumentEntity;
import com.wealth.bss.config.AmfiClient;
import com.wealth.bss.config.CasReader;
import com.wealth.bss.nexus.service.IfNexusReadService;

// The mutual fund statement reader and the NAV refresh. The statement text is written in the layout CAMS and KFintech use, from general knowledge of it: a real statement may differ in details.
class MutualFundServiceImpleTest {

	private static final String USER = "11111111-1111-1111-1111-111111111111";
	private static final String ACCOUNT = "22222222-2222-2222-2222-222222222222";

	private static final String DETAILED = "Consolidated Account Statement\n01-Nov-2026 To 30-Nov-2026\nEmail Id: someone@example.com\n"
			+ "HDFC Mutual Fund\nFolio No: 12345678 / 0 PAN: ABCDE1234F KYC: OK PAN: OK\n"
			+ "G178-HDFC Flexi Cap Fund - Direct Plan - Growth (Non-Demat) - ISIN: INF179K01UT0(Advisor: DIRECT) Registrar : CAMS\n"
			+ "Opening Unit Balance: 10.000\n20-Nov-2026 Systematic Investment 1,000.00 0.678 1,474.9263 10.678\n"
			+ "Closing Unit Balance: 10.678 NAV on 28-Nov-2026: INR 1,480.1234 Total Cost Value: 14,500.00 Market Value on 28-Nov-2026: INR 15,804.76\n"
			+ "Folio No: 99887766 / 0 PAN: ABCDE1234F\n"
			+ "G178-HDFC Flexi Cap Fund - Direct Plan - Growth (Non-Demat) - ISIN: INF179K01UT0(Advisor: DIRECT) Registrar : CAMS\n"
			+ "Closing Unit Balance: 2.000 NAV on 28-Nov-2026: INR 1,480.1234 Total Cost Value: 2,500.00 Market Value on 28-Nov-2026: INR 2,960.25\n"
			+ "Parag Parikh Mutual Fund\nFolio No: 5550001 PAN: ABCDE1234F\n"
			+ "PP001-Parag Parikh Flexi Cap Fund - Direct Plan Growth - ISIN: INF879O01027 Registrar : KFINTECH\n"
			+ "Closing Unit Balance: 150.500 NAV on 28-Nov-2026: INR 82.4410 Valuation on 28-Nov-2026: INR 12,407.37\n"
			+ "Old Fund\nFolio No: 4440001\nOF9-Old Redeemed Fund - Growth - ISIN: INF000X01011 Registrar : CAMS\nClosing Unit Balance: 0.000 NAV on 28-Nov-2026: INR 10.00 Valuation on 28-Nov-2026: INR 0.00\n";

	private static final String SUMMARY = "Consolidated Account Statement\nSummary as on 30-Nov-2026\n"
			+ "Folio No. ISIN Scheme Name Cost Value Unit Balance NAV Date NAV Market Value Registrar\n"
			+ "12345678/0 INF179K01UT0 G178-HDFC Flexi Cap Fund - Direct Plan - Growth 17,000.00 12.678 28-Nov-2026 1,480.1234 18,765.01 CAMS\n"
			+ "5550001 INF879O01027 Parag Parikh Flexi Cap Fund - Direct Plan Growth 10,000.00 150.500 28-Nov-2026 82.4410 12,407.37 KFINTECH\n";

	private static final String AMFI = "Scheme Code;ISIN Div Payout/ ISIN Growth;ISIN Div Reinvestment;Scheme Name;Net Asset Value;Date\n\nOpen Ended Schemes(Equity Scheme - Flexi Cap Fund)\n\n"
			+ "118955;INF179K01UT0;-;HDFC Flexi Cap Fund - Growth Option - Direct Plan;1495.5000;01-Dec-2026\n"
			+ "122639;INF879O01027;INF879O01035;Parag Parikh Flexi Cap Fund;Direct Plan;Growth Option;83.1200;01-Dec-2026\n"
			+ "100001;INF111A01011;-;A fund with no NAV;N.A.;01-Dec-2026\n";

	private HttpServer server;
	private IfWealthAccountDao accounts;
	private IfWealthInvestmentDao investments;
	private IfNexusReadService read;
	private MutualFundServiceImple service;
	private volatile int amfiCode = 200;

	@BeforeEach
	void setUp() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/nav", exchange -> {
			byte[] bytes = AMFI.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(amfiCode, bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		});
		server.start();
		accounts = mock(IfWealthAccountDao.class);
		investments = mock(IfWealthInvestmentDao.class);
		read = mock(IfNexusReadService.class);
		service = new MutualFundServiceImple(accounts, investments, new AmfiClient(null, "http://127.0.0.1:" + server.getAddress().getPort() + "/nav"), read);
		WealthAccountEntity account = new WealthAccountEntity();
		account.setId(ACCOUNT);
		account.setAccountKey("mutual-funds");
		when(accounts.findByUser(any())).thenReturn(List.of(account));
		when(investments.saveBrokerHoldings(any(), any(), any(), any())).thenAnswer(i -> new int[] { ((List<?>) i.getArgument(3)).size(), 1 });
		when(investments.findHeldFunds()).thenReturn(List.of(fund("i1", "INF179K01UT0"), fund("i2", "INF879O01027"), fund("i3", "INF999Z01999")));
		when(investments.findFundHolders()).thenReturn(List.of(USER));
	}

	@AfterEach
	void tearDown() {
		server.stop(0);
	}

	private static WealthInstrumentEntity fund(String id, String isin) {
		WealthInstrumentEntity entity = new WealthInstrumentEntity();
		entity.setId(id);
		entity.setIsin(isin);
		return entity;
	}

	@Test
	void theDetailedStatementGivesOneFundPerIsinWithTheFoliosAddedUp() {
		List<CasReader.Fund> funds = CasReader.funds(DETAILED);

		assertEquals(2, funds.size(), "the fund with no units is left out");
		CasReader.Fund hdfc = funds.get(0);
		assertEquals("INF179K01UT0", hdfc.isin());
		assertEquals("HDFC Flexi Cap Fund - Direct Plan - Growth", hdfc.name());
		assertEquals(0, new BigDecimal("12.678").compareTo(hdfc.units()));
		assertEquals(0, new BigDecimal("1480.1234").compareTo(hdfc.nav()));
		assertEquals("2026-11-28", hdfc.navDay());
		assertEquals(0, new BigDecimal("18765.01").compareTo(hdfc.value()));
		assertEquals(0, new BigDecimal("17000").compareTo(hdfc.cost()));
		CasReader.Fund parag = funds.get(1);
		assertEquals("Parag Parikh Flexi Cap Fund - Direct Plan Growth", parag.name());
		assertEquals(0, new BigDecimal("150.5").compareTo(parag.units()));
		assertNull(parag.cost(), "this layout gives no cost value");
	}

	@Test
	void theSummaryStatementIsReadFromItsTable() {
		List<CasReader.Fund> funds = CasReader.funds(SUMMARY);
		assertEquals(2, funds.size());
		assertEquals("HDFC Flexi Cap Fund - Direct Plan - Growth", funds.get(0).name());
		assertEquals(0, new BigDecimal("12.678").compareTo(funds.get(0).units()));
		assertEquals(0, new BigDecimal("17000").compareTo(funds.get(0).cost()));
		assertEquals("2026-11-28", funds.get(1).navDay());
		assertEquals(0, new BigDecimal("12407.37").compareTo(funds.get(1).value()));
	}

	@Test
	void onlyAFundStatementIsTakenForOne() {
		assertTrue(service.isStatement(DETAILED));
		assertTrue(service.isStatement(SUMMARY));
		assertFalse(service.isStatement("Statement of account\nSavings account xx3731\n01-Nov-2026 UPI 500.00"));
		assertFalse(service.isStatement("Consolidated Account Statement of your bank accounts"));
		assertFalse(service.isStatement(null));
	}

	@Test
	void theFundsAreSavedIntoTheMutualFundsAccountAndTheNavsAreFetched() {
		List<String> lines = service.importStatement(USER, DETAILED);

		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<WealthHoldingEntity>> saved = ArgumentCaptor.forClass(List.class);
		verify(investments).saveBrokerHoldings(eq("owner"), eq(ACCOUNT), eq("cas"), saved.capture());
		WealthHoldingEntity hdfc = saved.getValue().get(0);
		assertEquals("indian_mutual_fund", hdfc.getInstrument().getAssetClass());
		assertEquals("INF179K01UT0", hdfc.getInstrument().getSymbol());
		assertEquals("unit", hdfc.getInstrument().getUnit());
		assertEquals("amfi", hdfc.getInstrument().getPriceSource());
		assertEquals(0, new BigDecimal("17000").compareTo(hdfc.getInvestedValue()));
		assertEquals(0, new BigDecimal("1480.1234").compareTo(hdfc.getLastPrice()));
		WealthHoldingEntity parag = saved.getValue().get(1);
		assertEquals(0, new BigDecimal("12407.37").compareTo(parag.getInvestedValue()), "no cost in the statement: units at its NAV");
		assertEquals("Mutual fund statement: 2 funds saved, 1 no longer held. See Investments.", lines.get(0));
		assertEquals("HDFC Flexi Cap Fund - Direct Plan - Growth: 12.678 units, ₹18765.01", lines.get(1));
		verify(investments).saveInstrumentPrices(eq("cron"), eq("i1"), eq("amfi"), any(), eq(List.of(new BigDecimal("1495.5000"))));
		verify(read, org.mockito.Mockito.atLeastOnce()).evict("investments", USER);
	}

	@Test
	void aStatementWithNoFundChangesNothing() {
		assertTrue(service.importStatement(USER, "Consolidated Account Statement\nNo holdings").isEmpty());
		verify(investments, never()).saveBrokerHoldings(any(), any(), any(), any());
	}

	@Test
	void theNavOfEveryHeldFundIsStoredAtTheEndOfItsDayAndAFundAmfiDoesNotListIsSkipped() {
		assertEquals(2, service.refreshNavs());

		ArgumentCaptor<List<Timestamp>> at = ArgumentCaptor.forClass(List.class);
		verify(investments).saveInstrumentPrices(eq("cron"), eq("i2"), eq("amfi"), at.capture(), eq(List.of(new BigDecimal("83.1200"))));
		assertEquals(Timestamp.from(java.time.Instant.parse("2026-12-01T17:30:00Z")), at.getValue().get(0), "23:00 India time on the NAV's day");
		verify(investments, never()).saveInstrumentPrices(any(), eq("i3"), any(), any(), any());
		verify(read).evict("accounts-overview", USER);
	}

	@Test
	void aFailingNavListOrNoFundHeldStoresNothingAndNeverThrows() {
		amfiCode = 500;
		assertEquals(0, service.refreshNavs());
		when(investments.findHeldFunds()).thenReturn(List.of());
		amfiCode = 200;
		assertEquals(0, service.refreshNavs());
		verify(investments, never()).saveInstrumentPrices(any(), any(), any(), any(), any());
	}
}
