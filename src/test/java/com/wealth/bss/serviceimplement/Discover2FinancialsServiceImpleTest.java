package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.JsonNode;
import com.wealth.bss.common.model.dao.IfWealthResearchSourceDao;
import com.wealth.bss.common.model.entity.WealthResearchSourceEntity;
import com.wealth.bss.config.NseFilingClient;
import com.wealth.bss.config.NseFilingClient.Filing;
import com.wealth.bss.serviceimplement.Discover2FinancialsServiceImple.Period;

class Discover2FinancialsServiceImpleTest {

	private static final BigDecimal CR = BigDecimal.valueOf(10_000_000L);

	private static BigDecimal cr(long crore) {
		return CR.multiply(BigDecimal.valueOf(crore));
	}

	// Twelve quarters ending 2026-09-30 going back: revenue 120 / 100 / 80 crore a quarter in each of the three years, profit a tenth of it, eps 2 a quarter.
	private static List<Period> twelveQuarters() {
		List<Period> periods = new ArrayList<>();
		LocalDate end = LocalDate.of(2026, 9, 30);
		for (int i = 0; i < 12; i++) {
			long revenue = i < 4 ? 120 : i < 8 ? 100 : 80;
			LocalDate e = end.minusMonths(3L * i).withDayOfMonth(end.minusMonths(3L * i).lengthOfMonth());
			periods.add(new Period(e, 3, cr(revenue), cr(revenue / 10), cr(revenue / 8), new BigDecimal("2"), i == 0 ? cr(1000) : null, i == 0 ? cr(480) : null, null));
		}
		return periods;
	}

	@Test
	void growthMarginReturnOnEquityAndValuationAreWorkedOutFromTheFiledFigures() {
		List<Period> periods = twelveQuarters();
		periods.add(new Period(LocalDate.of(2026, 3, 31), 12, cr(450), cr(40), null, null, null, null, cr(60)));

		JsonNode evidence = Discover2FinancialsServiceImple.evidence(periods, new BigDecimal("200"), "2026-09-30");
		JsonNode m = evidence.path("metrics");

		assertEquals(12, m.path("quarters_used").asInt());
		assertEquals(20.0, m.path("revenue_growth_yoy_pct").asDouble(), 0.001);
		assertEquals(20.0, m.path("profit_growth_yoy_pct").asDouble(), 0.001);
		assertEquals(20.0, m.path("ttm_revenue_growth_pct").asDouble(), 0.001);
		assertEquals(22.47, m.path("revenue_cagr_2y_pct").asDouble(), 0.01);
		assertEquals(10.0, m.path("net_margin_pct").asDouble(), 0.001);
		assertEquals(10.0, m.path("return_on_equity_pct").asDouble(), 0.001, "48 crore a year on 480 crore of equity");
		assertEquals(48.0, m.path("equity_to_assets_pct").asDouble(), 0.001);
		assertEquals(1.5, m.path("operating_cash_flow_to_profit").asDouble(), 0.001);
		assertEquals(25.0, m.path("pe_ratio").asDouble(), 0.001, "200 over a year's eps of 8");
		assertEquals(6.0, m.path("shares_crore").asDouble(), 0.001);
		assertEquals(2.5, m.path("price_to_book").asDouble(), 0.001);
		assertEquals("2026-09-30", evidence.path("latest_period_end").asText());
		assertEquals(13, evidence.path("periods").size());
		assertEquals(120.0, evidence.path("periods").get(0).path("revenue_cr").asDouble(), 0.001);
		assertTrue(evidence.path("not_computable").toString().contains("roce"));
		assertTrue(evidence.path("not_computable").toString().contains("debt"));
	}

	@Test
	void aMetricTheFilingsDoNotAllowIsAbsentNotGuessed() {
		List<Period> periods = new ArrayList<>(twelveQuarters().subList(0, 4));
		JsonNode m = Discover2FinancialsServiceImple.evidence(periods, null, "2026-09-30").path("metrics");
		assertEquals(4, m.path("quarters_used").asInt());
		assertFalse(m.has("revenue_growth_yoy_pct"), "no quarter a year before");
		assertFalse(m.has("ttm_revenue_growth_pct"), "no earlier four quarters");
		assertFalse(m.has("revenue_cagr_2y_pct"));
		assertFalse(m.has("pe_ratio"), "no price given");
		assertFalse(m.has("operating_cash_flow_to_profit"), "no cash flow filed");
		assertEquals(10.0, m.path("net_margin_pct").asDouble(), 0.001, "the last four quarters are enough for a margin");
	}

	@Test
	void aGapBetweenQuartersEndsTheChain() {
		List<Period> periods = twelveQuarters();
		periods.remove(2);
		assertEquals(2, Discover2FinancialsServiceImple.chain(sorted(periods)).size());
	}

	@Test
	void aLossMakingEarlierPeriodGivesNoGrowthRate() {
		List<Period> periods = twelveQuarters();
		periods.set(4, new Period(periods.get(4).end(), 3, cr(100), cr(-5), null, null, null, null, null));
		JsonNode m = Discover2FinancialsServiceImple.evidence(periods, null, "2026-09-30").path("metrics");
		assertFalse(m.has("profit_growth_yoy_pct"), "a growth rate off a loss means nothing");
		assertTrue(m.has("revenue_growth_yoy_pct"));
	}

	private static List<Period> sorted(List<Period> periods) {
		List<Period> copy = new ArrayList<>(periods);
		copy.sort(java.util.Comparator.comparing(Period::end).reversed());
		return copy;
	}

	@Test
	void storingIsSkippedWhenTheNewestFilingIsAlreadyInTheHistory() {
		NseFilingClient nse = mock(NseFilingClient.class);
		IfWealthResearchSourceDao sourceDao = mock(IfWealthResearchSourceDao.class);
		Filing filing = new Filing("AAA", "AAA Ltd", "2026-09", LocalDate.of(2026, 9, 30), "https://nse.test/a.xml", "2026-11-01T00:00:00Z", "consolidated", "", "1", "", "");
		when(nse.filingsByPeriod("AAA")).thenReturn(List.of(List.of(filing)));
		WealthResearchSourceEntity stored = new WealthResearchSourceEntity();
		stored.setSourceType("financial_history");
		stored.setEvidence("{\"latest_period_end\": \"2026-09-30\", \"periods\": []}");
		when(sourceDao.findPackSources("AAA")).thenReturn(List.of(stored));
		Discover2FinancialsServiceImple service = new Discover2FinancialsServiceImple(nse, sourceDao, 0);

		assertEquals("history up to date", service.collect("AAA", new BigDecimal("100")));

		verify(nse, never()).xbrl(anyString());
		verify(sourceDao, never()).saveShared(anyString(), any());
	}

	private static final String XBRL = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><xbrli:xbrl xmlns:xbrli=\"http://www.xbrl.org/2003/instance\" xmlns:in-capmkt=\"http://www.sebi.gov.in/xbrl/in-capmkt\">"
			+ "<xbrli:context id=\"OneD\"><xbrli:entity><xbrli:identifier scheme=\"x\">X</xbrli:identifier></xbrli:entity><xbrli:period><xbrli:startDate>2026-07-01</xbrli:startDate>"
			+ "<xbrli:endDate>2026-09-30</xbrli:endDate></xbrli:period></xbrli:context>"
			+ "<in-capmkt:RevenueFromOperations contextRef=\"OneD\" unitRef=\"INR\">1200000000</in-capmkt:RevenueFromOperations>"
			+ "<in-capmkt:ProfitLossForPeriod contextRef=\"OneD\" unitRef=\"INR\">120000000</in-capmkt:ProfitLossForPeriod></xbrli:xbrl>";

	private static Filing filing(String address, String basis) {
		return new Filing("AAA", "AAA Ltd", "2026-09", LocalDate.of(2026, 9, 30), address, "2026-11-01T00:00:00Z", basis, "", "1", "", "");
	}

	// What LT showed on 2026-12-14: NSE lists a revision whose document answers 404, and the original of the same period is still there.
	@Test
	void aRevisionNseNoLongerHasGivesWayToTheNextFilingOfThatPeriodOnTheSameBasis() {
		NseFilingClient nse = mock(NseFilingClient.class);
		IfWealthResearchSourceDao sourceDao = mock(IfWealthResearchSourceDao.class);
		when(nse.filingsByPeriod("AAA")).thenReturn(List.of(List.of(filing("https://nse.test/revision.xml", "Consolidated"), filing("https://nse.test/original.xml", "Consolidated"),
				filing("https://nse.test/standalone.xml", "Standalone"))));
		when(sourceDao.findPackSources("AAA")).thenReturn(List.of());
		when(nse.xbrl("https://nse.test/revision.xml")).thenThrow(new NseFilingClient.NotFound("NSE does not have that document (HTTP 404)"));
		when(nse.xbrl("https://nse.test/original.xml")).thenReturn(XBRL);

		assertEquals("history stored, 1 filings", new Discover2FinancialsServiceImple(nse, sourceDao, 0).collect("AAA", null));

		verify(nse, never()).xbrl("https://nse.test/standalone.xml");
		ArgumentCaptor<WealthResearchSourceEntity> row = ArgumentCaptor.forClass(WealthResearchSourceEntity.class);
		verify(sourceDao).saveShared(anyString(), row.capture());
		JsonNode evidence = Discover2JobServiceImple.parseObject(row.getValue().getEvidence());
		assertEquals("Consolidated", evidence.path("basis").asText());
		assertEquals(120.0, evidence.path("periods").get(0).path("revenue_cr").asDouble(), 0.001);
		assertEquals("verified", row.getValue().getVerificationStatus());
		assertEquals("https://www.nseindia.com/companies-listing/corporate-integrated-filing?symbol=AAA#results-history", row.getValue().getUrl(), "the table refuses anything but a web address");
	}

	@Test
	void aPeriodFiledOnlyOnAnotherBasisIsLeftOutAndARealRefusalIsPassedOn() {
		NseFilingClient nse = mock(NseFilingClient.class);
		IfWealthResearchSourceDao sourceDao = mock(IfWealthResearchSourceDao.class);
		Filing older = new Filing("AAA", "AAA Ltd", "2026-06", LocalDate.of(2026, 6, 30), "https://nse.test/june-standalone.xml", "2026-08-01T00:00:00Z", "Standalone", "", "1", "", "");
		when(nse.filingsByPeriod("AAA")).thenReturn(List.of(List.of(filing("https://nse.test/sept.xml", "Consolidated")), List.of(older)));
		when(sourceDao.findPackSources("AAA")).thenReturn(List.of());
		when(nse.xbrl("https://nse.test/sept.xml")).thenReturn(XBRL);

		assertEquals("history stored, 1 filings", new Discover2FinancialsServiceImple(nse, sourceDao, 0).collect("AAA", null));
		verify(nse, never()).xbrl("https://nse.test/june-standalone.xml");

		when(nse.xbrl("https://nse.test/sept.xml")).thenThrow(new NseFilingClient.Unavailable("NSE refused the request (HTTP 403)"));
		org.junit.jupiter.api.Assertions.assertThrows(NseFilingClient.Unavailable.class, () -> new Discover2FinancialsServiceImple(nse, sourceDao, 0).collect("AAA", null));
	}

	@Test
	void aShareWithNoFilingsStoresNothing() {
		NseFilingClient nse = mock(NseFilingClient.class);
		IfWealthResearchSourceDao sourceDao = mock(IfWealthResearchSourceDao.class);
		when(nse.filingsByPeriod("ETF")).thenReturn(List.of());
		assertEquals("no filings", new Discover2FinancialsServiceImple(nse, sourceDao, 0).collect("ETF", null));
		ArgumentCaptor<WealthResearchSourceEntity> row = ArgumentCaptor.forClass(WealthResearchSourceEntity.class);
		verify(sourceDao, never()).saveShared(anyString(), row.capture());
	}
}
