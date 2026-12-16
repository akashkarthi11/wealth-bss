package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthUserConnectionDao;
import com.wealth.bss.common.model.entity.WealthUserConnectionEntity;
import com.wealth.bss.common.model.entity.WealthUserSyncEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusEventService;
import com.wealth.bss.serviceinterface.IfGmailService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.admin.GmailFetchResultDto;
import com.wealth.common.model.dto.admin.GmailStatementResultDto;
import com.wealth.common.model.dto.admin.GmailSyncRequestDto;
import com.wealth.common.model.dto.admin.GmailSyncStatusDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class GmailSyncServiceImpleTest {

	private static final String USER = "7f9c1a52-0000-4000-8000-000000000001";
	private static final String GMAIL = WealthServiceConstants.GMAIL_USER;
	private static final int STALE = WealthServiceConstants.SYNC_STALE_SECONDS;

	private IfWealthUserConnectionDao dao;
	private IfGmailService gmail;
	private IfNexusEventService events;
	private ScheduledFuture<?> heartbeat;
	private GmailSyncServiceImple service;
	private Consumer<String> kafkaHandler;
	private static final String SERVICE_KEY = "the-service-key";
	private static final String OTHER_USER = "7f9c1a52-0000-4000-8000-000000000002";
	private com.wealth.bss.nexus.service.IfNexusCacheService nexusCache;
	private com.wealth.bss.nexus.service.IfApiUsageService usage;
	private com.wealth.bss.config.GmailJobSettings jobs;
	private Moving moving;

	// A clock the test moves.
	private static final class Moving extends java.time.Clock {
		private java.time.Instant now;

		Moving(java.time.Instant start) {
			this.now = start;
		}

		void plusMinutes(long minutes) {
			now = now.plusSeconds(minutes * 60);
		}

		@Override
		public java.time.ZoneId getZone() {
			return java.time.ZoneOffset.UTC;
		}

		@Override
		public java.time.Clock withZone(java.time.ZoneId zone) {
			return this;
		}

		@Override
		public java.time.Instant instant() {
			return now;
		}
	}

	@BeforeEach
	@SuppressWarnings("unchecked")
	void setUp() {
		dao = mock(IfWealthUserConnectionDao.class);
		gmail = mock(IfGmailService.class);
		events = mock(IfNexusEventService.class);
		ScheduledExecutorService beat = mock(ScheduledExecutorService.class);
		heartbeat = mock(ScheduledFuture.class);
		doReturn(heartbeat).when(beat).scheduleAtFixedRate(any(Runnable.class), anyLong(), anyLong(), any(TimeUnit.class));
		Executor direct = Runnable::run;
		nexusCache = mock(com.wealth.bss.nexus.service.IfNexusCacheService.class);
		when(nexusCache.tryLock(any(), any(java.time.Duration.class))).thenReturn(true);
		usage = mock(com.wealth.bss.nexus.service.IfApiUsageService.class);
		org.mockito.Mockito.doAnswer(i -> {
			((java.util.function.BooleanSupplier) i.getArgument(1)).getAsBoolean();
			return null;
		}).when(usage).runJob(any(), any());
		jobs = new com.wealth.bss.config.GmailJobSettings();
		moving = new Moving(java.time.Instant.parse("2026-12-01T10:00:00Z"));
		service = new GmailSyncServiceImple(dao, gmail, events, direct, beat, new long[] { 0, 0 }, nexusCache, usage, jobs, moving, SERVICE_KEY);
		ArgumentCaptor<Consumer<String>> captor = ArgumentCaptor.forClass(Consumer.class);
		verify(events).onGmailSync(captor.capture());
		kafkaHandler = captor.getValue();
		RequestHeaderUtil.setUserId(USER);
		when(dao.find(USER, GMAIL)).thenReturn(new WealthUserConnectionEntity());
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static GmailSyncRequestDto ask(String kind) {
		GmailSyncRequestDto request = new GmailSyncRequestDto();
		request.setKind(kind);
		return request;
	}

	private static WealthUserSyncEntity row(String stage, boolean stale) {
		WealthUserSyncEntity row = new WealthUserSyncEntity();
		row.setSyncKind("all");
		row.setSyncStage(stage);
		row.setStale(stale);
		row.setSyncStartedAt(new Timestamp(1_000));
		row.setSyncUpdatedAt(new Timestamp(2_000));
		return row;
	}

	@Test
	void aBadKindOrAnUnconnectedMailboxIsRefusedBeforeAnythingStarts() {
		assertEquals(BaseError.GMAIL_REQUEST_INVALID, assertThrows(KarthiException.class, () -> service.start(ask("everything"))).getMessage());
		assertEquals(BaseError.GMAIL_REQUEST_INVALID, assertThrows(KarthiException.class, () -> service.start(null)).getMessage());
		when(dao.find(USER, GMAIL)).thenReturn(null);
		assertEquals(BaseError.GMAIL_NOT_CONNECTED, assertThrows(KarthiException.class, () -> service.start(ask("all"))).getMessage());
		verify(dao, never()).claimSync(anyString(), anyString(), anyString(), anyInt());
	}

	@Test
	void aStartThatKafkaTakesIsLeftToTheConsumerAndTheStatusIsReturned() {
		when(dao.claimSync(USER, GMAIL, "all", STALE)).thenReturn(true);
		when(events.publishGmailSync(eq(USER), anyString())).thenReturn(true);
		when(dao.findSync(USER, GMAIL, STALE)).thenReturn(row("queued", false));

		GmailSyncStatusDto status = service.start(ask("all"));

		verify(events).publishGmailSync(eq(USER), contains("\"kind\":\"all\""));
		verify(gmail, never()).fetch();
		assertEquals("queued", status.getStage());
		assertTrue(status.isInProgress());
	}

	@Test
	void whenKafkaIsDownTheWorkerReadsAlertsThenStatementsAndSavesBothResults() {
		when(dao.claimSync(USER, GMAIL, "all", STALE)).thenReturn(true);
		when(events.publishGmailSync(eq(USER), anyString())).thenReturn(false);
		GmailFetchResultDto alerts = new GmailFetchResultDto();
		alerts.setRead(18);
		alerts.setAdded(12);
		when(gmail.fetch()).thenReturn(alerts);
		GmailStatementResultDto statements = new GmailStatementResultDto();
		statements.setRead(4);
		statements.setOpened(3);
		when(gmail.statements()).thenReturn(statements);

		service.start(ask("all"));

		verify(dao).setSyncStage(USER, GMAIL, "reading_alerts");
		verify(dao).setSyncStage(USER, GMAIL, "reading_statements");
		ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
		verify(dao).finishSync(eq(USER), eq(GMAIL), eq("done"), eq(null), json.capture());
		assertTrue(json.getValue().contains("\"read\":18") && json.getValue().contains("\"opened\":3"), json.getValue());
		verify(heartbeat).cancel(false);
		assertEquals(null, RequestHeaderUtil.getUserId(), "the worker clears the user it borrowed");
	}

	@Test
	void aFailedAlertsReadDoesNotStopTheStatementsAndTheNoteSaysWhatFailed() {
		when(dao.claimSync(USER, GMAIL, "all", STALE)).thenReturn(true);
		when(events.publishGmailSync(eq(USER), anyString())).thenReturn(false);
		when(gmail.fetch()).thenThrow(new KarthiException(BaseError.GMAIL_FETCH_FAILED));
		when(gmail.statements()).thenReturn(new GmailStatementResultDto());

		service.start(ask("all"));

		verify(gmail).statements();
		verify(dao).finishSync(eq(USER), eq(GMAIL), eq("failed"), eq("alerts=" + BaseError.GMAIL_FETCH_FAILED), anyString());
	}

	@Test
	void aStatementsReadThatFailsForAMomentIsTriedAgainInTheBackgroundUntilItWorks() {
		when(dao.claimSync(USER, GMAIL, "statements", STALE)).thenReturn(true);
		when(events.publishGmailSync(eq(USER), anyString())).thenReturn(false);
		GmailStatementResultDto statements = new GmailStatementResultDto();
		statements.setOpened(5);
		when(gmail.statements()).thenThrow(new KarthiException(BaseError.GMAIL_FETCH_FAILED)).thenThrow(new KarthiException(BaseError.GMAIL_FETCH_FAILED)).thenReturn(statements);

		service.start(ask("statements"));

		verify(gmail, times(3)).statements();
		verify(dao).finishSync(eq(USER), eq(GMAIL), eq("done"), eq(null), anyString());
	}

	@Test
	void aReadThatKeepsFailingGivesUpAfterTheRetriesAndSaysWhatFailed() {
		when(dao.claimSync(USER, GMAIL, "statements", STALE)).thenReturn(true);
		when(events.publishGmailSync(eq(USER), anyString())).thenReturn(false);
		when(gmail.statements()).thenThrow(new KarthiException(BaseError.GMAIL_FETCH_FAILED));

		service.start(ask("statements"));

		verify(gmail, times(3)).statements();
		verify(dao).finishSync(eq(USER), eq(GMAIL), eq("failed"), eq("statements=" + BaseError.GMAIL_FETCH_FAILED), anyString());
	}

	@Test
	void aFailureThatAnotherTryCannotFixIsNotRepeated() {
		when(dao.claimSync(USER, GMAIL, "statements", STALE)).thenReturn(true);
		when(events.publishGmailSync(eq(USER), anyString())).thenReturn(false);
		when(gmail.statements()).thenThrow(new KarthiException(BaseError.GMAIL_NOT_CONNECTED));

		service.start(ask("statements"));

		verify(gmail, times(1)).statements();
		verify(dao).finishSync(eq(USER), eq(GMAIL), eq("failed"), eq("statements=" + BaseError.GMAIL_NOT_CONNECTED), anyString());
	}

	@Test
	void aKindOfStatementsOnlyNeverTouchesTheAlerts() {
		when(dao.claimSync(USER, GMAIL, "statements", STALE)).thenReturn(true);
		when(events.publishGmailSync(eq(USER), anyString())).thenReturn(false);
		when(gmail.statements()).thenReturn(new GmailStatementResultDto());

		service.start(ask("statements"));

		verify(gmail, never()).fetch();
		verify(dao, never()).setSyncStage(USER, GMAIL, "reading_alerts");
	}

	@Test
	void aReadThatIsAlreadyInProgressStartsNothingNew() {
		when(dao.claimSync(USER, GMAIL, "alerts", STALE)).thenReturn(false);
		when(dao.findSync(USER, GMAIL, STALE)).thenReturn(row("reading_statements", false));

		GmailSyncStatusDto status = service.start(ask("alerts"));

		verify(events, never()).publishGmailSync(anyString(), anyString());
		verify(gmail, never()).fetch();
		assertEquals("reading_statements", status.getStage());
		assertTrue(status.isInProgress());
	}

	@Test
	void aRequestThatComesBackFromKafkaRunsOnAWorkerAsTheUserWhoAsked() {
		when(gmail.fetch()).thenReturn(new GmailFetchResultDto());

		kafkaHandler.accept("{\"userId\":\"" + USER + "\",\"kind\":\"alerts\"}");

		verify(gmail).fetch();
		verify(dao).finishSync(eq(USER), eq(GMAIL), eq("done"), eq(null), anyString());
		kafkaHandler.accept("not json");
		kafkaHandler.accept("{\"userId\":\"\",\"kind\":\"all\"}");
		verify(gmail).fetch();
	}

	// ---- the timed read: the BFF tick once a minute ----

	private WealthUserSyncEntity startedAgo(String stage, boolean stale, long minutes) {
		WealthUserSyncEntity row = row(stage, stale);
		row.setSyncStartedAt(new Timestamp(moving.millis() - minutes * 60_000L));
		return row;
	}

	private void withAutoUsers(IfGmailService.AutoFetch... users) {
		when(gmail.autoFetchUsers()).thenReturn(java.util.List.of(users));
		when(events.publishGmailSync(anyString(), anyString())).thenReturn(true);
	}

	@Test
	void theTickIsRefusedWithoutTheServiceKeyAndDoesNothing() {
		withAutoUsers(new IfGmailService.AutoFetch(USER, 15));
		assertEquals(BaseError.SERVICE_KEY_REJECTED, assertThrows(KarthiException.class, () -> service.startDue(null)).getMessage());
		assertEquals(BaseError.SERVICE_KEY_REJECTED, assertThrows(KarthiException.class, () -> service.startDue("another-key")).getMessage());
		verify(dao, never()).claimSync(anyString(), anyString(), anyString(), anyInt());
		verify(nexusCache, never()).tryLock(any(), any(java.time.Duration.class));
	}

	@Test
	void whenAnAdminSwitchesTheJobOffOrAnotherInstanceHoldsTheLockNothingStarts() {
		withAutoUsers(new IfGmailService.AutoFetch(USER, 15));
		jobs.set(new com.wealth.bss.config.GmailJobSettings.Values(false, 15, java.util.List.of(5, 15, 30, 60)));
		assertEquals(0, service.startDue(SERVICE_KEY));
		verify(nexusCache, never()).tryLock(any(), any(java.time.Duration.class));

		jobs.reset();
		when(nexusCache.tryLock(eq("wealth:gmail-fetch:lock"), any(java.time.Duration.class))).thenReturn(false);
		assertEquals(0, service.startDue(SERVICE_KEY));
		verify(dao, never()).claimSync(anyString(), anyString(), anyString(), anyInt());
	}

	@Test
	void aUserWithNoReadYetIsDueAtOnceAndTheReadIsAlertsAndStatementsCountedAsOneRunOfTheJob() {
		withAutoUsers(new IfGmailService.AutoFetch(USER, 15));
		when(dao.findSync(USER, GMAIL, STALE)).thenReturn(null);
		when(dao.claimSync(USER, GMAIL, "all", STALE)).thenReturn(true);

		assertEquals(1, service.startDue(SERVICE_KEY));

		verify(events).publishGmailSync(eq(USER), contains("\"kind\":\"all\""));
		verify(usage).runJob(eq("gmail-fetch"), any());
	}

	@Test
	void aUserIsStartedOnlyWhenTheirOwnIntervalHasPassedSinceTheLastReadBegan() {
		withAutoUsers(new IfGmailService.AutoFetch(USER, 15), new IfGmailService.AutoFetch(OTHER_USER, 60));
		when(dao.claimSync(anyString(), eq(GMAIL), eq("all"), eq(STALE))).thenReturn(true);
		when(dao.findSync(USER, GMAIL, STALE)).thenReturn(startedAgo("done", false, 10));
		when(dao.findSync(OTHER_USER, GMAIL, STALE)).thenReturn(startedAgo("done", false, 10));
		assertEquals(0, service.startDue(SERVICE_KEY), "10 minutes: neither is due");
		verify(usage, never()).runJob(any(), any());

		when(dao.findSync(USER, GMAIL, STALE)).thenReturn(startedAgo("done", false, 15));
		assertEquals(1, service.startDue(SERVICE_KEY), "15 minutes: only the 15-minute user");
		verify(dao).claimSync(USER, GMAIL, "all", STALE);
		verify(dao, never()).claimSync(eq(OTHER_USER), anyString(), anyString(), anyInt());

		when(dao.findSync(OTHER_USER, GMAIL, STALE)).thenReturn(startedAgo("done", false, 60));
		assertEquals(2, service.startDue(SERVICE_KEY), "an hour for the other one");
	}

	private WealthUserSyncEntity readAt(long alertsMinutesAgo, long statementsMinutesAgo) {
		WealthUserSyncEntity row = row("done", false);
		row.setSyncStartedAt(new Timestamp(moving.millis()));
		row.setSyncResult("{\"alertsAt\":" + (moving.millis() - alertsMinutesAgo * 60_000L) + ",\"statementsAt\":" + (moving.millis() - statementsMinutesAgo * 60_000L) + "}");
		return row;
	}

	@Test
	void alertsAndStatementsEachStartOnTheirOwnIntervalAndBothTogetherWhenBothAreDue() {
		withAutoUsers(new IfGmailService.AutoFetch(USER, 15, 60));
		when(dao.claimSync(eq(USER), eq(GMAIL), anyString(), eq(STALE))).thenReturn(true);

		when(dao.findSync(USER, GMAIL, STALE)).thenReturn(readAt(10, 10));
		assertEquals(0, service.startDue(SERVICE_KEY), "neither part is due after 10 minutes");

		when(dao.findSync(USER, GMAIL, STALE)).thenReturn(readAt(15, 15));
		assertEquals(1, service.startDue(SERVICE_KEY));
		verify(dao).claimSync(USER, GMAIL, "alerts", STALE);

		when(dao.findSync(USER, GMAIL, STALE)).thenReturn(readAt(15, 60));
		assertEquals(1, service.startDue(SERVICE_KEY));
		verify(dao).claimSync(USER, GMAIL, "all", STALE);

		when(dao.findSync(USER, GMAIL, STALE)).thenReturn(readAt(5, 60));
		assertEquals(1, service.startDue(SERVICE_KEY));
		verify(dao).claimSync(USER, GMAIL, "statements", STALE);
	}

	@Test
	void aPartWithNoSavedTimeWhileTheOtherHasOneIsDueAndAnOldResultFallsBackToTheLastReadStart() {
		withAutoUsers(new IfGmailService.AutoFetch(USER, 15, 60));
		when(dao.claimSync(eq(USER), eq(GMAIL), anyString(), eq(STALE))).thenReturn(true);
		WealthUserSyncEntity half = row("done", false);
		half.setSyncStartedAt(new Timestamp(moving.millis()));
		half.setSyncResult("{\"alertsAt\":" + moving.millis() + "}");
		when(dao.findSync(USER, GMAIL, STALE)).thenReturn(half);
		assertEquals(1, service.startDue(SERVICE_KEY));
		verify(dao).claimSync(USER, GMAIL, "statements", STALE);

		when(dao.findSync(USER, GMAIL, STALE)).thenReturn(startedAgo("done", false, 10));
		assertEquals(0, service.startDue(SERVICE_KEY), "an old result: the last read start counts for both parts");
	}

	@Test
	void aReadKeepsTheTimeEachPartStartedForTheNextCheck() {
		when(dao.findSync(USER, GMAIL, STALE)).thenReturn(null);
		when(gmail.fetch()).thenReturn(new GmailFetchResultDto());
		service.run(USER, "alerts");
		ArgumentCaptor<String> saved = ArgumentCaptor.forClass(String.class);
		verify(dao).finishSync(eq(USER), eq(GMAIL), eq("done"), eq(null), saved.capture());
		assertTrue(saved.getValue().contains("\"alertsAt\":" + moving.millis()));
		assertFalse(saved.getValue().contains("statementsAt"));
	}

	@Test
	void aReadAlreadyInProgressIsNeverStartedAgainButOneThatStoppedMovingIs() {
		withAutoUsers(new IfGmailService.AutoFetch(USER, 5));
		when(dao.claimSync(USER, GMAIL, "all", STALE)).thenReturn(true);
		when(dao.findSync(USER, GMAIL, STALE)).thenReturn(startedAgo("reading_statements", false, 30));
		assertEquals(0, service.startDue(SERVICE_KEY), "still reading, however long it has been");

		when(dao.findSync(USER, GMAIL, STALE)).thenReturn(startedAgo("reading_statements", true, 30));
		assertEquals(1, service.startDue(SERVICE_KEY), "a stuck read is replaced");
	}

	@Test
	void aClaimThatAManualReadWonMeansNothingIsStartedForThatUserAndNobodyIsDueWithoutTheSwitch() {
		withAutoUsers(new IfGmailService.AutoFetch(USER, 15));
		when(dao.findSync(USER, GMAIL, STALE)).thenReturn(null);
		when(dao.claimSync(USER, GMAIL, "all", STALE)).thenReturn(false);
		assertEquals(0, service.startDue(SERVICE_KEY));
		verify(events, never()).publishGmailSync(anyString(), anyString());

		withAutoUsers();
		assertEquals(0, service.startDue(SERVICE_KEY));
	}

	@Test
	void theTimedReadWorksWithoutKafkaByHandingTheReadToAWorker() {
		withAutoUsers(new IfGmailService.AutoFetch(USER, 15));
		when(events.publishGmailSync(anyString(), anyString())).thenReturn(false);
		when(dao.findSync(USER, GMAIL, STALE)).thenReturn(null);
		when(dao.claimSync(USER, GMAIL, "all", STALE)).thenReturn(true);
		GmailFetchResultDto alerts = new GmailFetchResultDto();
		alerts.setRead(3);
		when(gmail.fetch()).thenReturn(alerts);
		when(gmail.statements()).thenReturn(new GmailStatementResultDto());

		assertEquals(1, service.startDue(SERVICE_KEY));

		verify(gmail).fetch();
		verify(gmail).statements();
		verify(dao).finishSync(eq(USER), eq(GMAIL), eq("done"), eq(null), anyString());
	}

	@Test
	void theStatusIsIdleBeforeTheFirstReadAndFailedWhenARunningReadStoppedMoving() {
		when(dao.findSync(USER, GMAIL, STALE)).thenReturn(null);
		assertEquals("idle", service.status().getStage());
		assertFalse(service.status().isInProgress());

		when(dao.findSync(USER, GMAIL, STALE)).thenReturn(row("reading_alerts", true));
		GmailSyncStatusDto stopped = service.status();
		assertEquals("failed", stopped.getStage());
		assertFalse(stopped.isInProgress());
		assertNotNull(stopped.getNote());

		WealthUserSyncEntity done = row("done", false);
		done.setSyncResult("{\"alerts\":{\"read\":5,\"added\":2},\"statements\":{\"read\":1,\"opened\":1}}");
		when(dao.findSync(USER, GMAIL, STALE)).thenReturn(done);
		GmailSyncStatusDto finished = service.status();
		assertEquals("done", finished.getStage());
		assertEquals(5, finished.getAlerts().getRead());
		assertEquals(1, finished.getStatements().getOpened());
	}

	private GmailSyncServiceImple roleService(String role, ScheduledExecutorService beat, java.util.List<Runnable> ran) {
		IfNexusEventService roleEvents = mock(IfNexusEventService.class);
		events = roleEvents;
		doReturn(heartbeat).when(beat).scheduleAtFixedRate(any(Runnable.class), anyLong(), anyLong(), any(TimeUnit.class));
		when(gmail.fetch()).thenReturn(new GmailFetchResultDto());
		when(gmail.statements()).thenReturn(new GmailStatementResultDto());
		return new GmailSyncServiceImple(dao, gmail, roleEvents, ran::add, beat, new long[] { 0, 0 }, nexusCache, usage, jobs, moving, SERVICE_KEY, role);
	}

	@Test
	void theApiRoleOnlyQueuesTheReadAndNeitherKafkaNorAWorkerRunsIt() {
		ScheduledExecutorService beat = mock(ScheduledExecutorService.class);
		java.util.List<Runnable> ran = new java.util.ArrayList<>();
		GmailSyncServiceImple api = roleService("api", beat, ran);
		when(dao.claimSync(USER, GMAIL, "all", STALE)).thenReturn(true);
		when(dao.findSync(USER, GMAIL, STALE)).thenReturn(row("queued", false));

		GmailSyncStatusDto status = api.start(ask("all"));

		assertEquals("queued", status.getStage());
		assertTrue(ran.isEmpty(), "the API copy never runs a read");
		verify(events, never()).onGmailSync(any());
		verify(events, never()).publishGmailSync(anyString(), anyString());
		verify(beat, never()).scheduleWithFixedDelay(any(Runnable.class), anyLong(), anyLong(), any(TimeUnit.class));
	}

	@Test
	void theWorkerRoleRunsEachQueuedReadOnceAndSkipsOnesStillRunning() {
		ScheduledExecutorService beat = mock(ScheduledExecutorService.class);
		java.util.List<Runnable> ran = new java.util.ArrayList<>();
		GmailSyncServiceImple worker = roleService("worker", beat, ran);
		verify(beat).scheduleWithFixedDelay(any(Runnable.class), eq((long) WealthServiceConstants.SYNC_POLL_SECONDS), eq((long) WealthServiceConstants.SYNC_POLL_SECONDS), eq(TimeUnit.SECONDS));
		verify(events, never()).onGmailSync(any());
		WealthUserSyncEntity queued = new WealthUserSyncEntity();
		queued.setUserId(USER);
		queued.setSyncKind("all");
		when(dao.findQueuedSyncs(GMAIL)).thenReturn(java.util.List.of(queued));

		worker.pickUpQueued();
		worker.pickUpQueued();

		assertEquals(1, ran.size(), "the second check finds the same user still running and skips it");
		ran.get(0).run();
		verify(dao).setSyncStage(USER, GMAIL, "reading_alerts");
		worker.pickUpQueued();
		assertEquals(2, ran.size(), "once the read ended the user may be picked up again");
	}

	@Test
	void theWorkerSurvivesAFailedQueueCheck() {
		ScheduledExecutorService beat = mock(ScheduledExecutorService.class);
		java.util.List<Runnable> ran = new java.util.ArrayList<>();
		GmailSyncServiceImple worker = roleService("worker", beat, ran);
		when(dao.findQueuedSyncs(GMAIL)).thenThrow(new IllegalStateException("db down"));

		worker.pickUpQueued();

		assertTrue(ran.isEmpty());
	}
}
