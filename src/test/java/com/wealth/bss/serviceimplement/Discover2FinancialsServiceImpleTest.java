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
		when(nse.filings("AAA")).thenReturn(List.of(filing));
		WealthResearchSourceEntity stored = new WealthResearchSourceEntity();
		stored.setSourceType("financial_history");
		stored.setEvidence("{\"latest_period_end\": \"2026-09-30\", \"periods\": []}");
		when(sourceDao.findPackSources("AAA")).thenReturn(List.of(stored));
		Discover2FinancialsServiceImple service = new Discover2FinancialsServiceImple(nse, sourceDao, 0);

		assertEquals("history up to date", service.collect("AAA", new BigDecimal("100")));

		verify(nse, never()).xbrl(anyString());
		verify(sourceDao, never()).saveShared(anyString(), any());
	}

	@Test
	void aShareWithNoFilingsStoresNothing() {
		NseFilingClient nse = mock(NseFilingClient.class);
		IfWealthResearchSourceDao sourceDao = mock(IfWealthResearchSourceDao.class);
		when(nse.filings("ETF")).thenReturn(List.of());
		assertEquals("no filings", new Discover2FinancialsServiceImple(nse, sourceDao, 0).collect("ETF", null));
		ArgumentCaptor<WealthResearchSourceEntity> row = ArgumentCaptor.forClass(WealthResearchSourceEntity.class);
		verify(sourceDao, never()).saveShared(anyString(), row.capture());
	}
}
