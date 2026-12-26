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
import com.wealth.bss.common.model.entity.WealthDailyCloseEntity;
import com.wealth.bss.common.model.entity.WealthInstrumentEntity;
import com.wealth.bss.common.model.entity.WealthResearchSourceEntity;
import com.wealth.bss.config.NseFilingClient;
import com.wealth.bss.config.NseFilingClient.Announcement;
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
	private com.wealth.bss.serviceinterface.IfStockAdvisorPackService packs;
	private StockEvidenceServiceImple service;

	@BeforeEach
	void setUp() {
		context = mock(IfRequestContextService.class);
		investments = mock(IfWealthInvestmentDao.class);
		sources = mock(IfWealthResearchSourceDao.class);
		nse = mock(NseFilingClient.class);
		packs = mock(com.wealth.bss.serviceinterface.IfStockAdvisorPackService.class);
		service = new StockEvidenceServiceImple(context, investments, sources, nse, packs, 0L, Runnable::run);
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
		assertEquals("1 stock: 1 statements stored; no technical figures for HAL (needs fresh price history)", run.getNote());
		ArgumentCaptor<WealthResearchSourceEntity> saved = ArgumentCaptor.forClass(WealthResearchSourceEntity.class);
		verify(sources, org.mockito.Mockito.times(2)).saveShared(eq("owner"), saved.capture());
		WealthResearchSourceEntity row = saved.getAllValues().get(0);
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
		when(sources.existsShared("HAL", "https://nsearchives.nseindia.in/x.xml#segments")).thenReturn(true);

		var run = service.collect();

		assertEquals(1, run.getSkipped());
		assertEquals(0, run.getStored());
		assertEquals("1 stock: 0 statements stored, 1 already up to date; no technical figures for HAL (needs fresh price history)", run.getNote());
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
		assertEquals("5 stocks: 1 statements stored; NSE lists no statement for TATAGOLD; failed: BAD, OTHER, LATE. Collect again to try them again; no technical figures for TATAGOLD, BAD, OTHER, LATE, HAL (needs fresh price history)", run.getNote());
		verify(sources, org.mockito.Mockito.times(2)).saveShared(any(), any());
	}

	private static Announcement announcement(String category, String text, String url, String filedAt) {
		return new Announcement("HAL", "Hindustan Aeronautics Limited", category, text, url, filedAt, "106855146", "220.40 KB");
	}

	@Test
	void announcementsAreStoredOnceEachAsUnverifiedSharedEvidenceAndRoutineOnesAreLeftOut() throws Exception {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("HAL")));
		when(nse.latestFiling("HAL")).thenReturn(Optional.empty());
		when(nse.announcements(eq("HAL"), any(), any())).thenReturn(List.of(
				announcement("Dividend", "HAL has informed the Exchange about a dividend", "https://nsearchives.nseindia.in/a.pdf", "2026-11-30T10:08:00Z"),
				announcement("Press Release", "HAL press release", "https://nsearchives.nseindia.in/b.pdf", "2026-11-29T10:08:00Z"),
				announcement("Trading Window", "closure", "https://nsearchives.nseindia.in/c.pdf", "2026-11-28T10:08:00Z"),
				announcement("Updates", "intimation of something routine", "https://nsearchives.nseindia.in/d.pdf", "2026-11-27T10:08:00Z"),
				announcement("Updates", "Receipt of an order worth 500 crore", "https://nsearchives.nseindia.in/e.pdf", "2026-11-26T10:08:00Z"),
				announcement("Dividend", "already stored", "https://nsearchives.nseindia.in/f.pdf", "2026-11-25T10:08:00Z")));
		when(sources.existsShared("HAL", "https://nsearchives.nseindia.in/f.pdf")).thenReturn(true);

		var run = service.collect();

		assertEquals(3, run.getAnnouncements());
		assertEquals(0, run.getAnnouncementsFailed());
		assertEquals("1 stock: 0 statements stored; NSE lists no statement for HAL; 3 new announcements; no technical figures for HAL (needs fresh price history)", run.getNote());
		ArgumentCaptor<WealthResearchSourceEntity> saved = ArgumentCaptor.forClass(WealthResearchSourceEntity.class);
		verify(sources, org.mockito.Mockito.times(3)).saveShared(eq("owner"), saved.capture());
		WealthResearchSourceEntity first = saved.getAllValues().get(0);
		assertEquals("corporate_announcement", first.getSourceType());
		assertEquals("unverified", first.getVerificationStatus());
		assertEquals("NSE", first.getPublisher());
		assertEquals("https://nsearchives.nseindia.in/a.pdf", first.getUrl());
		assertEquals("Hindustan Aeronautics Limited: Dividend", first.getTitle());
		assertEquals("HAL has informed the Exchange about a dividend", first.getExcerpt());
		assertEquals(Timestamp.from(Instant.parse("2026-11-30T10:08:00Z")), first.getPublishedAt());
		JsonNode evidence = new ObjectMapper().readTree(first.getEvidence());
		assertEquals("Dividend", evidence.path("category").asText());
		assertEquals("nse-corporate-announcements", evidence.path("source").asText());
		assertEquals("exchange_listing_text", evidence.path("content_kind").asText());
		assertEquals("news", saved.getAllValues().get(1).getSourceType());
		assertEquals("https://nsearchives.nseindia.in/e.pdf", saved.getAllValues().get(2).getUrl());
	}

	@Test
	void announcementsAreAskedFromTheNewestStoredDayOrTheLastOneHundredTwentyDaysTheFirstTime() {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("HAL"), stock("BEL")));
		when(nse.latestFiling(any())).thenReturn(Optional.empty());
		when(sources.findLatestAnnouncementAt("HAL")).thenReturn(Timestamp.from(Instant.parse("2026-11-20T10:00:00Z")));

		service.collect();

		verify(nse).announcements("HAL", LocalDate.of(2026, 11, 19), LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")));
		verify(nse).announcements("BEL", LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")).minusDays(120), LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")));
	}

	@Test
	void anAnnouncementFailureIsReportedAndDoesNotStopTheStatementsOrTheOtherStocks() {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("BAD"), stock("HAL")));
		when(nse.latestFiling("BAD")).thenReturn(Optional.empty());
		when(nse.latestFiling("HAL")).thenReturn(Optional.of(filing("HAL", "2026-09", "https://nsearchives.nseindia.in/x.xml")));
		when(nse.xbrl("https://nsearchives.nseindia.in/x.xml")).thenReturn(XBRL);
		when(nse.announcements(eq("BAD"), any(), any())).thenThrow(new IllegalStateException("NSE refused the request (HTTP 403)"));
		when(nse.announcements(eq("HAL"), any(), any())).thenReturn(List.of(announcement("Dividend", "d", "https://nsearchives.nseindia.in/a.pdf", "2026-11-30T10:08:00Z")));

		var run = service.collect();

		assertEquals(1, run.getStored());
		assertEquals(1, run.getAnnouncements());
		assertEquals(1, run.getAnnouncementsFailed());
		assertTrue(run.getNote().contains("; 1 new announcements; announcements failed for BAD"), run.getNote());
	}

	@Test
	void theListShowsHowManyAnnouncementsAreStoredAndTheNewestOne() {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("HAL"), stock("BEL")));
		com.wealth.bss.common.model.entity.WealthAnnouncementSummaryEntity summary = new com.wealth.bss.common.model.entity.WealthAnnouncementSummaryEntity();
		summary.setTicker("HAL");
		summary.setTotal(12);
		summary.setNewestAt(Timestamp.from(Instant.parse("2026-11-30T10:08:00Z")));
		summary.setNewestCategory("Change in Director(s)");
		when(sources.findAnnouncementSummaries()).thenReturn(List.of(summary));

		EvidenceDto list = service.list();

		assertEquals(12, list.getStatements().get(0).getAnnouncements());
		assertEquals("Change in Director(s)", list.getStatements().get(0).getNewestAnnouncementCategory());
		assertEquals(Timestamp.from(Instant.parse("2026-11-30T10:08:00Z")), list.getStatements().get(0).getNewestAnnouncementAt());
		assertEquals(0, list.getStatements().get(1).getAnnouncements());
		assertNull(list.getStatements().get(1).getNewestAnnouncementAt());
	}

	@Test
	void theListShowsTheDecisionGateAndWhatIsMissing() {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("HAL"), stock("BEL"), stock("ODD")));
		when(packs.build(any())).thenAnswer(i -> {
			String symbol = ((WealthInstrumentEntity) i.getArgument(0)).getSymbol();
			if ("ODD".equals(symbol)) {
				throw new IllegalStateException("no");
			}
			return "HAL".equals(symbol) ? java.util.Map.of("action_gate", "EVIDENCE_READY", "missing_evidence_types", List.of())
					: java.util.Map.of("action_gate", "DATA_REQUIRED", "missing_evidence_types", List.of("financial_statement", "technical_indicator"));
		});

		EvidenceDto list = service.list();

		assertEquals("EVIDENCE_READY", list.getStatements().get(0).getGate());
		assertEquals("", list.getStatements().get(0).getMissing());
		assertEquals("DATA_REQUIRED", list.getStatements().get(1).getGate());
		assertEquals("financial_statement, technical_indicator", list.getStatements().get(1).getMissing());
		assertNull(list.getStatements().get(2).getGate(), "a stock whose pack cannot be built shows no gate");
	}

	@Test
	void theRoutineFilterKeepsMaterialCategoriesAndDropsRoutineOnes() {
		for (String routine : List.of("Trading Window", "Newspaper Publication", "Copy of Newspaper Publication", "Loss of Share Certificates", "Certificate under SEBI (Depositories and Participants) Regulations, 2018",
				"Disclosure under SEBI Takeover Regulations")) {
			assertFalse(StockEvidenceServiceImple.keep(announcement(routine, "x", "u", "2026-11-30T10:08:00Z")), routine);
		}
		for (String material : List.of("Outcome of Board Meeting", "Dividend", "Credit Rating- Others", "Change in Management", "Record Date", "Press Release")) {
			assertTrue(StockEvidenceServiceImple.keep(announcement(material, "x", "u", "2026-11-30T10:08:00Z")), material);
		}
		assertFalse(StockEvidenceServiceImple.keep(announcement("General Updates", "a routine note", "u", "2026-11-30T10:08:00Z")));
		assertTrue(StockEvidenceServiceImple.keep(announcement("General Updates", "Acquisition of a subsidiary", "u", "2026-11-30T10:08:00Z")));
		assertEquals("news", StockEvidenceServiceImple.announcementType(announcement("Analysts/Institutional Investor Meet/Con. Call Updates", "x", "u", "2026-11-30T10:08:00Z")));
		assertEquals("corporate_announcement", StockEvidenceServiceImple.announcementType(announcement("Dividend", "x", "u", "2026-11-30T10:08:00Z")));
	}

	private static List<WealthDailyCloseEntity> closes(int days, double first, double step, Instant last) {
		List<WealthDailyCloseEntity> list = new java.util.ArrayList<>();
		for (int i = 0; i < days; i++) {
			WealthDailyCloseEntity close = new WealthDailyCloseEntity();
			close.setAsOf(Timestamp.from(last.minus(days - 1 - i, java.time.temporal.ChronoUnit.DAYS)));
			close.setPrice(BigDecimal.valueOf(first + step * i));
			list.add(close);
		}
		return list;
	}

	@Test
	void technicalFiguresAreCalculatedFromTheStoredClosesAndStoredAsVerifiedSharedEvidence() throws Exception {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("HAL")));
		when(nse.latestFiling("HAL")).thenReturn(Optional.empty());
		Instant last = Instant.now().minus(1, java.time.temporal.ChronoUnit.DAYS);
		when(investments.findDailyCloses("id-HAL", "angel-one-eod")).thenReturn(closes(60, 100, 1, last));

		var run = service.collect();

		assertEquals(1, run.getTechnicals());
		assertEquals(0, run.getTechnicalsSkipped());
		assertTrue(run.getNote().endsWith("; 1 technical figures stored"), run.getNote());
		ArgumentCaptor<WealthResearchSourceEntity> saved = ArgumentCaptor.forClass(WealthResearchSourceEntity.class);
		verify(sources).saveShared(eq("owner"), saved.capture());
		WealthResearchSourceEntity row = saved.getValue();
		assertEquals("technical_indicator", row.getSourceType());
		assertEquals("verified", row.getVerificationStatus());
		assertEquals("Angel One / Wealth", row.getPublisher());
		assertEquals("https://smartapi.angelone.in/getCandleData/NSE/HAL#technical-indicators", row.getUrl());
		assertEquals(Timestamp.from(last), row.getPublishedAt());
		JsonNode figures = new ObjectMapper().readTree(row.getEvidence()).path("indicators");
		assertEquals(60, figures.path("observations").asInt());
		assertEquals(159.0, figures.path("close").asDouble(), 0.001);
		assertEquals(149.5, figures.path("sma20").asDouble(), 0.001, "mean of 140..159");
		assertEquals(134.5, figures.path("sma50").asDouble(), 0.001, "mean of 110..159");
		assertTrue(figures.path("sma200").isNull(), "only 60 closes");
		assertEquals(100.0, figures.path("rsi14").asDouble(), 0.001, "no loss at all");
		assertTrue(figures.path("macd").asDouble() > 0, "a steady rise puts the fast average above the slow one");
		assertTrue(row.getExcerpt().contains("SMA200 not available"), row.getExcerpt());
		assertTrue(new ObjectMapper().readTree(row.getEvidence()).path("no_intraday_data").asBoolean());
	}

	private static final String SEGMENTED = XBRL.replace("</xbrli:xbrl>",
			"<xbrli:context id=\"OneReportable1D\"><xbrli:entity><xbrli:identifier scheme=\"x\">X</xbrli:identifier><xbrli:segment><xbrldi:explicitMember xmlns:xbrldi=\"http://xbrl.org/2006/xbrldi\" dimension=\"d\">m</xbrldi:explicitMember></xbrli:segment></xbrli:entity>"
					+ "<xbrli:period><xbrli:startDate>2026-07-01</xbrli:startDate><xbrli:endDate>2026-09-30</xbrli:endDate></xbrli:period></xbrli:context>"
					+ "<xbrli:context id=\"OneReportableFinance1D\"><xbrli:entity><xbrli:identifier scheme=\"x\">X</xbrli:identifier><xbrli:segment><xbrldi:explicitMember xmlns:xbrldi=\"http://xbrl.org/2006/xbrldi\" dimension=\"d\">m</xbrldi:explicitMember></xbrli:segment></xbrli:entity>"
					+ "<xbrli:period><xbrli:startDate>2026-07-01</xbrli:startDate><xbrli:endDate>2026-09-30</xbrli:endDate></xbrli:period></xbrli:context>"
					+ "<in-capmkt:DescriptionOfReportableSegment contextRef=\"FourReportable1D\">Retail</in-capmkt:DescriptionOfReportableSegment>"
					+ "<in-capmkt:SegmentRevenue contextRef=\"OneReportable1D\" unitRef=\"INR\">917170000000</in-capmkt:SegmentRevenue>"
					+ "<in-capmkt:SegmentProfitLossBeforeTaxAndFinanceCosts contextRef=\"OneReportableFinance1D\" unitRef=\"INR\">43000000000</in-capmkt:SegmentProfitLossBeforeTaxAndFinanceCosts></xbrli:xbrl>");

	@Test
	void aStatementIsAlsoStoredWithItsSegmentTableAsVerifiedEvidenceWithTheMarginPerSegment() throws Exception {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("HAL")));
		when(nse.latestFiling("HAL")).thenReturn(Optional.of(filing("HAL", "2026-09", "https://nsearchives.nseindia.in/x.xml")));
		when(nse.xbrl("https://nsearchives.nseindia.in/x.xml")).thenReturn(SEGMENTED);

		service.collect();

		ArgumentCaptor<WealthResearchSourceEntity> saved = ArgumentCaptor.forClass(WealthResearchSourceEntity.class);
		verify(sources, org.mockito.Mockito.times(2)).saveShared(eq("owner"), saved.capture());
		WealthResearchSourceEntity row = saved.getAllValues().get(1);
		assertEquals("segment_results", row.getSourceType());
		assertEquals("verified", row.getVerificationStatus());
		assertEquals("https://nsearchives.nseindia.in/x.xml#segments", row.getUrl());
		assertEquals("Quarter 2026-09: Retail revenue 91717.0 cr, result 4300.0 cr (4.7%).", row.getExcerpt());
		JsonNode segment = new ObjectMapper().readTree(row.getEvidence()).path("segments").get(0);
		assertEquals("Retail", segment.path("segment").asText());
		assertEquals("4.7", segment.path("result_margin_percent").asText());
	}

	@Test
	void aSingleSegmentCompanyStillGetsAMarkerRowSoItsFilingIsNotDownloadedAgain() {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("HAL")));
		when(nse.latestFiling("HAL")).thenReturn(Optional.of(filing("HAL", "2026-09", "https://nsearchives.nseindia.in/x.xml")));
		when(nse.xbrl("https://nsearchives.nseindia.in/x.xml")).thenReturn(XBRL);

		service.collect();

		ArgumentCaptor<WealthResearchSourceEntity> saved = ArgumentCaptor.forClass(WealthResearchSourceEntity.class);
		verify(sources, org.mockito.Mockito.times(2)).saveShared(eq("owner"), saved.capture());
		assertEquals("No segment table: the company reports one segment.", saved.getAllValues().get(1).getExcerpt());
	}

	@Test
	void aStatementStoredBeforeTheSegmentTableExistedIsDownloadedOnceMoreForItsSegmentsOnly() {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("HAL")));
		when(nse.latestFiling("HAL")).thenReturn(Optional.of(filing("HAL", "2026-09", "https://nsearchives.nseindia.in/x.xml")));
		when(sources.existsShared("HAL", "https://nsearchives.nseindia.in/x.xml")).thenReturn(true);
		when(nse.xbrl("https://nsearchives.nseindia.in/x.xml")).thenReturn(SEGMENTED);

		var run = service.collect();

		assertEquals(1, run.getSkipped());
		ArgumentCaptor<WealthResearchSourceEntity> saved = ArgumentCaptor.forClass(WealthResearchSourceEntity.class);
		verify(sources).saveShared(eq("owner"), saved.capture());
		assertEquals("segment_results", saved.getValue().getSourceType());
	}

	@Test
	void theShareholdingRowCarriesThePledgeDeclarationReadFromTheFiledXbrl() throws Exception {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("HAL")));
		when(nse.latestFiling("HAL")).thenReturn(Optional.empty());
		when(nse.shareholdings("HAL")).thenReturn(List.of(holding("2026-09-30", "71.60", "https://nsearchives.nseindia.in/s2.xml")));
		when(nse.xbrl("https://nsearchives.nseindia.in/s2.xml")).thenReturn("<?xml version=\"1.0\"?><xbrli:xbrl xmlns:xbrli=\"http://www.xbrl.org/2003/instance\" xmlns:s=\"http://x/shp\">"
				+ "<s:WhetherAnySharesHeldByPromotersAreEncumberedUnderPledged contextRef=\"MainI\">false</s:WhetherAnySharesHeldByPromotersAreEncumberedUnderPledged></xbrli:xbrl>");

		service.collect();

		ArgumentCaptor<WealthResearchSourceEntity> saved = ArgumentCaptor.forClass(WealthResearchSourceEntity.class);
		verify(sources, org.mockito.Mockito.atLeastOnce()).saveShared(eq("owner"), saved.capture());
		WealthResearchSourceEntity row = saved.getAllValues().stream().filter(r -> "shareholding_pattern".equals(r.getSourceType())).findFirst().orElseThrow();
		assertTrue(row.getExcerpt().endsWith("The filing declares no promoter shares pledged."), row.getExcerpt());
		assertFalse(new ObjectMapper().readTree(row.getEvidence()).path("promoter_shares_pledged").asBoolean(true));
	}

	@Test
	void rupeeAmountsTheListingNamesAreKeptAsWrittenOnTheAnnouncement() {
		assertEquals(List.of("Rs. 2,210 crore", "INR 500 million"), StockEvidenceServiceImple.amounts("Received orders worth Rs. 2,210 crore and a contract of INR 500 million from a customer; fares 20 apply"));
		assertEquals(List.of("₹1,200 Cr"), StockEvidenceServiceImple.amounts("order of ₹1,200 Cr"));
		assertTrue(StockEvidenceServiceImple.amounts("dividend of 5 per share, no amount in rupees named").isEmpty());
		assertTrue(StockEvidenceServiceImple.amounts(null).isEmpty());
	}

	@Test
	void theTechnicalFiguresAlsoCarryTheFiftyTwoWeekRangeAndTheBollingerBands() throws Exception {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("HAL")));
		when(nse.latestFiling("HAL")).thenReturn(Optional.empty());
		when(investments.findDailyCloses("id-HAL", "angel-one-eod")).thenReturn(closes(300, 100, 1, Instant.now().minus(1, java.time.temporal.ChronoUnit.DAYS)));

		service.collect();

		ArgumentCaptor<WealthResearchSourceEntity> saved = ArgumentCaptor.forClass(WealthResearchSourceEntity.class);
		verify(sources).saveShared(eq("owner"), saved.capture());
		JsonNode figures = new ObjectMapper().readTree(saved.getValue().getEvidence()).path("indicators");
		assertEquals(399.0, figures.path("high_52w").asDouble(), 0.001);
		assertEquals(148.0, figures.path("low_52w").asDouble(), 0.001, "the 252nd close from the end");
		assertEquals(252, figures.path("range_observations").asInt());
		assertEquals(0.0, figures.path("pct_from_high_52w").asDouble(), 0.001);
		assertEquals(169.59, figures.path("pct_from_low_52w").asDouble(), 0.01);
		assertEquals(389.5 + 2 * Math.sqrt(33.25), figures.path("bollinger_upper").asDouble(), 0.01, "mean of 380..399, population deviation");
		assertEquals(389.5 - 2 * Math.sqrt(33.25), figures.path("bollinger_lower").asDouble(), 0.01);
		assertTrue(saved.getValue().getExcerpt().contains("52-week high 399.00, low 148.00"), saved.getValue().getExcerpt());
	}

	private static NseFilingClient.Holding holding(String period, String promoter, String url) {
		return new NseFilingClient.Holding("HAL", "Hindustan Aeronautics Limited", LocalDate.parse(period), new BigDecimal(promoter), new BigDecimal("100").subtract(new BigDecimal(promoter)), "2026-10-21T10:00:00Z", url);
	}

	@Test
	void theNewestShareholdingPatternIsStoredOnceWithTheLastQuartersAsTheTrend() throws Exception {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("HAL")));
		when(nse.latestFiling("HAL")).thenReturn(Optional.empty());
		when(nse.shareholdings("HAL")).thenReturn(List.of(holding("2026-09-30", "71.60", "https://nsearchives.nseindia.in/s2.xml"), holding("2026-06-30", "71.64", "https://nsearchives.nseindia.in/s1.xml")));

		var run = service.collect();

		assertTrue(run.getNote().contains("; 1 shareholding patterns"), run.getNote());
		ArgumentCaptor<WealthResearchSourceEntity> saved = ArgumentCaptor.forClass(WealthResearchSourceEntity.class);
		verify(sources, org.mockito.Mockito.atLeastOnce()).saveShared(eq("owner"), saved.capture());
		WealthResearchSourceEntity row = saved.getAllValues().stream().filter(r -> "shareholding_pattern".equals(r.getSourceType())).findFirst().orElseThrow();
		assertEquals("https://nsearchives.nseindia.in/s2.xml", row.getUrl());
		assertEquals("unverified", row.getVerificationStatus());
		assertEquals("NSE", row.getPublisher());
		assertEquals(Timestamp.from(Instant.parse("2026-10-21T10:00:00Z")), row.getPublishedAt());
		assertTrue(row.getExcerpt().contains("Promoter 71.60%, public 28.40% at 2026-09-30; promoter -0.04 points against 2026-06-30"), row.getExcerpt());
		JsonNode evidence = new ObjectMapper().readTree(row.getEvidence());
		assertEquals("-0.04", evidence.path("promoter_change_points").asText());
		assertEquals(2, evidence.path("last_quarters").size());
	}

	@Test
	void aShareholdingPatternThatIsAlreadyStoredIsNotStoredAgainAndAFailureIsReportedWithoutStoppingTheOthers() {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("HAL"), stock("BAD")));
		when(nse.latestFiling(any())).thenReturn(Optional.empty());
		when(nse.shareholdings("HAL")).thenReturn(List.of(holding("2026-09-30", "71.60", "https://nsearchives.nseindia.in/s2.xml")));
		when(sources.existsShared("HAL", "https://nsearchives.nseindia.in/s2.xml")).thenReturn(true);
		when(nse.shareholdings("BAD")).thenThrow(new IllegalStateException("NSE refused the request (HTTP 403)"));
		when(nse.boardMeetings(eq("BAD"), any(), any())).thenThrow(new IllegalStateException("NSE refused the request (HTTP 403)"));

		var run = service.collect();

		assertTrue(run.getNote().contains("; shareholding failed for BAD; board meetings failed for BAD"), run.getNote());
		assertFalse(run.getNote().contains("shareholding patterns"), run.getNote());
		verify(sources, never()).saveShared(any(), org.mockito.ArgumentMatchers.argThat(r -> "shareholding_pattern".equals(r.getSourceType())));
	}

	@Test
	void boardMeetingsFromThirtyDaysBackToOneHundredTwentyAheadAreStoredOnceEach() throws Exception {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("HAL")));
		when(nse.latestFiling("HAL")).thenReturn(Optional.empty());
		LocalDate today = LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
		when(nse.boardMeetings("HAL", today.minusDays(30), today.plusDays(120))).thenReturn(List.of(
				new NseFilingClient.BoardMeeting("HAL", "Hindustan Aeronautics Limited", LocalDate.parse("2026-12-15"), "Dividend", "Board to consider an interim dividend", "2026-12-01T10:00:00Z", "https://nsearchives.nseindia.in/m1.xml"),
				new NseFilingClient.BoardMeeting("HAL", "Hindustan Aeronautics Limited", LocalDate.parse("2026-10-30"), "Financial Results", "", "2026-10-27T10:00:00Z", "https://nsearchives.nseindia.in/m2.xml")));
		when(sources.existsShared("HAL", "https://nsearchives.nseindia.in/m2.xml")).thenReturn(true);

		var run = service.collect();

		assertTrue(run.getNote().contains("; 1 board meetings"), run.getNote());
		ArgumentCaptor<WealthResearchSourceEntity> saved = ArgumentCaptor.forClass(WealthResearchSourceEntity.class);
		verify(sources, org.mockito.Mockito.atLeastOnce()).saveShared(eq("owner"), saved.capture());
		WealthResearchSourceEntity row = saved.getAllValues().stream().filter(r -> "board_meeting".equals(r.getSourceType())).findFirst().orElseThrow();
		assertEquals("Hindustan Aeronautics Limited: board meeting on 2026-12-15 - Dividend", row.getTitle());
		assertEquals("Board to consider an interim dividend", row.getExcerpt());
		assertEquals("unverified", row.getVerificationStatus());
		assertEquals("2026-12-15", new ObjectMapper().readTree(row.getEvidence()).path("meeting_date").asText());
	}

	@Test
	void technicalFiguresNeedEnoughClosesAndANewOneAndAreLeftOutOtherwise() {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("FEW"), stock("OLD"), stock("NONE")));
		when(nse.latestFiling(any())).thenReturn(Optional.empty());
		Instant yesterday = Instant.now().minus(1, java.time.temporal.ChronoUnit.DAYS);
		when(investments.findDailyCloses("id-FEW", "angel-one-eod")).thenReturn(closes(49, 100, 1, yesterday));
		when(investments.findDailyCloses("id-OLD", "angel-one-eod")).thenReturn(closes(120, 100, 1, Instant.now().minus(9, java.time.temporal.ChronoUnit.DAYS)));

		var run = service.collect();

		assertEquals(0, run.getTechnicals());
		assertEquals(3, run.getTechnicalsSkipped());
		assertTrue(run.getNote().contains("no technical figures for FEW, OLD, NONE (needs fresh price history)"), run.getNote());
		verify(sources, never()).saveShared(any(), any());
	}

	@Test
	void rsiIsTheSimpleAverageOfTheLastFourteenChanges() {
		double[] values = new double[15];
		values[0] = 100;
		for (int i = 1; i < 15; i++) {
			values[i] = values[i - 1] + (i % 2 == 1 ? 2 : -1);
		}
		assertEquals(66.67, Math.round(StockEvidenceServiceImple.rsi14(values) * 100) / 100.0, 0.001, "gains 14, losses 7");
	}

	@Test
	void theListShowsTheNewestTechnicalFigures() {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("HAL"), stock("BEL")));
		WealthResearchSourceEntity technical = new WealthResearchSourceEntity();
		technical.setTicker("HAL");
		technical.setPublishedAt(Timestamp.from(Instant.parse("2026-11-27T10:00:00Z")));
		technical.setEvidence("{\"indicators\":{\"rsi14\":58.12,\"sma50\":441.2,\"sma200\":null,\"macd\":1.2345}}");
		when(sources.findLatestTechnicals()).thenReturn(List.of(technical));

		EvidenceDto list = service.list();

		assertEquals(new BigDecimal("58.12"), list.getStatements().get(0).getRsi14());
		assertEquals(new BigDecimal("441.2"), list.getStatements().get(0).getSma50());
		assertNull(list.getStatements().get(0).getSma200());
		assertEquals(new BigDecimal("1.2345"), list.getStatements().get(0).getMacd());
		assertEquals(Timestamp.from(Instant.parse("2026-11-27T10:00:00Z")), list.getStatements().get(0).getTechnicalAsOf());
		assertNull(list.getStatements().get(1).getTechnicalAsOf());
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
	void theDailyJobStartsACollectionAsAGivenUserWithoutTheCallerCheckAndReadsItsProgress() {
		org.mockito.Mockito.doThrow(new com.wealth.common.generic.KarthiException(com.wealth.common.generic.BaseError.ADMIN_ONLY_ACTION)).when(context).requireAdmin();
		when(investments.findHeldInstruments()).thenReturn(List.of());

		var run = service.collectAs(USER);

		assertFalse(run.isRunning());
		assertEquals(0, service.progress().getStocks());
		assertEquals(com.wealth.common.generic.BaseError.ADMIN_ONLY_ACTION, assertThrows(com.wealth.common.generic.KarthiException.class, () -> service.collect()).getMessage());
		assertEquals(com.wealth.common.generic.BaseError.ADMIN_ONLY_ACTION, assertThrows(com.wealth.common.generic.KarthiException.class, () -> service.status()).getMessage());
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

	@Test
	void oneShareNobodyHoldsIsCollectedOnItsOwnWithoutTouchingTheHeldStocks() {
		when(investments.findInstrumentId("indian_equity", "HAL")).thenReturn("id-HAL");
		when(nse.latestFiling("HAL")).thenReturn(Optional.of(filing("HAL", "2026-09", "https://nsearchives.nseindia.in/hal.xml")));
		when(nse.xbrl("https://nsearchives.nseindia.in/hal.xml")).thenReturn(XBRL);
		RequestHeaderUtil.clear();

		String note = service.collectOne(USER, "HAL");

		assertEquals("statement stored, 0 announcements, no technical figures", note);
		verify(investments, never()).findHeldInstruments();
		verify(nse).shareholdings("HAL");
		verify(nse).boardMeetings(eq("HAL"), any(), any());
		verify(investments).findDailyCloses("id-HAL", "angel-one-eod");
		ArgumentCaptor<WealthResearchSourceEntity> saved = ArgumentCaptor.forClass(WealthResearchSourceEntity.class);
		verify(sources, org.mockito.Mockito.atLeastOnce()).saveShared(eq("owner"), saved.capture());
		assertEquals("HAL", saved.getAllValues().get(0).getTicker());
		assertEquals("financial_statement", saved.getAllValues().get(0).getSourceType());
		assertEquals(null, RequestHeaderUtil.getUserId(), "the caller's own user is put back");
	}

	@Test
	void aShareThatIsNotStoredIsNotCollected() {
		assertEquals("not a stored share", service.collectOne(USER, "NOPE"));
		verify(nse, never()).latestFiling(any());
	}

	@Test
	void whenNseRefusesTheStatementOfOneShareTheOtherFilingsAreNotAskedFor() {
		when(investments.findInstrumentId("indian_equity", "HAL")).thenReturn("id-HAL");
		when(nse.latestFiling("HAL")).thenThrow(new NseFilingClient.Unavailable("NSE refused the request (HTTP 403)"));

		assertEquals("statement refused", service.collectOne(USER, "HAL"));

		verify(nse, never()).shareholdings(any());
		verify(nse, never()).boardMeetings(any(), any(), any());
		verify(nse, never()).announcements(any(), any(), any());
		verify(sources, never()).saveShared(any(), any());
	}

	@Test
	void aStatementThatCannotBeReadIsAboutTheShareSoItsOtherFilingsAreStillCollected() {
		when(investments.findInstrumentId("indian_equity", "HAL")).thenReturn("id-HAL");
		when(nse.latestFiling("HAL")).thenThrow(new IllegalStateException("NSE's answer has another shape"));

		assertEquals("statement failed, 0 announcements, no technical figures", service.collectOne(USER, "HAL"));

		verify(nse).shareholdings("HAL");
		verify(nse).boardMeetings(eq("HAL"), any(), any());
	}

	@Test
	void aRefusedStatementInAWholeCollectionIsCountedAsFailedAndTheOtherStocksGoOn() {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("BEL"), stock("HAL")));
		when(nse.latestFiling("BEL")).thenThrow(new NseFilingClient.Unavailable("NSE refused the request (HTTP 403)"));
		when(nse.latestFiling("HAL")).thenReturn(Optional.of(filing("HAL", "2026-09", "https://nsearchives.nseindia.in/x.xml")));
		when(nse.xbrl("https://nsearchives.nseindia.in/x.xml")).thenReturn(XBRL);

		var run = service.collect();

		assertEquals(1, run.getFailed());
		assertEquals(1, run.getStored());
		assertTrue(run.getNote().contains("failed: BEL"), run.getNote());
	}

	@Test
	void theNseCallsOfOneShareAreSpacedOut() {
		StockEvidenceServiceImple spaced = new StockEvidenceServiceImple(context, investments, sources, nse, packs, 20L, Runnable::run);
		when(investments.findInstrumentId("indian_equity", "HAL")).thenReturn("id-HAL");
		when(nse.latestFiling("HAL")).thenReturn(Optional.empty());

		long started = System.nanoTime();
		assertEquals("statement none, 0 announcements, no technical figures", spaced.collectOne(USER, "HAL"));

		long waitedMillis = (System.nanoTime() - started) / 1_000_000L;
		assertTrue(waitedMillis >= 200, "three pauses of four times 20 ms lie between the four calls, waited " + waitedMillis + " ms");
	}

	@Test
	void closesOfBeforeAndAfterASplitInOneSeriesGiveNoTechnicalFigures() {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("BOSCHLTD")));
		when(nse.latestFiling("BOSCHLTD")).thenReturn(Optional.empty());
		List<WealthDailyCloseEntity> mixed = new java.util.ArrayList<>(closes(120, 56000, 5, Instant.now().minus(1, java.time.temporal.ChronoUnit.DAYS)));
		for (WealthDailyCloseEntity close : mixed.subList(110, 120)) {
			close.setPrice(close.getPrice().divide(BigDecimal.valueOf(20)));
		}
		when(investments.findDailyCloses("id-BOSCHLTD", "angel-one-eod")).thenReturn(mixed);

		service.collect();

		verify(sources, never()).saveShared(any(), org.mockito.ArgumentMatchers.argThat(row -> row != null && "technical_indicator".equals(row.getSourceType())));
	}

	@Test
	void aRenamedCompanysFilingUnderItsOldSymbolIsItsOwnOnlyWhenTheIsinIsTheSame() {
		when(investments.findInstrumentId("indian_equity", "NEWHAL")).thenReturn("id-NEWHAL");
		when(nse.latestFiling("NEWHAL")).thenReturn(Optional.of(filing("NEWHAL", "2026-09", "https://nsearchives.nseindia.in/renamed.xml")));
		String withIsin = XBRL.replace("</xbrli:xbrl>", "<in-capmkt:ISIN contextRef=\"OneD\">INE066F01020</in-capmkt:ISIN></xbrli:xbrl>");
		when(nse.xbrl("https://nsearchives.nseindia.in/renamed.xml")).thenReturn(withIsin);

		when(investments.findInstrumentIsin("indian_equity", "NEWHAL")).thenReturn("INE000A01010");
		assertTrue(service.collectOne(USER, "NEWHAL").startsWith("statement failed"), "another ISIN is another company");

		when(investments.findInstrumentIsin("indian_equity", "NEWHAL")).thenReturn(null);
		assertTrue(service.collectOne(USER, "NEWHAL").startsWith("statement failed"), "no stored ISIN proves nothing");

		when(investments.findInstrumentIsin("indian_equity", "NEWHAL")).thenReturn("INE066F01020");
		assertTrue(service.collectOne(USER, "NEWHAL").startsWith("statement stored"));

		when(nse.xbrl("https://nsearchives.nseindia.in/renamed.xml")).thenReturn(XBRL);
		assertTrue(service.collectOne(USER, "NEWHAL").startsWith("statement failed"), "a filing without an ISIN proves nothing");
	}

	private static WealthResearchSourceEntity filed(String id, String category, String extra) {
		WealthResearchSourceEntity row = new WealthResearchSourceEntity();
		row.setId(id);
		row.setTitle("Hindustan Aeronautics Limited: " + category);
		row.setExcerpt("HAL has informed the Exchange about " + category);
		row.setUrl("https://nsearchives.nseindia.in/" + id + ".pdf");
		row.setEvidence("{\"category\":\"" + category + "\"" + extra + "}");
		return row;
	}

	@Test
	void theDocumentsOfImportantFilingsAreReadOnceAndTheirTextIsKeptWithTheListing() throws Exception {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("HAL")));
		when(nse.latestFiling("HAL")).thenReturn(Optional.empty());
		when(sources.findRecentAnnouncements("HAL", 120)).thenReturn(List.of(filed("esop", "ESOP/ESOS/ESPS", ""), filed("done", "Credit Rating", ",\"document_read_at\":\"2026-12-01T00:00:00Z\""),
				filed("rating", "Credit Rating", ""), filed("gone", "Acquisition", "")));
		when(nse.document(eq("https://nsearchives.nseindia.in/rating.pdf"), org.mockito.ArgumentMatchers.anyInt())).thenReturn("not a pdf".getBytes());
		when(nse.document(eq("https://nsearchives.nseindia.in/gone.pdf"), org.mockito.ArgumentMatchers.anyInt())).thenThrow(new NseFilingClient.NotFound("NSE does not have that document (HTTP 404)"));

		service.collect();

		verify(nse, never()).document(eq("https://nsearchives.nseindia.in/esop.pdf"), org.mockito.ArgumentMatchers.anyInt());
		verify(nse, never()).document(eq("https://nsearchives.nseindia.in/done.pdf"), org.mockito.ArgumentMatchers.anyInt());
		ArgumentCaptor<String> added = ArgumentCaptor.forClass(String.class);
		verify(sources).addToEvidence(eq("owner"), eq("rating"), added.capture());
		verify(sources).addToEvidence(eq("owner"), eq("gone"), any());
		JsonNode unread = new ObjectMapper().readTree(added.getValue());
		assertTrue(unread.has("document_read_at") && !unread.has("document_text"), "marked, so it is not asked for again");
	}

	@Test
	void whenNseRefusesADocumentTheRestWaitsForTheNextCollectionAndNothingIsMarked() {
		when(investments.findHeldInstruments()).thenReturn(List.of(stock("HAL")));
		when(nse.latestFiling("HAL")).thenReturn(Optional.empty());
		when(sources.findRecentAnnouncements("HAL", 120)).thenReturn(List.of(filed("one", "Credit Rating", ""), filed("two", "Acquisition", "")));
		when(nse.document(any(), org.mockito.ArgumentMatchers.anyInt())).thenThrow(new NseFilingClient.Unavailable("NSE refused the request (HTTP 403)"));

		assertEquals(1, service.collect().getStocks());

		verify(nse, org.mockito.Mockito.times(1)).document(any(), org.mockito.ArgumentMatchers.anyInt());
		verify(sources, never()).addToEvidence(any(), any(), any());
	}
}
