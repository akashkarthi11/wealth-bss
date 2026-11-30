package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthInvestmentDao;
import com.wealth.bss.common.model.dao.IfWealthResearchSourceDao;
import com.wealth.bss.common.model.entity.WealthInstrumentEntity;
import com.wealth.bss.common.model.entity.WealthResearchSourceEntity;
import com.wealth.bss.config.NseFilingClient;
import com.wealth.bss.config.NseFilingClient.Filing;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.advisor.EvidenceDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class StockEvidenceServiceImpleTest {

	private static final String USER = "11111111-1111-1111-1111-111111111111";
	private static final String XBRL = "<?xml version=\"1.0\"?><xbrli:xbrl xmlns:xbrli=\"http://www.xbrl.org/2003/instance\" xmlns:in-capmkt=\"http://www.sebi.gov.in/xbrl/in-capmkt\">"
			+ "<xbrli:context id=\"OneD\"><xbrli:entity><xbrli:identifier scheme=\"x\">X</xbrli:identifier></xbrli:entity><xbrli:period><xbrli:startDate>2026-07-01</xbrli:startDate><xbrli:endDate>2026-09-30</xbrli:endDate>"
			+ "</xbrli:period></xbrli:context><xbrli:context id=\"OneI\"><xbrli:entity><xbrli:identifier scheme=\"x\">X</xbrli:identifier></xbrli:entity><xbrli:period><xbrli:instant>2026-09-30</xbrli:instant></xbrli:period></xbrli:context>"
			+ "<in-capmkt:RevenueFromOperations contextRef=\"OneD\" unitRef=\"INR\">76132500000</in-capmkt:RevenueFromOperations>"
			+ "<in-capmkt:ProfitLossForPeriod contextRef=\"OneD\" unitRef=\"INR\">19356400000</in-capmkt:ProfitLossForPeriod>"
			+ "<in-capmkt:BasicEarningsLossPerShareFromContinuingAndDiscontinuedOperations contextRef=\"OneD\" unitRef=\"INRPerShare\">28.94</in-capmkt:BasicEarningsLossPerShareFromContinuingAndDiscontinuedOperations>"
			+ "<in-capmkt:Assets contextRef=\"OneI\" unitRef=\"INR\">1458846600000</in-capmkt:Assets><in-capmkt:Equity contextRef=\"OneI\" unitRef=\"INR\">440028500000</in-capmkt:Equity>"
			+ "<in-capmkt:Symbol contextRef=\"OneD\">HAL</in-capmkt:Symbol></xbrli:xbrl>";

	private IfRequestContextService context;
	private IfWealthInvestmentDao investments;
	private IfWealthResearchSourceDao sources;
	private NseFilingClient nse;
	private StockEvidenceServiceImple service;

	@BeforeEach
	void setUp() {
		context = mock(IfRequestContextService.class);
		investments = mock(IfWealthInvestmentDao.class);
		sources = mock(IfWealthResearchSourceDao.class);
		nse = mock(NseFilingClient.class);
		service = new StockEvidenceServiceImple(context, investments, sources, nse, 0L, Runnable::run);
		RequestHeaderUtil.setUserId(USER);
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static WealthInstrumentEntity stock(String symbol) {
		WealthInstrumentEntity entity = new WealthInstrumentEntity();
		entity.setId("id-" + symbol);
		entity.setSymbol(symbol);
		entity.setExchange("NSE");
		return entity;
	}

	private static Filing filing(String symbol, String period, String url) {
		return new Filing(symbol, "Hindustan Aeronautics Limited", period, LocalDate.parse(period + "-30"), url, "2026-11-12T10:08:17Z", "Consolidated", "Audited", "212713", "Original", "");
	}

	@Test
	void aNewStatementIsReadFromTheFiledXbrlAndStoredAsVerifiedEvidenceSharedByEveryRun() throws Exception {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("HAL")));
		when(nse.latestFiling("HAL")).thenReturn(Optional.of(filing("HAL", "2026-09", "https://nsearchives.nseindia.in/x.xml")));
		when(nse.xbrl("https://nsearchives.nseindia.in/x.xml")).thenReturn(XBRL);

		var run = service.collect();

		assertFalse(run.isRunning());
		assertEquals(1, run.getStored());
		assertEquals("1 stock: 1 statements stored", run.getNote());
		ArgumentCaptor<WealthResearchSourceEntity> saved = ArgumentCaptor.forClass(WealthResearchSourceEntity.class);
		verify(sources).saveShared(eq("owner"), saved.capture());
		WealthResearchSourceEntity row = saved.getValue();
		assertEquals("HAL", row.getTicker());
		assertEquals("financial_statement", row.getSourceType());
		assertEquals("NSE", row.getPublisher());
		assertEquals("verified", row.getVerificationStatus());
		assertEquals("https://nsearchives.nseindia.in/x.xml", row.getUrl());
		assertEquals(Timestamp.from(Instant.parse("2026-11-12T10:08:17Z")), row.getPublishedAt());
		assertTrue(row.getTitle().contains("2026-09") && row.getTitle().contains("Hindustan Aeronautics Limited") && row.getTitle().contains("Consolidated"));
		JsonNode evidence = new ObjectMapper().readTree(row.getEvidence());
		assertEquals("Hindustan Aeronautics Limited", evidence.path("company").asText());
		assertEquals("2026-09", evidence.path("reporting_period").asText());
		assertEquals("2026-09-30", evidence.path("reporting_period_end").asText());
		assertEquals(76132500000L, evidence.path("figures").path("revenue").path("value").asLong());
		assertEquals("28.94", evidence.path("figures").path("eps").path("value").asText());
		assertEquals("nse_integrated_filing_index", evidence.path("match_basis").asText());
		assertTrue(evidence.path("note").asText().contains("No third-party figures"));
	}

	@Test
	void aStatementThatIsAlreadyStoredIsNotDownloadedAgain() {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("HAL")));
		when(nse.latestFiling("HAL")).thenReturn(Optional.of(filing("HAL", "2026-09", "https://nsearchives.nseindia.in/x.xml")));
		when(sources.existsShared("HAL", "https://nsearchives.nseindia.in/x.xml")).thenReturn(true);

		var run = service.collect();

		assertEquals(1, run.getSkipped());
		assertEquals(0, run.getStored());
		assertEquals("1 stock: 0 statements stored, 1 already up to date", run.getNote());
		verify(nse, never()).xbrl(any());
		verify(sources, never()).saveShared(any(), any());
	}

	@Test
	void aStockWithNoFilingIsCountedAsNoneAndAFailureOrAMismatchIsReportedAndTheOthersGoOn() {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("TATAGOLD"), stock("BAD"), stock("OTHER"), stock("LATE"), stock("HAL")));
		when(nse.latestFiling("TATAGOLD")).thenReturn(Optional.empty());
		when(nse.latestFiling("BAD")).thenThrow(new IllegalStateException("NSE refused the request (HTTP 403)"));
		when(nse.latestFiling("OTHER")).thenReturn(Optional.of(filing("OTHER", "2026-09", "https://nsearchives.nseindia.in/other.xml")));
		when(nse.xbrl("https://nsearchives.nseindia.in/other.xml")).thenReturn(XBRL);
		when(nse.latestFiling("LATE")).thenReturn(Optional.of(filing("LATE", "2026-06", "https://nsearchives.nseindia.in/late.xml")));
		when(nse.xbrl("https://nsearchives.nseindia.in/late.xml")).thenReturn(XBRL);
		when(nse.latestFiling("HAL")).thenReturn(Optional.of(filing("HAL", "2026-09", "https://nsearchives.nseindia.in/hal.xml")));
		when(nse.xbrl("https://nsearchives.nseindia.in/hal.xml")).thenReturn(XBRL);

		var run = service.collect();

		assertEquals(5, run.getStocks());
		assertEquals(5, run.getProcessed());
		assertEquals(1, run.getStored(), "only HAL: OTHER's filing says it is HAL's, LATE's period differs from NSE's index");
		assertEquals(1, run.getNone());
		assertEquals(3, run.getFailed());
		assertEquals("5 stocks: 1 statements stored; NSE lists no statement for TATAGOLD; failed: BAD, OTHER, LATE. Collect again to try them again", run.getNote());
		verify(sources, org.mockito.Mockito.times(1)).saveShared(any(), any());
	}

	@Test
	void aDocumentThatIsNotXbrlFailsThatStockOnly() {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("HAL")));
		when(nse.latestFiling("HAL")).thenReturn(Optional.of(filing("HAL", "2026-09", "https://nsearchives.nseindia.in/x.xml")));
		when(nse.xbrl(any())).thenReturn("<html>Access Denied</html>");

		var run = service.collect();

		assertEquals(1, run.getFailed());
		verify(sources, never()).saveShared(any(), any());
	}

	@Test
	void collectingAndReadingAreForAnAdminOnly() {
		doThrow(new KarthiException(BaseError.PROVIDER_INVALID)).when(context).requireAdmin();

		assertEquals(BaseError.PROVIDER_INVALID, assertThrows(KarthiException.class, () -> service.collect()).getMessage());
		assertEquals(BaseError.PROVIDER_INVALID, assertThrows(KarthiException.class, () -> service.status()).getMessage());
		assertEquals(BaseError.PROVIDER_INVALID, assertThrows(KarthiException.class, () -> service.list()).getMessage());
		verify(nse, never()).latestFiling(any());
	}

	@Test
	void aSecondPressWhileItRunsOnlyShowsTheProgressAndALaterOneStartsAgain() {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("HAL"), stock("BEL")));
		java.util.List<String> seen = new java.util.ArrayList<>();
		when(nse.latestFiling(any())).thenAnswer(i -> {
			var progress = service.collect();
			seen.add(progress.isRunning() + ":" + progress.getProcessed() + "/" + progress.getStocks());
			return Optional.empty();
		});

		var done = service.collect();

		assertEquals(java.util.List.of("true:0/2", "true:1/2"), seen.subList(0, 2));
		assertFalse(done.isRunning());
		assertEquals(2, done.getNone());
		verify(nse, org.mockito.Mockito.times(2)).latestFiling(any());
		service.collect();
		verify(nse, org.mockito.Mockito.times(4)).latestFiling(any());
		assertFalse(service.status().isRunning());
	}

	@Test
	void theStatusIsIdleBeforeAnyCollection() {
		var idle = service.status();

		assertFalse(idle.isRunning());
		assertEquals(0, idle.getStocks());
		assertNull(idle.getNote());
	}

	@Test
	void theListHasEveryHeldStockWithItsNewestStatementAndNoneWhereThereIsNone() {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("HAL"), stock("TATAGOLD")));
		WealthResearchSourceEntity stored = new WealthResearchSourceEntity();
		stored.setTicker("HAL");
		stored.setPublishedAt(Timestamp.from(Instant.parse("2026-11-12T10:08:17Z")));
		stored.setEvidence("{\"company\":\"Hindustan Aeronautics Limited\",\"reporting_period\":\"2026-09\",\"consolidated\":\"Consolidated\",\"figures\":{\"revenue\":{\"value\":76132500000},"
				+ "\"net_profit\":{\"value\":19356400000},\"eps\":{\"value\":28.94},\"total_assets\":{\"value\":1458846600000}}}");
		when(sources.findLatestStatements()).thenReturn(List.of(stored));

		EvidenceDto result = service.list();

		assertEquals(2, result.getStatements().size());
		var hal = result.getStatements().get(0);
		assertEquals("HAL", hal.getSymbol());
		assertEquals("stored", hal.getStatus());
		assertEquals("Hindustan Aeronautics Limited", hal.getCompany());
		assertEquals("2026-09", hal.getPeriod());
		assertEquals("Consolidated", hal.getConsolidated());
		assertEquals(0, new BigDecimal("76132500000").compareTo(hal.getRevenue()));
		assertEquals(0, new BigDecimal("19356400000").compareTo(hal.getNetProfit()));
		assertEquals(0, new BigDecimal("28.94").compareTo(hal.getEps()));
		assertNull(hal.getTotalEquity(), "a figure the statement does not carry is empty");
		assertEquals(Timestamp.from(Instant.parse("2026-11-12T10:08:17Z")), hal.getFiledAt());
		var gold = result.getStatements().get(1);
		assertEquals("TATAGOLD", gold.getSymbol());
		assertEquals("none", gold.getStatus());
		assertNull(gold.getPeriod());
		assertFalse(result.getRun().isRunning());
	}
}
