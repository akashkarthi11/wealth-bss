package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthDiscoveryDao;
import com.wealth.bss.common.model.entity.WealthDiscoveryIdeaEntity;
import com.wealth.bss.common.model.entity.WealthDiscoveryProgressEntity;
import com.wealth.bss.common.model.entity.WealthDiscoveryStockEntity;
import com.wealth.bss.config.NseFilingClient;
import com.wealth.bss.serviceimplement.StockDiscoveryServiceImple.Range;
import com.wealth.bss.serviceinterface.IfStockAdvisorService;
import com.wealth.common.model.dto.advisor.DiscoverIdeaDto;
import com.wealth.common.model.dto.advisor.DiscoverListDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class StockDiscoveryServiceImpleTest {

	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
	private static final String ARCHIVE = "https://archive.test";
	private static final String USER = "11111111-1111-1111-1111-111111111111";
	private static final String RUN = "aaaaaaaa-0000-0000-0000-000000000001";
	// Thursday evening, after the day's files are out.
	private static final Instant NOW = ZonedDateTime.parse("2026-12-03T22:00:00+05:30[Asia/Kolkata]").toInstant();

	private IfWealthDiscoveryDao dao;
	private IfStockAdvisorService advisor;
	private NseFilingClient nse;
	private StockDiscoveryServiceImple service;
	private String previousUser;

	@org.junit.jupiter.api.AfterEach
	void clearTheSignedInUser() {
		com.wealth.common.utils.generic.RequestHeaderUtil.clear();
	}

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthDiscoveryDao.class);
		advisor = mock(IfStockAdvisorService.class);
		nse = mock(NseFilingClient.class);
		service = new StockDiscoveryServiceImple(dao, advisor, nse, Clock.fixed(NOW, IST), ARCHIVE);
		previousUser = RequestHeaderUtil.getUserId();
		when(advisor.agentReady()).thenReturn(true);
		when(dao.findInProgress()).thenReturn(List.of());
		when(dao.findLastScreenedAt()).thenReturn(Timestamp.from(NOW.minusSeconds(3600)));
		when(dao.findProgress(any())).thenReturn(new WealthDiscoveryProgressEntity());
		when(dao.findPortfolioValue(any())).thenReturn(BigDecimal.ZERO);
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.setUserId(previousUser);
	}

	private static WealthDiscoveryStockEntity stock(String symbol, String status, String runId, Instant changedAt) {
		WealthDiscoveryStockEntity row = new WealthDiscoveryStockEntity();
		row.setSymbol(symbol);
		row.setName(symbol + " Limited");
		row.setIsin("INE000000001");
		row.setStatus(status);
		row.setRunId(runId);
		row.setChangedAt(changedAt == null ? null : Timestamp.from(changedAt));
		return row;
	}

	private static WealthDiscoveryStockEntity result(String status, String decision, String gate, Integer confidence, String buyPrice, String share) {
		WealthDiscoveryStockEntity run = new WealthDiscoveryStockEntity();
		run.setSymbol("ABB");
		run.setName("ABB India Limited");
		run.setRunId(RUN);
		run.setStatus(status);
		run.setChangedAt(Timestamp.from(NOW.minusSeconds(60)));
		run.setDecision(decision);
		run.setEvidenceGate(gate);
		run.setConfidence(confidence == null ? null : BigDecimal.valueOf(confidence));
		run.setBuyPrice(buyPrice == null ? null : new BigDecimal(buyPrice));
		run.setAllocationPct(share == null ? null : new BigDecimal(share));
		run.setReason("Results and trend agree.");
		run.setRisk("Valuation.");
		return run;
	}

	private static String indexList(int shares) {
		StringBuilder csv = new StringBuilder("Company Name,Industry,Symbol,Series,ISIN Code\n");
		for (int i = 1; i <= shares; i++) {
			csv.append("\"Share ").append(i).append(", Ltd.\",Capital Goods,S").append(i).append(",EQ,INE").append(String.format("%09d", i)).append('\n');
		}
		return csv.toString();
	}

	private static final String PRICES = "SYMBOL, SERIES, DATE1, PREV_CLOSE, OPEN_PRICE, HIGH_PRICE, LOW_PRICE, LAST_PRICE, CLOSE_PRICE, AVG_PRICE, TTL_TRD_QNTY, TURNOVER_LACS, NO_OF_TRADES, DELIV_QTY, DELIV_PER\n"
			+ "S1, EQ, 03-Dec-2026, 180.11, 180.11, 180.88, 178.00, 178.00, 180.00, 179.31, 24590, 44.09, 952, 13932, 56.66\n"
			+ "S2, BE, 03-Dec-2026, 48.00, 48.00, 49.40, 45.62, 48.99, 48.99, 48.02, 3506, 1.68, 43, -, -\n"
			+ "S3, EQ, 03-Dec-2026, 99.00, 99.00, 99.00, 99.00, 99.00, 99.50, 99.00, 10, 1.00, 1, 1, 10.00\n";
	private static final String HIGH_LOW = "\"Disclaimer - adjusted for corporate actions (bonus, splits & rights).\"\n\"Effective for 03-Dec-2026\"\n"
			+ "\"SYMBOL\",\"SERIES\",\"Adjusted_52_Week_High\",\"52_Week_High_Date\",\"Adjusted_52_Week_Low\",\"52_Week_Low_DT\"\n"
			+ "\"S1\",\"EQ\",\"   200.00\",\"05-NOV-2026\",\"   100.00\",\"13-JAN-2026\"\n\"S2\",\"EQ\",\"-\",\"-\",\"-\",\"-\"\n\"S3\",\"EQ\",\"   100.00\",\"02-DEC-2026\",\"    50.00\",\"10-FEB-2026\"\n";

	@Test
	void theRankIsThePlaceInTheYearsRangePlusARisingYearMinusBeingAtThePeak() {
		Range rising = new Range(new BigDecimal("200"), LocalDate.of(2026, 11, 5), new BigDecimal("100"), LocalDate.of(2026, 1, 13));
		Range falling = new Range(new BigDecimal("200"), LocalDate.of(2026, 1, 13), new BigDecimal("100"), LocalDate.of(2026, 11, 5));
		assertEquals(new BigDecimal("100.00"), StockDiscoveryServiceImple.score(new BigDecimal("180"), rising), "80 for the place, 20 for the rising year");
		assertEquals(new BigDecimal("80.00"), StockDiscoveryServiceImple.score(new BigDecimal("180"), falling));
		assertEquals(new BigDecimal("89.00"), StockDiscoveryServiceImple.score(new BigDecimal("199"), rising), "99 + 20 - 30: within 3% of the high");
		assertEquals(new BigDecimal("20.00"), StockDiscoveryServiceImple.score(new BigDecimal("90"), rising), "a close below the low counts as the low");
		assertNull(StockDiscoveryServiceImple.score(null, rising));
		assertNull(StockDiscoveryServiceImple.score(new BigDecimal("180"), new Range(new BigDecimal("100"), null, new BigDecimal("100"), null)), "no range");
	}

	@Test
	void theNseFilesAreReadAsTheyAreFiledAndOnlyOrdinarySharesAreKept() {
		List<WealthDiscoveryStockEntity> listed = StockDiscoveryServiceImple.listed(indexList(2) + "Bad Row,Only,THREE\nFund Ltd.,Financial Services,FUND,BE,INE1\n");
		assertEquals(2, listed.size());
		assertEquals("Share 1, Ltd.", listed.get(0).getName(), "a comma inside quotes stays in the name");
		assertEquals("S1", listed.get(0).getSymbol());
		assertEquals("Capital Goods", listed.get(0).getIndustry());
		assertEquals("INE000000001", listed.get(0).getIsin());

		Map<String, BigDecimal> closes = StockDiscoveryServiceImple.closes(PRICES);
		assertEquals(Map.of("S1", new BigDecimal("180.00"), "S3", new BigDecimal("99.50")), closes, "the heading and the BE series are left out");

		Map<String, Range> ranges = StockDiscoveryServiceImple.ranges(HIGH_LOW);
		assertEquals(2, ranges.size(), "a share with no figures is left out");
		assertEquals(new Range(new BigDecimal("200.00"), LocalDate.of(2026, 11, 5), new BigDecimal("100.00"), LocalDate.of(2026, 1, 13)), ranges.get("S1"));
	}

	@Test
	void theFirstStepReadsAndRanksTheIndexThenTakesTheBestShareAndAddsItToTheInstruments() {
		when(dao.findLastScreenedAt()).thenReturn(null);
		when(nse.csv(ARCHIVE + "/content/indices/ind_niftytotalmarket_list.csv")).thenReturn(indexList(60));
		when(nse.csv(ARCHIVE + "/products/content/sec_bhavdata_full_03122026.csv")).thenReturn(PRICES);
		when(nse.csv(ARCHIVE + "/content/CM_52_wk_High_low_03122026.csv")).thenReturn(HIGH_LOW);
		when(dao.saveUniverse(any())).thenReturn(60);
		when(dao.findNext(10, 20, 7, 1)).thenReturn(stock("S1", "waiting", null, null));
		when(dao.markPreparing("S1")).thenReturn(true);

		assertEquals("S1", service.prepareNext());

		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<WealthDiscoveryStockEntity>> saved = ArgumentCaptor.forClass(List.class);
		verify(dao).saveUniverse(saved.capture());
		assertEquals(60, saved.getValue().size());
		WealthDiscoveryStockEntity first = saved.getValue().get(0);
		assertEquals(new BigDecimal("180.00"), first.getClosePrice());
		assertEquals(new BigDecimal("200.00"), first.getHigh52w());
		assertEquals(new BigDecimal("100.00"), first.getScore());
		assertNull(saved.getValue().get(1).getScore(), "a share without figures has no rank, so it is never picked");
		verify(dao).ensureInstrument("S1", "S1 Limited", "INE000000001");
	}

	@Test
	void aDayWithoutFilesFallsBackToTheTradingDayBeforeAndAWeekendIsNeverAsked() {
		// Monday morning: the files of the day are not out, and Sunday and Saturday have none
		service = new StockDiscoveryServiceImple(dao, advisor, nse, Clock.fixed(ZonedDateTime.parse("2026-12-07T08:00:00+05:30[Asia/Kolkata]").toInstant(), IST), ARCHIVE);
		when(dao.findLastScreenedAt()).thenReturn(null);
		when(nse.csv(ARCHIVE + "/content/indices/ind_niftytotalmarket_list.csv")).thenReturn(indexList(60));
		when(nse.csv(ARCHIVE + "/products/content/sec_bhavdata_full_07122026.csv")).thenThrow(new IllegalStateException("NSE refused the request (HTTP 404)"));
		when(nse.csv(ARCHIVE + "/products/content/sec_bhavdata_full_04122026.csv")).thenReturn(PRICES);
		when(nse.csv(ARCHIVE + "/content/CM_52_wk_High_low_04122026.csv")).thenReturn(HIGH_LOW);

		service.prepareNext();

		verify(dao).saveUniverse(any());
		verify(nse, never()).csv(ARCHIVE + "/products/content/sec_bhavdata_full_06122026.csv");
		verify(nse, never()).csv(ARCHIVE + "/products/content/sec_bhavdata_full_05122026.csv");
	}

	@Test
	void whenTheFilesCannotBeReadAndNothingWasEverRankedNothingIsPickedAndAnOlderRankIsStillUsed() {
		when(dao.findLastScreenedAt()).thenReturn(null);
		when(nse.csv(any())).thenThrow(new IllegalStateException("NSE could not be reached"));
		assertNull(service.prepareNext());
		verify(dao, never()).findNext(anyInt(), anyInt(), anyInt(), anyInt());

		when(dao.findLastScreenedAt()).thenReturn(Timestamp.from(NOW.minusSeconds(3 * 86400)));
		when(dao.findNext(10, 20, 7, 1)).thenReturn(stock("S1", "waiting", null, null));
		when(dao.markPreparing("S1")).thenReturn(true);
		assertEquals("S1", service.prepareNext());
	}

	@Test
	void nothingIsPickedWithoutTheAgentWithThreeListedWhileOneIsLookedAtAfterTheDaysDebatesOrWhileAHeldSharesDebateRuns() {
		when(advisor.agentReady()).thenReturn(false);
		assertNull(service.prepareNext());
		when(advisor.agentReady()).thenReturn(true);

		when(dao.countOpenIdeas()).thenReturn(3);
		assertNull(service.prepareNext());
		when(dao.countOpenIdeas()).thenReturn(0);

		when(dao.findInProgress()).thenReturn(List.of(stock("ABB", "preparing", null, NOW.minusSeconds(60)), stock("TRENT", "debating", RUN, NOW.minusSeconds(60))));
		assertNull(service.prepareNext());
		when(dao.findInProgress()).thenReturn(List.of());

		when(dao.countDebatedSince(any())).thenReturn(8);
		assertNull(service.prepareNext());
		when(dao.countDebatedSince(any())).thenReturn(0);

		when(dao.countOtherActiveRuns(10)).thenReturn(1);
		assertNull(service.prepareNext());

		verify(dao, never()).findNext(anyInt(), anyInt(), anyInt(), anyInt());
		verify(nse, never()).csv(any());
	}

	@Test
	void aDebateThatEndsInBuyWithCompleteEvidenceAndEnoughConfidenceIsListedWithItsPriceAndACappedShare() {
		when(dao.findInProgress()).thenReturn(List.of(stock("ABB", "debating", RUN, NOW.minusSeconds(900))));
		when(dao.findRunResult(RUN)).thenReturn(result("completed", "BUY", "EVIDENCE_READY", 82, "450.126", "12"));
		when(dao.saveIdea(any(), eq(14))).thenReturn(true);

		service.prepareNext();

		ArgumentCaptor<WealthDiscoveryIdeaEntity> idea = ArgumentCaptor.forClass(WealthDiscoveryIdeaEntity.class);
		verify(dao).saveIdea(idea.capture(), eq(14));
		assertEquals("ABB", idea.getValue().getSymbol());
		assertEquals("ABB India Limited", idea.getValue().getName());
		assertEquals(RUN, idea.getValue().getRunId());
		assertEquals(82, idea.getValue().getConfidence());
		assertEquals(new BigDecimal("450.13"), idea.getValue().getBuyPrice());
		assertEquals(new BigDecimal("5.00"), idea.getValue().getAllocationPct(), "never more than 5% of a portfolio");
		assertEquals("Results and trend agree.", idea.getValue().getReason());
		verify(dao).markExamined("ABB", "BUY: listed");
	}

	@Test
	void aBuyThatNamesNoPriceTakesTheNewestStoredPriceAndTheSmallestShare() {
		when(dao.findInProgress()).thenReturn(List.of(stock("ABB", "debating", RUN, NOW.minusSeconds(900))));
		when(dao.findRunResult(RUN)).thenReturn(result("completed", "BUY", "EVIDENCE_READY", 70, null, null));
		when(dao.findLatestPrice("ABB")).thenReturn(new BigDecimal("612.4"));
		when(dao.saveIdea(any(), eq(14))).thenReturn(true);

		service.prepareNext();

		ArgumentCaptor<WealthDiscoveryIdeaEntity> idea = ArgumentCaptor.forClass(WealthDiscoveryIdeaEntity.class);
		verify(dao).saveIdea(idea.capture(), eq(14));
		assertEquals(new BigDecimal("612.40"), idea.getValue().getBuyPrice());
		assertEquals(new BigDecimal("1.00"), idea.getValue().getAllocationPct());
	}

	@Test
	void anyOtherEndingIsKeptWithTheShareAndNothingIsListed() {
		when(dao.findInProgress()).thenReturn(List.of(stock("ABB", "debating", RUN, NOW.minusSeconds(900))));

		when(dao.findRunResult(RUN)).thenReturn(result("completed", "HOLD", "EVIDENCE_READY", 80, null, null));
		service.prepareNext();
		verify(dao).markExamined("ABB", "HOLD");

		when(dao.findRunResult(RUN)).thenReturn(result("completed", "DATA REQUIRED", "EVIDENCE_READY", 30, null, null));
		service.prepareNext();
		verify(dao).markExamined("ABB", "DATA REQUIRED after the debate and a further search");

		when(dao.findRunResult(RUN)).thenReturn(result("completed", "BUY", "EVIDENCE_READY", 60, "450", "2"));
		service.prepareNext();
		verify(dao).markExamined("ABB", "BUY, confidence 60 is below 70");

		when(dao.findRunResult(RUN)).thenReturn(result("completed", "DATA REQUIRED", "DATA_REQUIRED", null, null, null));
		service.prepareNext();
		verify(dao).markExamined("ABB", "Evidence not complete");

		when(dao.findRunResult(RUN)).thenReturn(result("completed", "BUY", "EVIDENCE_READY", 90, null, null));
		service.prepareNext();
		verify(dao).markExamined("ABB", "BUY, but no price is stored");

		when(dao.findRunResult(RUN)).thenReturn(result("failed", null, null, null, null, null));
		service.prepareNext();
		verify(dao).markExamined("ABB", "The debate stopped before it finished");

		when(dao.findRunResult(RUN)).thenReturn(null);
		service.prepareNext();
		verify(dao).markExamined("ABB", "The debate was not found");

		verify(dao, never()).saveIdea(any(), anyInt());
	}

	@Test
	void aRunningDebateIsLeftAloneUnlessItStoppedMovingAndAPreparationThatNeverReachedADebateGoesBackInTheQueue() {
		when(dao.findInProgress()).thenReturn(List.of(stock("ABB", "debating", RUN, NOW.minusSeconds(900))));
		when(dao.findRunResult(RUN)).thenReturn(result("running", null, null, null, null, null));
		service.prepareNext();
		verify(dao, never()).markExamined(any(), any());

		WealthDiscoveryStockEntity stuck = result("running", null, null, null, null, null);
		stuck.setChangedAt(Timestamp.from(NOW.minusSeconds(7 * 3600)));
		when(dao.findRunResult(RUN)).thenReturn(stuck);
		service.prepareNext();
		verify(dao).markExamined("ABB", "The debate stopped moving");

		when(dao.findInProgress()).thenReturn(List.of(stock("TRENT", "preparing", null, NOW.minusSeconds(10 * 60))));
		service.prepareNext();
		verify(dao, never()).release(any());
		when(dao.findInProgress()).thenReturn(List.of(stock("TRENT", "preparing", null, NOW.minusSeconds(31 * 60))));
		service.prepareNext();
		verify(dao).release("TRENT");
	}

	@Test
	void theDebateIsStartedForTheOwnerAndAShareWhoseDebateDidNotStartStaysForALaterTry() {
		when(advisor.startDiscovery(USER, "ABB")).thenReturn(RUN);
		assertEquals(RUN, service.startDebate("ABB", USER));
		verify(dao).markDebating("ABB", RUN);

		when(advisor.startDiscovery(USER, "TRENT")).thenReturn(null);
		assertNull(service.startDebate("TRENT", USER));
		verify(dao, never()).markDebating(eq("TRENT"), any());
		verify(dao, never()).release(any());
	}

	@Test
	void theScreenListsOnlyThePassedSharesWithTheCallersOwnQuantity() {
		WealthDiscoveryIdeaEntity idea = new WealthDiscoveryIdeaEntity();
		idea.setSymbol("ABB");
		idea.setName("ABB India Limited");
		idea.setRunId(RUN);
		idea.setFoundAt(Timestamp.from(NOW.minusSeconds(3600)));
		idea.setExpiresAt(Timestamp.from(NOW.plusSeconds(13 * 86400)));
		idea.setConfidence(82);
		idea.setBuyPrice(new BigDecimal("450.00"));
		idea.setAllocationPct(new BigDecimal("2.00"));
		idea.setReason("Results and trend agree.");
		idea.setRisk("Valuation.");
		when(dao.findOpenIdeas()).thenReturn(List.of(idea));
		WealthDiscoveryProgressEntity progress = new WealthDiscoveryProgressEntity();
		progress.setUniverse(200);
		progress.setExaminedTotal(12);
		progress.setExaminedToday(3);
		when(dao.findProgress(any())).thenReturn(progress);
		when(dao.findPortfolioValue(USER)).thenReturn(new BigDecimal("500000"));
		RequestHeaderUtil.setUserId(USER);

		DiscoverListDto list = service.list();

		assertEquals(1, list.getIdeas().size());
		DiscoverIdeaDto shown = list.getIdeas().get(0);
		assertEquals("ABB", shown.getSymbol());
		assertEquals("ABB India Limited", shown.getCompany());
		assertEquals(22L, shown.getQuantity(), "2% of 5,00,000 is 10,000, which buys 22 whole shares at 450");
		assertEquals(new BigDecimal("9900.00"), shown.getAmount());
		assertEquals(3, list.getWanted());
		assertEquals(200, list.getUniverse());
		assertEquals(12, list.getExaminedTotal());
		assertEquals(3, list.getExaminedToday());
		assertFalse(list.isSearching());
		assertEquals("Waiting for a free moment to look at the next share.", list.getStatus());

		when(dao.findPortfolioValue(USER)).thenReturn(BigDecimal.ZERO);
		assertNull(service.list().getIdeas().get(0).getQuantity(), "a caller who holds nothing priced gets no quantity");
	}

	@Test
	void theScreenSaysWhereTheSearchStands() {
		RequestHeaderUtil.setUserId(USER);
		WealthDiscoveryProgressEntity progress = new WealthDiscoveryProgressEntity();
		progress.setUniverse(200);
		when(dao.findProgress(any())).thenReturn(progress);

		when(dao.findInProgress()).thenReturn(List.of(stock("ABB", "debating", RUN, NOW)));
		DiscoverListDto debating = service.list();
		assertTrue(debating.isSearching());
		assertEquals("ABB", debating.getExamining());
		assertEquals(RUN, debating.getExaminingRunId());
		assertEquals("The debate on ABB is running.", debating.getStatus());

		when(dao.findInProgress()).thenReturn(List.of(stock("ABB", "preparing", null, NOW)));
		assertEquals("Collecting the prices and the evidence of ABB.", service.list().getStatus());

		when(dao.findInProgress()).thenReturn(List.of());
		when(dao.countDebatedSince(any())).thenReturn(8);
		assertEquals("Today's 8 debates are done. The search goes on tomorrow.", service.list().getStatus());

		when(advisor.agentReady()).thenReturn(false);
		assertEquals("The AI agent is not set up, so the search cannot run.", service.list().getStatus());
	}

	@Test
	void afterARefusedFetchTheShareGoesBackTheSearchWaitsAndTheScreenSaysSo() {
		when(dao.findNext(10, 20, 7, 1)).thenReturn(stock("S1", "waiting", null, null));
		when(dao.markPreparing("S1")).thenReturn(true);
		WealthDiscoveryProgressEntity progress = new WealthDiscoveryProgressEntity();
		progress.setUniverse(200);
		when(dao.findProgress(any())).thenReturn(progress);

		service.waitAfterRefusedFetch("S1", "NSE refused to give the filings");

		verify(dao).release("S1");
		verify(dao, never()).markExamined(any(), any());
		assertNull(service.prepareNext(), "nothing is picked while the search waits");
		verify(dao, never()).findNext(anyInt(), anyInt(), anyInt(), anyInt());
		assertEquals("The search is waiting because NSE refused to give the filings. It tries again after 23:00.", service.list().getStatus());
	}

	@Test
	void theWaitDoublesWithEachRefusalInARowUpToTwelveHoursAndTheShareIsNeverGivenUp() {
		WealthDiscoveryProgressEntity progress = new WealthDiscoveryProgressEntity();
		progress.setUniverse(200);
		when(dao.findProgress(any())).thenReturn(progress);
		// the clock stands at 22:00: 60 minutes, then 120, 240, 480, then 720 for every refusal after that
		String[] until = { "23:00", "00:00", "02:00", "06:00", "10:00", "10:00", "10:00" };
		for (String time : until) {
			service.waitAfterRefusedFetch("S1", "NSE refused to give the filings");
			assertEquals("The search is waiting because NSE refused to give the filings. It tries again after " + time + ".", service.list().getStatus());
		}
		verify(dao, org.mockito.Mockito.times(until.length)).release("S1");
		verify(dao, never()).markExamined(any(), any());

		when(advisor.startDiscovery(USER, "S1")).thenReturn(RUN);
		service.startDebate("S1", USER);
		service.waitAfterRefusedFetch("S2", "the broker sign-in did not work");
		assertEquals("The search is waiting because the broker sign-in did not work. It tries again after 23:00.", service.list().getStatus(), "a debate that started ends the row of refusals");
	}

	@Test
	void aDebateThatClosedOnMissingEvidenceIsNotAResultTheShareWaitsForDataAndIsTriedAgain() {
		when(dao.findInProgress()).thenReturn(List.of(stock("ABB", "debating", RUN, NOW.minusSeconds(900))));
		WealthDiscoveryStockEntity closed = result("completed", "DATA REQUIRED", "DATA_REQUIRED", null, null, null);
		closed.setMissing("financial_statement, market_price");
		when(dao.findRunResult(RUN)).thenReturn(closed);

		service.prepareNext();

		verify(dao).markExamined("ABB", "Evidence not complete: financial statement, market price");
		verify(dao, never()).saveIdea(any(), anyInt());

		// the queue takes such a share again after 20 hours, and the screen counts it as waiting, not as looked at
		when(dao.findInProgress()).thenReturn(List.of());
		when(dao.findNext(10, 20, 7, 1)).thenReturn(stock("ABB", "waiting", null, null));
		when(dao.markPreparing("ABB")).thenReturn(true);
		assertEquals("ABB", service.prepareNext());
		WealthDiscoveryProgressEntity progress = new WealthDiscoveryProgressEntity();
		progress.setUniverse(200);
		progress.setWaitingForData(2);
		when(dao.findProgress(any())).thenReturn(progress);
		assertEquals("Waiting for a free moment to look at the next share. 2 shares are waiting for data and will be tried again.", service.list().getStatus());
		progress.setWaitingForData(1);
		assertTrue(service.list().getStatus().endsWith(" 1 share is waiting for data and will be tried again."));
	}

	@Test
	void aSecondDebateStartsWhileOneIsRunningButNotAThird() {
		when(dao.findInProgress()).thenReturn(List.of(stock("ABB", "debating", RUN, NOW.minusSeconds(60))));
		when(dao.findNext(10, 20, 7, 1)).thenReturn(stock("S2", "waiting", null, null));
		when(dao.markPreparing("S2")).thenReturn(true);
		assertEquals("S2", service.prepareNext());
		when(dao.findInProgress()).thenReturn(List.of(stock("ABB", "debating", RUN, NOW.minusSeconds(60)), stock("TRENT", "debating", RUN, NOW.minusSeconds(60))));
		assertNull(service.prepareNext());
	}

	@Test
	void whenEveryShareWasLookedAtTheStatusSaysWhenTheNextIsDue() {
		WealthDiscoveryProgressEntity progress = new WealthDiscoveryProgressEntity();
		progress.setUniverse(745);
		when(dao.findProgress(any())).thenReturn(progress);
		when(dao.findNextDueAt(10, 20, 7, 1)).thenReturn(Timestamp.from(ZonedDateTime.parse("2026-12-05T08:30:00+05:30[Asia/Kolkata]").toInstant()));
		assertEquals("All shares have been looked at. The next one is due again on 5 Dec, 08:30.", service.list().getStatus());
		when(dao.findNextDueAt(10, 20, 7, 1)).thenReturn(Timestamp.from(NOW.minusSeconds(60)));
		assertEquals("Waiting for a free moment to look at the next share.", service.list().getStatus());
	}
}
