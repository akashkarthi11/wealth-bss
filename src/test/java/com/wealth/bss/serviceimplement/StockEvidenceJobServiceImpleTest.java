package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.config.DatabaseFailover;
import com.wealth.bss.config.EvidenceJobSettings;
import com.wealth.bss.config.ResearchJobSettings;
import com.wealth.bss.nexus.service.IfApiUsageService;
import com.wealth.bss.nexus.service.IfNexusCacheService;
import com.wealth.bss.serviceinterface.IfBrokerSyncService;
import com.wealth.bss.serviceinterface.IfDatabaseCopyService;
import com.wealth.bss.serviceinterface.IfStockAdvisorService;
import com.wealth.bss.serviceinterface.IfStockDiscoveryService;
import com.wealth.bss.serviceinterface.IfStockEvidenceService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.admin.BrokerHistoryResultDto;
import com.wealth.common.model.dto.admin.DatabaseCopyJobSettingsDto;
import com.wealth.common.model.dto.advisor.EvidenceRunDto;

class StockEvidenceJobServiceImpleTest {

	private static final String KEY = "the-service-key";
	private static final String OWNER = "11111111-1111-1111-1111-111111111111";
	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

	private IfWealthConnectionDao connections;
	private IfBrokerSyncService broker;
	private IfStockEvidenceService evidence;
	private IfStockAdvisorService advisor;
	private IfStockDiscoveryService discovery;
	private IfNexusCacheService nexusCache;
	private IfApiUsageService usage;
	private EvidenceJobSettings settings;
	private ResearchJobSettings researchSettings;
	private IfDatabaseCopyService copy;
	private DatabaseFailover failover;

	@BeforeEach
	void setUp() {
		connections = mock(IfWealthConnectionDao.class);
		broker = mock(IfBrokerSyncService.class);
		evidence = mock(IfStockEvidenceService.class);
		advisor = mock(IfStockAdvisorService.class);
		discovery = mock(IfStockDiscoveryService.class);
		nexusCache = mock(IfNexusCacheService.class);
		usage = mock(IfApiUsageService.class);
		settings = new EvidenceJobSettings();
		researchSettings = new ResearchJobSettings();
		copy = mock(IfDatabaseCopyService.class);
		failover = mock(DatabaseFailover.class);
		when(nexusCache.tryLock(any(), any(Duration.class))).thenReturn(true);
		org.mockito.Mockito.doAnswer(i -> {
			((BooleanSupplier) i.getArgument(1)).getAsBoolean();
			return null;
		}).when(usage).runJob(any(), any());
		WealthConnectionEntity angel = new WealthConnectionEntity();
		angel.setProvider("angel-one");
		angel.setOwnerUserId(OWNER);
		WealthConnectionEntity other = new WealthConnectionEntity();
		other.setProvider("gemini");
		other.setOwnerUserId("22222222-2222-2222-2222-222222222222");
		when(connections.findAll()).thenReturn(List.of(other, angel));
		when(broker.priceHistoryStartAs(OWNER)).thenReturn(done("2 stocks: 40 daily closes stored"));
		when(evidence.collectAs(OWNER)).thenReturn(finished("2 stocks: 1 statements stored"));
	}

	private static BrokerHistoryResultDto done(String note) {
		BrokerHistoryResultDto dto = new BrokerHistoryResultDto();
		dto.setNote(note);
		return dto;
	}

	private static BrokerHistoryResultDto running() {
		BrokerHistoryResultDto dto = new BrokerHistoryResultDto();
		dto.setRunning(true);
		return dto;
	}

	private static EvidenceRunDto finished(String note) {
		EvidenceRunDto dto = new EvidenceRunDto();
		dto.setNote(note);
		return dto;
	}

	private static EvidenceRunDto runningEvidence() {
		EvidenceRunDto dto = new EvidenceRunDto();
		dto.setRunning(true);
		return dto;
	}

	private StockEvidenceJobServiceImple at(String isoIst) {
		return at(isoIst, 0L, 1000L);
	}

	private StockEvidenceJobServiceImple at(String isoIst, long pollMillis, long maxWaitMillis) {
		Clock clock = Clock.fixed(ZonedDateTime.parse(isoIst + "+05:30[Asia/Kolkata]").toInstant(), IST);
		return new StockEvidenceJobServiceImple(connections, broker, evidence, advisor, discovery, nexusCache, usage, settings, researchSettings, copy, failover, KEY, clock, Runnable::run, pollMillis, maxWaitMillis);
	}

	@Test
	void theTickIsRefusedWithoutTheServiceKeyAndDoesNothing() {
		StockEvidenceJobServiceImple service = at("2026-12-01T17:30:00");
		assertEquals(BaseError.SERVICE_KEY_REJECTED, assertThrows(KarthiException.class, () -> service.runDue(null)).getMessage());
		assertEquals(BaseError.SERVICE_KEY_REJECTED, assertThrows(KarthiException.class, () -> service.runDue("another-key")).getMessage());
		verify(nexusCache, never()).tryLock(any(), any(Duration.class));
		verify(broker, never()).priceHistoryStartAs(any());
	}

	@Test
	void nothingRunsWhenTheJobIsOffOnAWeekendOrBeforeTheStartTimeAndTheLockIsNotTaken() {
		settings.set(new EvidenceJobSettings.Values(false, 17, 0));
		assertEquals(0, at("2026-12-01T17:30:00").runDue(KEY), "switched off");
		settings.reset();
		assertEquals(0, at("2026-12-05T18:00:00").runDue(KEY), "Saturday");
		assertEquals(0, at("2026-12-06T18:00:00").runDue(KEY), "Sunday");
		assertEquals(0, at("2026-12-01T16:59:00").runDue(KEY), "before 17:00");
		verify(nexusCache, never()).tryLock(eq("wealth:evidence-new-stocks"), any(Duration.class));
		verify(broker, never()).priceHistoryStartAs(any());
		verify(evidence, never()).collectAs(any());
	}

	@Test
	void atTheStartTimeTheEvidenceStepsRunAsTheAngelOneOwnerWithoutFetchingPricesAndTheNoteIsKept() {
		assertEquals(1, at("2026-12-01T17:00:00").runDue(KEY));

		verify(evidence).collectAs(OWNER);
		verify(broker, never()).priceHistoryStartAs(any());
		verify(usage).runJob(eq("stock-evidence"), any());
		verify(nexusCache).tryLock(eq("wealth:evidence-job:2026-12-01"), eq(Duration.ofHours(20)));
		assertNotNull(settings.lastRunAt());
		assertEquals("Evidence: 2 stocks: 1 statements stored. News: 0 new headlines stored. Predictions judged: 0. Redebated: 0.", settings.lastNote());
	}

	@Test
	void theDailyRunAlsoJudgesMaturingPredictionsAfterThePriceAndEvidenceStepsAndCountsThem() {
		when(advisor.evaluatePredictions()).thenReturn(4);

		assertEquals(1, at("2026-12-01T17:00:00").runDue(KEY));

		InOrder order = inOrder(evidence, advisor);
		order.verify(evidence).collectAs(OWNER);
		order.verify(advisor).evaluatePredictions();
		order.verify(advisor).redebateStale();
		assertEquals("Evidence: 2 stocks: 1 statements stored. News: 0 new headlines stored. Predictions judged: 4. Redebated: 0.", settings.lastNote());
	}

	@Test
	void theDailyRunAlsoRedebatesStaleRunsAfterJudgingPredictionsAndCountsThem() {
		when(advisor.redebateStale()).thenReturn(3);

		assertEquals(1, at("2026-12-01T17:00:00").runDue(KEY));

		assertEquals("Evidence: 2 stocks: 1 statements stored. News: 0 new headlines stored. Predictions judged: 0. Redebated: 3.", settings.lastNote());
	}

	@Test
	void aFailureJudgingPredictionsIsNotedButDoesNotLoseThePriceAndEvidenceResult() {
		doThrow(new IllegalStateException("database down")).when(advisor).evaluatePredictions();

		at("2026-12-01T17:00:00").runDue(KEY);

		assertEquals("Evidence: 2 stocks: 1 statements stored. News: 0 new headlines stored. Predictions judged: the step stopped before it finished. Redebated: 0.", settings.lastNote());
	}

	@Test
	void aFailureRedebatingStaleRunsIsNotedButDoesNotLoseThePriorSteps() {
		doThrow(new IllegalStateException("agent down")).when(advisor).redebateStale();

		at("2026-12-01T17:00:00").runDue(KEY);

		assertEquals("Evidence: 2 stocks: 1 statements stored. News: 0 new headlines stored. Predictions judged: 0. Redebated: the step stopped before it finished.", settings.lastNote());
	}

	@Test
	void aSecondTickTheSameDayFindsTodaysLockTakenAndRunsNothing() {
		StockEvidenceJobServiceImple service = at("2026-12-01T18:00:00");
		assertEquals(1, service.runDue(KEY));
		when(nexusCache.tryLock(any(), any(Duration.class))).thenReturn(false);
		assertEquals(0, service.runDue(KEY));
		verify(evidence, times(1)).collectAs(OWNER);
	}

	@Test
	void theEvidenceStepWaitsForItsBackgroundWork() {
		when(evidence.collectAs(OWNER)).thenReturn(runningEvidence());
		when(evidence.progress()).thenReturn(runningEvidence(), finished("1 stock: 1 statements stored"));

		at("2026-12-01T17:00:00").runDue(KEY);

		verify(evidence, times(2)).progress();
		assertEquals("Evidence: 1 stock: 1 statements stored. News: 0 new headlines stored. Predictions judged: 0. Redebated: 0.", settings.lastNote());
	}

	@Test
	void aStepThatRunsPastTheWaitLimitIsReportedAndTheNextStepStillRuns() {
		when(evidence.collectAs(OWNER)).thenReturn(runningEvidence());
		when(evidence.progress()).thenReturn(runningEvidence());

		at("2026-12-01T17:00:00", 1L, 3L).runDue(KEY);

		verify(advisor).evaluatePredictions();
		assertTrue(settings.lastNote().startsWith("Evidence: still running after the wait."), settings.lastNote());
	}

	@Test
	void withoutAnAdminWhoOwnsAngelOneNothingRunsAndTheNoteSaysWhy() {
		when(connections.findAll()).thenReturn(List.of());

		assertEquals(1, at("2026-12-01T17:00:00").runDue(KEY));

		verify(broker, never()).priceHistoryStartAs(any());
		verify(evidence, never()).collectAs(any());
		assertTrue(settings.lastNote().startsWith("Nothing ran: no admin owns the Angel One connection"));
	}

	@Test
	void aFailureInsideTheRunIsNotedAndNeverThrown() {
		doThrow(new IllegalStateException("db down")).when(connections).findAll();

		assertEquals(1, at("2026-12-01T17:00:00").runDue(KEY));

		assertEquals("The run stopped before it finished.", settings.lastNote());
	}

	@Test
	void aNewStockGetsTheWholeChainAtOnceEvenOnAWeekendAndTheNoteSaysSo() {
		when(advisor.newStockCount()).thenReturn(2);
		when(advisor.runNewStocks()).thenReturn(2);

		assertEquals(1, at("2026-12-05T11:00:00").runDue(KEY));

		InOrder order = inOrder(broker, evidence, advisor);
		order.verify(broker).priceHistoryStartAs(OWNER);
		order.verify(evidence).collectAs(OWNER);
		order.verify(advisor).runNewStocks();
		verify(nexusCache).tryLock(eq("wealth:evidence-new-stocks"), eq(Duration.ofMinutes(30)));
		assertEquals("New stocks. Price history: 2 stocks: 40 daily closes stored. Evidence: 2 stocks: 1 statements stored. News: 0 new headlines stored. Stock Advisor runs: 2.", settings.lastNote());
	}

	@Test
	void whenTheDailyRunHasAlreadyHappenedANewStockStillGetsItsOwnRun() {
		when(advisor.newStockCount()).thenReturn(1);
		StockEvidenceJobServiceImple service = at("2026-12-01T18:00:00");
		assertEquals(1, service.runDue(KEY));
		when(nexusCache.tryLock(eq("wealth:evidence-job:2026-12-01"), any(Duration.class))).thenReturn(false);

		assertEquals(1, service.runDue(KEY));

		verify(advisor).runNewStocks();
	}


	@Test
	void theNewsHeadlinesAreAStepOfTheOneEvidenceJobAfterTheEvidenceAndNeverRunOnTheirOwn() {
		when(advisor.researchHeldStocks()).thenReturn(12);

		assertEquals(0, at("2026-12-05T03:10:00").runDue(KEY), "a weekend night: nothing is due, the news has no timer of its own");
		verify(advisor, never()).researchHeldStocks();

		assertEquals(1, at("2026-12-01T17:00:00").runDue(KEY));

		InOrder order = inOrder(evidence, advisor);
		order.verify(evidence).collectAs(OWNER);
		order.verify(advisor).researchHeldStocks();
		order.verify(advisor).evaluatePredictions();
		assertTrue(settings.lastNote().contains("News: 12 new headlines stored."), settings.lastNote());
		assertEquals("12 new headlines stored.", researchSettings.lastNote());
		assertNotNull(researchSettings.lastRunAt());
	}

	@Test
	void theNewsStepIsSkippedWhenItsSwitchIsOffNotSetUpOrFailsAndTheOtherStepsStillRun() {
		researchSettings.set(new ResearchJobSettings.Values(false, 3));
		at("2026-12-01T17:00:00").runDue(KEY);
		verify(advisor, never()).researchHeldStocks();
		assertTrue(settings.lastNote().contains("News: switched off."), settings.lastNote());

		researchSettings.set(new ResearchJobSettings.Values(true, 3));
		when(advisor.researchHeldStocks()).thenReturn(-1);
		at("2026-12-01T17:00:00").runDue(KEY);
		assertTrue(settings.lastNote().contains("News: Not run: the AI agent is not set up (Connections, provider ai-agent)."), settings.lastNote());

		when(advisor.researchHeldStocks()).thenThrow(new IllegalStateException("boom"));
		at("2026-12-01T17:00:00").runDue(KEY);
		assertTrue(settings.lastNote().contains("News: The step stopped before it finished. Predictions judged: 0."), settings.lastNote());
		verify(advisor, times(3)).evaluatePredictions();
	}

	@Test
	void aNewStockAlsoGetsItsNewsBeforeItsDebate() {
		when(advisor.newStockCount()).thenReturn(1);
		when(advisor.researchHeldStocks()).thenReturn(5);

		at("2026-12-05T11:00:00").runDue(KEY);

		InOrder order = inOrder(evidence, advisor);
		order.verify(evidence).collectAs(OWNER);
		order.verify(advisor).researchHeldStocks();
		order.verify(advisor).runNewStocks();
	}

	@Test
	void everyTickLooksForAStalledDebateEvenWhenTheJobsAreOffAndTroubleThereDoesNotStopTheTick() {
		settings.set(new EvidenceJobSettings.Values(false, 17, 0));
		researchSettings.set(new ResearchJobSettings.Values(false, 3));
		assertEquals(0, at("2026-12-05T03:10:00").runDue(KEY));
		verify(advisor).resumeStalledRuns();

		when(advisor.resumeStalledRuns()).thenThrow(new IllegalStateException("database down"));
		assertEquals(0, at("2026-12-05T03:11:00").runDue(KEY));
		verify(advisor, times(2)).resumeStalledRuns();

		assertThrows(KarthiException.class, () -> at("2026-12-05T03:12:00").runDue("another-key"));
		verify(advisor, times(2)).resumeStalledRuns();
	}
	@Test
	void withNoNewStockNothingExtraRunsAndNoLockIsTaken() {
		when(advisor.newStockCount()).thenReturn(0);

		assertEquals(0, at("2026-12-05T11:00:00").runDue(KEY));

		verify(nexusCache, never()).tryLock(eq("wealth:evidence-new-stocks"), any(Duration.class));
		verify(advisor, never()).runNewStocks();
	}

	@Test
	void aNewStockIsLeftAloneWhileTheJobIsSwitchedOff() {
		settings.set(new EvidenceJobSettings.Values(false, 17, 0));
		when(advisor.newStockCount()).thenReturn(3);

		assertEquals(0, at("2026-12-05T11:00:00").runDue(KEY));

		verify(advisor, never()).runNewStocks();
		verify(broker, never()).priceHistoryStartAs(any());
	}

	@Test
	void theNewStockLockKeepsTheNextTicksFromStartingTheChainAgain() {
		when(advisor.newStockCount()).thenReturn(1);
		when(nexusCache.tryLock(eq("wealth:evidence-new-stocks"), any(Duration.class))).thenReturn(false);

		assertEquals(0, at("2026-12-05T11:00:00").runDue(KEY));

		verify(broker, never()).priceHistoryStartAs(any());
		verify(advisor, never()).runNewStocks();
	}

	@Test
	void withoutAnAngelOneOwnerTheNewStockChainStopsWithANoteAndNoAdvisorRun() {
		when(advisor.newStockCount()).thenReturn(1);
		when(connections.findAll()).thenReturn(List.of());

		assertEquals(1, at("2026-12-05T11:00:00").runDue(KEY));

		verify(advisor, never()).runNewStocks();
		assertTrue(settings.lastNote().startsWith("Nothing ran for the new stocks: no admin owns the Angel One connection"), settings.lastNote());
	}

	@Test
	void inFreeTimeAiDiscoverTakesAStepAndAPickedShareGetsItsPricesItsEvidenceAndItsDebateInThatOrder() {
		when(discovery.prepareNext()).thenReturn("ABB");
		when(evidence.collectOne(OWNER, "ABB")).thenReturn("statement stored");
		when(discovery.startDebate("ABB", OWNER)).thenReturn("run-1");

		assertEquals(0, at("2026-12-05T10:00:00").runDue(KEY), "a step of the search is not counted as a job run");

		verify(nexusCache).tryLock(eq("wealth:stock-discovery"), eq(Duration.ofMinutes(5)));
		InOrder order = inOrder(discovery, broker, evidence);
		order.verify(discovery).prepareNext();
		order.verify(broker).priceHistoryStartAs(OWNER);
		order.verify(evidence).collectOne(OWNER, "ABB");
		order.verify(discovery).startDebate("ABB", OWNER);
		verify(evidence, never()).collectAs(any());
	}

	// The AI agent reads the standby: a debate started before the copy has carried the fresh figures there is refused for old data.
	private void standbyInUse() {
		when(failover.isSecondConfigured()).thenReturn(true);
		when(failover.isAnyStandbyActive()).thenReturn(true);
		copyJobSwitched(true);
	}

	private void copyJobSwitched(boolean on) {
		DatabaseCopyJobSettingsDto job = new DatabaseCopyJobSettingsDto();
		job.setEnabled(on);
		when(copy.pickCron(KEY)).thenReturn(job);
	}

	@Test
	void theDailyRunCopiesTheFreshFiguresToTheStandbyBeforeItRedebates() {
		standbyInUse();
		when(copy.run(KEY)).thenReturn(89);

		assertEquals(1, at("2026-12-01T17:00:00").runDue(KEY));

		InOrder order = inOrder(evidence, copy, advisor);
		order.verify(evidence).collectAs(OWNER);
		order.verify(copy).run(KEY);
		order.verify(advisor).redebateStale();
		verify(copy, times(1)).run(KEY);
	}

	@Test
	void aCopyThatFailedIsNotRetriedBeforeTheDebates() {
		standbyInUse();
		when(copy.run(KEY)).thenReturn(0);
		when(copy.failedRecently()).thenReturn(false, true);

		assertEquals(1, at("2026-12-01T17:00:00").runDue(KEY));

		verify(copy, times(1)).run(KEY);
	}

	@Test
	void noCopyIsStartedWhileTheLastOneFailedRecently() {
		standbyInUse();
		when(copy.failedRecently()).thenReturn(true);

		assertEquals(1, at("2026-12-01T17:00:00").runDue(KEY));

		verify(copy, never()).run(KEY);
	}

	@Test
	void aNewStocksFiguresAreCopiedToTheStandbyBeforeItsFirstDebate() {
		standbyInUse();
		when(copy.run(KEY)).thenReturn(89);
		when(advisor.newStockCount()).thenReturn(1);

		assertEquals(1, at("2026-12-05T11:00:00").runDue(KEY));

		InOrder order = inOrder(evidence, copy, advisor);
		order.verify(evidence).collectAs(OWNER);
		order.verify(copy).run(KEY);
		order.verify(advisor).runNewStocks();
	}

	@Test
	void aShareFoundByAiDiscoverIsCopiedToTheStandbyBeforeItsDebateStarts() {
		standbyInUse();
		when(copy.run(KEY)).thenReturn(89);
		when(discovery.prepareNext()).thenReturn("ABB");
		when(evidence.collectOne(OWNER, "ABB")).thenReturn("statement stored");

		assertEquals(0, at("2026-12-05T10:00:00").runDue(KEY));

		InOrder order = inOrder(evidence, copy, discovery);
		order.verify(evidence).collectOne(OWNER, "ABB");
		order.verify(copy).run(KEY);
		order.verify(discovery).startDebate("ABB", OWNER);
	}

	@Test
	void aCopyAlreadyRunningIsWaitedOutAndAFailedOneNeverStopsTheDebates() {
		standbyInUse();
		// 0 means another copy is running (or nothing was copied): asked again until one has run
		when(copy.run(KEY)).thenReturn(0, 0, 89);
		assertEquals(1, at("2026-12-01T17:00:00").runDue(KEY));
		verify(copy, times(3)).run(KEY);
		verify(advisor).redebateStale();

		when(copy.run(KEY)).thenReturn(0);
		assertEquals(1, at("2026-12-02T17:00:00").runDue(KEY));
		verify(copy, times(11)).run(KEY);
		verify(advisor, times(2)).redebateStale();

		when(copy.run(KEY)).thenThrow(new IllegalStateException("standby down"));
		assertEquals(1, at("2026-12-03T17:00:00").runDue(KEY));
		verify(advisor, times(3)).redebateStale();
		assertEquals("Evidence: 2 stocks: 1 statements stored. News: 0 new headlines stored. Predictions judged: 0. Redebated: 0.", settings.lastNote());
	}

	@Test
	void noCopyIsAskedForWithNoStandbyInUseWithTheCopyJobSwitchedOffOrWhileTheMainDatabaseIsDown() {
		assertEquals(1, at("2026-12-01T17:00:00").runDue(KEY));
		when(failover.isConfigured()).thenReturn(true);
		assertEquals(1, at("2026-12-02T17:00:00").runDue(KEY), "set but switched off");
		standbyInUse();
		copyJobSwitched(false);
		assertEquals(1, at("2026-12-03T17:00:00").runDue(KEY), "the owner switched the copy job off: it is not run behind their back");
		copyJobSwitched(true);
		when(failover.isOnFallback()).thenReturn(true);
		assertEquals(1, at("2026-12-04T17:00:00").runDue(KEY), "queries are on the standby: there is no main to copy from");

		verify(copy, never()).run(any());
		verify(advisor, times(4)).redebateStale();
	}

	@Test
	void whenAiDiscoverPicksNothingNoPriceOrEvidenceIsFetched() {
		assertEquals(0, at("2026-12-05T10:00:00").runDue(KEY));

		verify(discovery).prepareNext();
		verify(broker, never()).priceHistoryStartAs(any());
		verify(evidence, never()).collectOne(any(), any());
		verify(discovery, never()).startDebate(any(), any());
	}

	@Test
	void aiDiscoverDoesNotRunWhenTheJobIsOffOnTheTickTheDailyRunStartsOrWhileItsOwnLockIsHeld() {
		settings.set(new EvidenceJobSettings.Values(false, 17, 0));
		at("2026-12-05T10:00:00").runDue(KEY);
		settings.reset();
		at("2026-12-01T17:00:00").runDue(KEY);
		when(nexusCache.tryLock(eq("wealth:stock-discovery"), any(Duration.class))).thenReturn(false);
		at("2026-12-05T10:00:00").runDue(KEY);

		verify(discovery, never()).prepareNext();
	}

	@Test
	void aFailureInsideTheAiDiscoverStepIsNeverThrownAndWithoutAnAngelOneOwnerNothingIsPicked() {
		when(discovery.prepareNext()).thenThrow(new IllegalStateException("database down"));
		assertEquals(0, at("2026-12-05T10:00:00").runDue(KEY));

		when(connections.findAll()).thenReturn(List.of());
		assertEquals(0, at("2026-12-05T10:05:00").runDue(KEY));
		verify(discovery, times(1)).prepareNext();
	}

	@Test
	void whenTheBrokerSignInFailsOrNseRefusesThePickedShareGoesBackAndTheSearchWaitsWithoutADebate() {
		when(discovery.prepareNext()).thenReturn("ABB");
		when(broker.priceHistoryStartAs(OWNER)).thenThrow(new KarthiException(BaseError.CREDENTIALS_INCOMPLETE));

		assertEquals(0, at("2026-12-05T10:00:00").runDue(KEY));

		verify(discovery).waitAfterRefusedFetch("ABB", "the broker sign-in did not work");
		verify(evidence, never()).collectOne(any(), any());
		verify(discovery, never()).startDebate(any(), any());

		org.mockito.Mockito.doReturn(done("17 stocks: 243 daily closes stored")).when(broker).priceHistoryStartAs(OWNER);
		when(evidence.collectOne(OWNER, "ABB")).thenReturn("statement refused");
		assertEquals(0, at("2026-12-05T10:05:00").runDue(KEY));

		verify(discovery).waitAfterRefusedFetch("ABB", "NSE refused to give the filings");
		verify(discovery, never()).startDebate(any(), any());
	}

	@Test
	void aGapThatIsAboutTheShareItselfIsNotARefusalSoItsDebateStillStarts() {
		when(discovery.prepareNext()).thenReturn("ABB", "TRENT");
		when(evidence.collectOne(OWNER, "ABB")).thenReturn("statement none, 0 announcements, technical figures stored");
		when(evidence.collectOne(OWNER, "TRENT")).thenReturn("statement failed, 2 announcements, no technical figures");

		at("2026-12-05T10:00:00").runDue(KEY);
		at("2026-12-05T10:05:00").runDue(KEY);

		verify(discovery).startDebate("ABB", OWNER);
		verify(discovery).startDebate("TRENT", OWNER);
		verify(discovery, never()).waitAfterRefusedFetch(any(), any());
	}

	@Test
	void whenThePricesCouldNotBeFetchedThePickedShareGoesBackAndNoDebateStartsWithoutAPrice() {
		when(discovery.prepareNext()).thenReturn("JSWSTEEL");
		when(broker.priceHistoryStartAs(OWNER)).thenReturn(done("Failed: Angel One asked to slow down (kept quiet for 27 s more)"));

		assertEquals(0, at("2026-12-05T10:00:00").runDue(KEY));

		verify(discovery).waitAfterRefusedFetch("JSWSTEEL", "the prices could not be fetched");
		verify(evidence, never()).collectOne(any(), any());
		verify(discovery, never()).startDebate(any(), any());
	}
}
