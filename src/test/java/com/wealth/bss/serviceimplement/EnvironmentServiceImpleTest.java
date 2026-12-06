package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.config.EnvironmentSettings;
import com.wealth.bss.config.JobSettings;
import com.wealth.bss.config.KafkaEndpoint;
import com.wealth.bss.config.PostgresEndpoint;
import com.wealth.bss.config.RedisEndpoint;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.admin.ConnectionDto;
import com.wealth.common.model.dto.admin.ConnectionRequestDto;

class EnvironmentServiceImpleTest {

	private IfRequestContextService context;
	private RedisEndpoint redis;
	private KafkaEndpoint kafka;
	private PostgresEndpoint postgres;
	private EnvironmentSettings settings;
	private JobSettings jobs;
	private com.wealth.bss.config.GmailJobSettings gmailJobs;
	private com.wealth.bss.config.EvidenceJobSettings evidenceJob;
	private com.wealth.bss.config.InterestJobSettings interestJob;
	private com.wealth.bss.config.ResearchJobSettings researchJob;
	private com.wealth.bss.config.TaskJobSettings taskJob;
	private com.wealth.bss.config.DatabaseCopyJobSettings databaseCopyJob;
	private com.wealth.bss.config.KafkaClusters clusters;
	private EnvironmentServiceImple service;

	@BeforeEach
	void setUp() {
		context = mock(IfRequestContextService.class);
		redis = mock(RedisEndpoint.class);
		kafka = mock(KafkaEndpoint.class);
		clusters = org.mockito.Mockito.spy(new com.wealth.bss.config.KafkaClusters(kafka));
		postgres = mock(PostgresEndpoint.class);
		settings = mock(EnvironmentSettings.class);
		jobs = new JobSettings();
		gmailJobs = new com.wealth.bss.config.GmailJobSettings();
		evidenceJob = new com.wealth.bss.config.EvidenceJobSettings();
		interestJob = new com.wealth.bss.config.InterestJobSettings();
		researchJob = new com.wealth.bss.config.ResearchJobSettings();
		taskJob = new com.wealth.bss.config.TaskJobSettings();
		databaseCopyJob = new com.wealth.bss.config.DatabaseCopyJobSettings();
		service = new EnvironmentServiceImple(context, redis, kafka, postgres, settings, jobs, gmailJobs, evidenceJob, interestJob, researchJob, taskJob, databaseCopyJob, clusters, "the-service-key", "deployed-code");
		when(postgres.current()).thenReturn("db.example.com:5432");
		when(postgres.defaultAddress()).thenReturn("db.example.com:5432");
		when(redis.current()).thenReturn("redis.example.com:6379");
		when(redis.defaultAddress()).thenReturn("redis.example.com:6379");
		when(redis.isConfigured()).thenReturn(true);
		when(redis.isFirstOn()).thenReturn(true);
		when(kafka.isEnabled()).thenReturn(true);
		when(kafka.current()).thenReturn("");
		when(kafka.defaultServers()).thenReturn("");
	}

	private ConnectionRequestDto request(String address) {
		ConnectionRequestDto r = new ConnectionRequestDto();
		r.setUrl(address);
		return r;
	}

	private String codeOf(Runnable call) {
		return assertThrows(KarthiException.class, call::run).getMessage();
	}

	private com.wealth.common.model.dto.admin.JobSettingsDto jobRequest(boolean enabled, int defaultMinutes, java.util.List<Integer> minutes, int runs, int holidayMinutes) {
		com.wealth.common.model.dto.admin.JobSettingsDto r = new com.wealth.common.model.dto.admin.JobSettingsDto();
		r.setEnabled(enabled);
		r.setDefaultMinutes(defaultMinutes);
		r.setMinutes(minutes);
		r.setHolidayRuns(runs);
		r.setHolidayMinutes(holidayMinutes);
		return r;
	}

	@Test
	void theJobSettingsStartAtTheDeployedDefaultsAndAnUpdateIsSavedBeforeItIsUsed() {
		var now = service.jobsGet();
		assertTrue(now.isEnabled() && !now.isCustomised());
		assertEquals(10, now.getDefaultMinutes());
		assertEquals(java.util.List.of(1, 5, 10, 15, 30, 60), now.getMinutes());
		assertEquals(3, now.getHolidayRuns());
		assertEquals(30, now.getHolidayMinutes());

		var changed = service.jobsUpdate(jobRequest(false, 15, java.util.List.of(5, 15, 60), 4, 45));
		org.mockito.InOrder order = org.mockito.Mockito.inOrder(settings);
		order.verify(settings).saveJobs(new JobSettings.Values(false, 15, java.util.List.of(5, 15, 60), 4, 45));
		assertTrue(!changed.isEnabled() && changed.isCustomised());
		assertEquals(java.util.List.of(5, 15, 60), jobs.current().minutes());

		var back = service.jobsReset();
		verify(settings).resetJobs();
		assertTrue(back.isEnabled() && !back.isCustomised());
	}

	@Test
	void aJobSettingThatIsNotUsableIsRefusedAndNothingIsSavedOrChanged() {
		java.util.List<Integer> all = java.util.List.of(1, 5, 10, 15, 30, 60);
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.jobsUpdate(null)));
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.jobsUpdate(jobRequest(true, 10, null, 3, 30))));
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.jobsUpdate(jobRequest(true, 10, java.util.List.of(), 3, 30))));
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.jobsUpdate(jobRequest(true, 7, java.util.List.of(7, 10), 3, 30))), "7 is not a supported interval");
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.jobsUpdate(jobRequest(true, 10, java.util.List.of(5, 15), 3, 30))), "the default must be one of the allowed");
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.jobsUpdate(jobRequest(true, 5, java.util.List.of(5, 5), 3, 30))), "no repeats");
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.jobsUpdate(jobRequest(true, 10, all, 1, 30))));
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.jobsUpdate(jobRequest(true, 10, all, 11, 30))));
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.jobsUpdate(jobRequest(true, 10, all, 3, 9))));
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.jobsUpdate(jobRequest(true, 10, all, 3, 121))));
		verify(settings, never()).saveJobs(any());
		assertEquals(JobSettings.defaults(), jobs.current());
		service.jobsUpdate(jobRequest(true, 10, all, 2, 10));
		service.jobsUpdate(jobRequest(true, 10, all, 10, 120));
	}

	@Test
	void ifTheJobSettingsCannotBeSavedTheOnesInUseDoNotChange() {
		doThrow(new IllegalStateException("violates check constraint")).when(settings).saveJobs(any());
		assertThrows(IllegalStateException.class, () -> service.jobsUpdate(jobRequest(false, 10, java.util.List.of(1, 5, 10, 15, 30, 60), 3, 30)));
		assertTrue(jobs.current().enabled(), "not saved, so not used");
	}

	private com.wealth.common.model.dto.admin.GmailJobSettingsDto gmailRequest(boolean enabled, int defaultMinutes, java.util.List<Integer> minutes) {
		com.wealth.common.model.dto.admin.GmailJobSettingsDto r = new com.wealth.common.model.dto.admin.GmailJobSettingsDto();
		r.setEnabled(enabled);
		r.setDefaultMinutes(defaultMinutes);
		r.setMinutes(minutes);
		return r;
	}

	@Test
	void theGmailJobSettingsStartAtTheDefaultsAndAnUpdateIsSavedBeforeItIsUsedThenReset() {
		var now = service.gmailJobsGet();
		assertTrue(now.isEnabled() && !now.isCustomised());
		assertEquals(15, now.getDefaultMinutes());
		assertEquals(java.util.List.of(5, 15, 30, 60), now.getMinutes());

		var changed = service.gmailJobsUpdate(gmailRequest(false, 30, java.util.List.of(30, 60)));
		verify(settings).saveGmailJobs(new com.wealth.bss.config.GmailJobSettings.Values(false, 30, java.util.List.of(30, 60)));
		assertTrue(!changed.isEnabled() && changed.isCustomised());
		assertEquals(java.util.List.of(30, 60), gmailJobs.current().minutes());

		var back = service.gmailJobsReset();
		verify(settings).resetGmailJobs();
		assertTrue(back.isEnabled() && !back.isCustomised());
	}

	@Test
	void aGmailJobSettingThatIsNotUsableIsRefusedAndNothingIsSavedOrChanged() {
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.gmailJobsUpdate(null)));
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.gmailJobsUpdate(gmailRequest(true, 15, null))));
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.gmailJobsUpdate(gmailRequest(true, 15, java.util.List.of()))));
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.gmailJobsUpdate(gmailRequest(true, 10, java.util.List.of(10, 15)))), "10 is not a supported interval");
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.gmailJobsUpdate(gmailRequest(true, 5, java.util.List.of(15, 30)))), "the default must be allowed");
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.gmailJobsUpdate(gmailRequest(true, 5, java.util.List.of(5, 5)))), "no repeats");
		verify(settings, never()).saveGmailJobs(any());
		assertEquals(com.wealth.bss.config.GmailJobSettings.defaults(), gmailJobs.current());
	}

	@Test
	void theGmailJobSettingsAreForAnAdminOnlyAndAFailedSaveChangesNothing() {
		doThrow(new IllegalStateException("violates check constraint")).when(settings).saveGmailJobs(any());
		assertThrows(IllegalStateException.class, () -> service.gmailJobsUpdate(gmailRequest(false, 15, java.util.List.of(5, 15, 30, 60))));
		assertTrue(gmailJobs.current().enabled(), "not saved, so not used");

		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireMenu(org.mockito.ArgumentMatchers.anyString());
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(service::gmailJobsGet));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.gmailJobsUpdate(gmailRequest(true, 15, java.util.List.of(5, 15, 30, 60)))));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(service::gmailJobsReset));
		verify(settings, never()).resetGmailJobs();
	}

	private com.wealth.common.model.dto.admin.EvidenceJobSettingsDto evidenceRequest(boolean enabled, int hour, int minute) {
		com.wealth.common.model.dto.admin.EvidenceJobSettingsDto r = new com.wealth.common.model.dto.admin.EvidenceJobSettingsDto();
		r.setEnabled(enabled);
		r.setRunHour(hour);
		r.setRunMinute(minute);
		return r;
	}

	@Test
	void theEvidenceJobStartsAtTheDefaultsAnUpdateIsSavedBeforeItIsUsedAndTheLastRunIsShown() {
		var now = service.evidenceJobGet();
		assertTrue(now.isEnabled() && !now.isCustomised());
		assertEquals(17, now.getRunHour());
		assertEquals(0, now.getRunMinute());
		assertEquals(null, now.getLastRunAt());

		var changed = service.evidenceJobUpdate(evidenceRequest(false, 18, 45));
		verify(settings).saveEvidenceJob(new com.wealth.bss.config.EvidenceJobSettings.Values(false, 18, 45));
		assertTrue(!changed.isEnabled() && changed.isCustomised());
		assertEquals(new com.wealth.bss.config.EvidenceJobSettings.Values(false, 18, 45), evidenceJob.current());

		evidenceJob.finished(java.time.Instant.parse("2026-12-01T11:40:00Z"), "Price history: done. Evidence: 3 stocks.");
		var shown = service.evidenceJobGet();
		assertEquals("2026-12-01T11:40:00Z", shown.getLastRunAt());
		assertEquals("Price history: done. Evidence: 3 stocks.", shown.getLastNote());

		var back = service.evidenceJobReset();
		verify(settings).resetEvidenceJob();
		assertTrue(back.isEnabled() && !back.isCustomised());
	}

	@Test
	void anEvidenceJobTimeOutsideTheHoursAfterTheCloseIsRefusedAndNothingIsSavedOrChanged() {
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.evidenceJobUpdate(null)));
		for (int[] bad : new int[][] { { 15, 59 }, { 9, 0 }, { 0, 0 }, { 24, 0 }, { 17, 60 }, { 17, -1 }, { -1, 30 } }) {
			assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.evidenceJobUpdate(evidenceRequest(true, bad[0], bad[1]))), bad[0] + ":" + bad[1]);
		}
		verify(settings, never()).saveEvidenceJob(any());
		assertEquals(com.wealth.bss.config.EvidenceJobSettings.defaults(), evidenceJob.current());
		service.evidenceJobUpdate(evidenceRequest(true, 16, 0));
		service.evidenceJobUpdate(evidenceRequest(true, 23, 59));
	}

	@Test
	void theEvidenceJobSettingsAreForAnAdminOnlyAndAFailedSaveChangesNothing() {
		doThrow(new IllegalStateException("violates check constraint")).when(settings).saveEvidenceJob(any());
		assertThrows(IllegalStateException.class, () -> service.evidenceJobUpdate(evidenceRequest(false, 17, 0)));
		assertTrue(evidenceJob.current().enabled(), "not saved, so not used");

		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireMenu(org.mockito.ArgumentMatchers.anyString());
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(service::evidenceJobGet));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.evidenceJobUpdate(evidenceRequest(true, 17, 0))));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(service::evidenceJobReset));
		verify(settings, never()).resetEvidenceJob();
	}

	private com.wealth.common.model.dto.admin.InterestJobSettingsDto interestRequest(boolean enabled, int hour, int minute) {
		com.wealth.common.model.dto.admin.InterestJobSettingsDto r = new com.wealth.common.model.dto.admin.InterestJobSettingsDto();
		r.setEnabled(enabled);
		r.setRunHour(hour);
		r.setRunMinute(minute);
		return r;
	}

	@Test
	void theInterestJobStartsAtTwoAnUpdateIsSavedBeforeItIsUsedAndTheLastRunIsShown() {
		var now = service.interestJobGet();
		assertTrue(now.isEnabled() && !now.isCustomised());
		assertEquals(2, now.getRunHour());
		assertEquals(0, now.getRunMinute());
		assertEquals(null, now.getLastRunAt());

		var changed = service.interestJobUpdate(interestRequest(false, 3, 30));
		verify(settings).saveInterestJob(new com.wealth.bss.config.InterestJobSettings.Values(false, 3, 30));
		assertTrue(!changed.isEnabled() && changed.isCustomised());
		assertEquals(new com.wealth.bss.config.InterestJobSettings.Values(false, 3, 30), interestJob.current());

		interestJob.finished(java.time.Instant.parse("2026-12-01T20:30:00Z"), "2 users, 14 rows written.");
		var shown = service.interestJobGet();
		assertEquals("2026-12-01T20:30:00Z", shown.getLastRunAt());
		assertEquals("2 users, 14 rows written.", shown.getLastNote());

		var back = service.interestJobReset();
		verify(settings).resetInterestJob();
		assertTrue(back.isEnabled() && !back.isCustomised());
	}


	private com.wealth.common.model.dto.admin.TaskJobSettingsDto taskRequest(String cron) {
		com.wealth.common.model.dto.admin.TaskJobSettingsDto r = new com.wealth.common.model.dto.admin.TaskJobSettingsDto();
		r.setCron(cron);
		return r;
	}

	@Test
	void theTaskJobCronStartsBlankAnUpdateIsSavedBeforeItIsUsedAndResetGoesBackToBlank() {
		var now = service.taskJobGet();
		assertEquals("", now.getCron());
		assertTrue(!now.isCustomised());

		var changed = service.taskJobUpdate(taskRequest(" 0 */10 * * * * "));
		verify(settings).saveTaskJob(new com.wealth.bss.config.TaskJobSettings.Values("0 */10 * * * *"));
		assertEquals("0 */10 * * * *", changed.getCron());
		assertTrue(changed.isCustomised());
		assertEquals("0 */10 * * * *", service.pickTaskCron("the-service-key").getCron());

		var back = service.taskJobReset();
		verify(settings).resetTaskJob();
		assertTrue(back.getCron().isEmpty() && !back.isCustomised());
	}

	@Test
	void aTaskJobCronThatIsNotACronIsRefusedAndNothingIsSavedOrChanged() {
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.taskJobUpdate(null)));
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.taskJobUpdate(taskRequest(null))));
		for (String bad : new String[] { "every day", "* * *", "0 61 * * * *", "0 */5 * * * * *", "x".repeat(101) }) {
			assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.taskJobUpdate(taskRequest(bad))));
		}
		verify(settings, never()).saveTaskJob(any());
		assertEquals("", taskJob.current().cron());
	}

	@Test
	void theTaskCronIsGivenToAnotherServiceOnlyWithTheSharedKey() {
		assertEquals(BaseError.SERVICE_KEY_REJECTED, codeOf(() -> service.pickTaskCron("wrong")));
		assertEquals(BaseError.SERVICE_KEY_REJECTED, codeOf(() -> service.pickTaskCron(null)));
	}

	private com.wealth.common.model.dto.admin.DatabaseCopyJobSettingsDto databaseCopyRequest(String cron) {
		return databaseCopyRequest(true, cron);
	}

	private com.wealth.common.model.dto.admin.DatabaseCopyJobSettingsDto databaseCopyRequest(boolean enabled, String cron) {
		com.wealth.common.model.dto.admin.DatabaseCopyJobSettingsDto r = new com.wealth.common.model.dto.admin.DatabaseCopyJobSettingsDto();
		r.setEnabled(enabled);
		r.setCron(cron);
		return r;
	}

	@Test
	void theDatabaseCopyJobCronStartsBlankAnUpdateIsSavedBeforeItIsUsedAndResetGoesBackToBlank() {
		var now = service.databaseCopyJobGet();
		assertEquals("", now.getCron());
		assertTrue(now.isEnabled());
		assertTrue(!now.isCustomised());

		var changed = service.databaseCopyJobUpdate(databaseCopyRequest(" 0 7 * * * * "));
		verify(settings).saveDatabaseCopyJob(new com.wealth.bss.config.DatabaseCopyJobSettings.Values(true, "0 7 * * * *"));
		assertEquals("0 7 * * * *", changed.getCron());
		assertTrue(changed.isCustomised());

		var back = service.databaseCopyJobReset();
		verify(settings).resetDatabaseCopyJob();
		assertTrue(back.getCron().isEmpty() && !back.isCustomised());
	}

	@Test
	void theDatabaseCopyJobCanBeTurnedOff() {
		var changed = service.databaseCopyJobUpdate(databaseCopyRequest(false, "0 7 * * * *"));
		verify(settings).saveDatabaseCopyJob(new com.wealth.bss.config.DatabaseCopyJobSettings.Values(false, "0 7 * * * *"));
		assertTrue(!changed.isEnabled());
	}

	@Test
	void aDatabaseCopyJobCronThatIsNotACronIsRefusedAndNothingIsSavedOrChanged() {
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.databaseCopyJobUpdate(null)));
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.databaseCopyJobUpdate(databaseCopyRequest(null))));
		for (String bad : new String[] { "every day", "* * *", "0 61 * * * *", "0 */5 * * * * *", "x".repeat(101) }) {
			assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.databaseCopyJobUpdate(databaseCopyRequest(bad))));
		}
		verify(settings, never()).saveDatabaseCopyJob(any());
		assertEquals("", databaseCopyJob.current().cron());
	}

	@Test
	void anInterestJobTimeThatIsNotATimeOfTheDayIsRefusedAndNothingIsSavedOrChanged() {
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.interestJobUpdate(null)));
		for (int[] bad : new int[][] { { 24, 0 }, { 2, 60 }, { 2, -1 }, { -1, 30 } }) {
			assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.interestJobUpdate(interestRequest(true, bad[0], bad[1]))), bad[0] + ":" + bad[1]);
		}
		verify(settings, never()).saveInterestJob(any());
		assertEquals(com.wealth.bss.config.InterestJobSettings.defaults(), interestJob.current());
		service.interestJobUpdate(interestRequest(true, 0, 0));
		service.interestJobUpdate(interestRequest(true, 23, 59));
	}

	@Test
	void theInterestJobSettingsAreForAnAdminOnlyAndAFailedSaveChangesNothing() {
		doThrow(new IllegalStateException("violates check constraint")).when(settings).saveInterestJob(any());
		assertThrows(IllegalStateException.class, () -> service.interestJobUpdate(interestRequest(false, 2, 0)));
		assertTrue(interestJob.current().enabled(), "not saved, so not used");

		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireMenu(org.mockito.ArgumentMatchers.anyString());
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(service::interestJobGet));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.interestJobUpdate(interestRequest(true, 2, 0))));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(service::interestJobReset));
		verify(settings, never()).resetInterestJob();
	}


	private com.wealth.common.model.dto.admin.ResearchJobSettingsDto researchRequest(boolean enabled, int hours) {
		com.wealth.common.model.dto.admin.ResearchJobSettingsDto r = new com.wealth.common.model.dto.admin.ResearchJobSettingsDto();
		r.setEnabled(enabled);
		r.setIntervalHours(hours);
		return r;
	}

	@Test
	void theNewsResearchRunsEveryThreeHoursAnUpdateIsSavedBeforeItIsUsedAndTheLastRunIsShown() {
		var now = service.researchJobGet();
		assertTrue(now.isEnabled() && !now.isCustomised());
		assertEquals(3, now.getIntervalHours());
		assertEquals(null, now.getLastRunAt());

		var changed = service.researchJobUpdate(researchRequest(false, 6));
		verify(settings).saveResearchJob(new com.wealth.bss.config.ResearchJobSettings.Values(false, 6));
		assertTrue(!changed.isEnabled() && changed.isCustomised());
		assertEquals(new com.wealth.bss.config.ResearchJobSettings.Values(false, 6), researchJob.current());

		researchJob.finished(java.time.Instant.parse("2026-12-01T10:05:00Z"), "6 new headlines stored.");
		var shown = service.researchJobGet();
		assertEquals("2026-12-01T10:05:00Z", shown.getLastRunAt());
		assertEquals("6 new headlines stored.", shown.getLastNote());

		var back = service.researchJobReset();
		verify(settings).resetResearchJob();
		assertTrue(back.isEnabled() && !back.isCustomised());
	}

	@Test
	void aNewsResearchIntervalOutsideOneToTwentyFourHoursIsRefusedAndNothingIsSavedOrChanged() {
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.researchJobUpdate(null)));
		for (int bad : new int[] { 0, -1, 25, 100 }) {
			assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.researchJobUpdate(researchRequest(true, bad))), "hours " + bad);
		}
		verify(settings, never()).saveResearchJob(any());
		assertEquals(com.wealth.bss.config.ResearchJobSettings.defaults(), researchJob.current());
		service.researchJobUpdate(researchRequest(true, 1));
		service.researchJobUpdate(researchRequest(true, 24));
	}

	@Test
	void theNewsResearchSettingsAreForAnAdminOnlyAndAFailedSaveChangesNothing() {
		doThrow(new IllegalStateException("violates check constraint")).when(settings).saveResearchJob(any());
		assertThrows(IllegalStateException.class, () -> service.researchJobUpdate(researchRequest(false, 3)));
		assertTrue(researchJob.current().enabled(), "not saved, so not used");

		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireMenu(org.mockito.ArgumentMatchers.anyString());
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(service::researchJobGet));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.researchJobUpdate(researchRequest(true, 3))));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(service::researchJobReset));
		verify(settings, never()).resetResearchJob();
	}
	@Test
	void theJobSettingsAreForAnAdminOnly() {
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireMenu(org.mockito.ArgumentMatchers.anyString());
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(service::jobsGet));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.jobsUpdate(jobRequest(true, 10, java.util.List.of(1, 5, 10, 15, 30, 60), 3, 30))));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(service::jobsReset));
		verify(settings, never()).saveJobs(any());
		verify(settings, never()).resetJobs();
	}

	@Test
	void everyActionIsForAnAdminOnly() {
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireMenu(org.mockito.ArgumentMatchers.anyString());
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(service::redisGet));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.redisUpdate(request("a.example.com:6379"))));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(service::redisReset));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(service::kafkaGet));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.kafkaUpdate(request("k.example.com:9092"))));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(service::kafkaReset));
		verify(redis, never()).set(anyString(), anyInt(), any(), any());
		verify(kafka, never()).set(anyString(), any(), any());
	}

	private ConnectionRequestDto active(Boolean enabled) {
		ConnectionRequestDto r = new ConnectionRequestDto();
		r.setEnabled(enabled);
		return r;
	}

	@Test
	void theActiveSwitchIsForAnAdminOnly() {
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireMenu(org.mockito.ArgumentMatchers.anyString());
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.redisActive(active(false))));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.kafkaActive(active(false))));
		verify(redis, never()).setEnabled(org.mockito.ArgumentMatchers.anyBoolean());
		verify(kafka, never()).setEnabled(org.mockito.ArgumentMatchers.anyBoolean());
	}

	@Test
	void theActiveSwitchNeedsTrueOrFalse() {
		assertEquals(BaseError.PROVIDER_INVALID, codeOf(() -> service.redisActive(active(null))));
		assertEquals(BaseError.PROVIDER_INVALID, codeOf(() -> service.kafkaActive(null)));
		verify(redis, never()).setEnabled(org.mockito.ArgumentMatchers.anyBoolean());
	}

	@Test
	void switchingRedisOffReportsOffWithoutCheckingTheServer() {
		when(redis.isFirstOn()).thenReturn(false);
		ConnectionDto dto = service.redisActive(active(false));
		verify(redis).setEnabled(false);
		assertEquals("OFF", dto.getStatus());
		assertEquals(false, dto.isEnabled());
		verify(redis, never()).isUp(anyString(), anyInt(), any(), any());
	}

	@Test
	void switchingRedisOnChecksTheServerAgain() {
		when(redis.isUp("redis.example.com", 6379, null, null)).thenReturn(true);
		ConnectionDto dto = service.redisActive(active(true));
		verify(redis).setEnabled(true);
		assertEquals("UP", dto.getStatus());
		assertTrue(dto.isEnabled());
	}

	@Test
	void theSecondRedisHasItsOwnSwitchAndShowsInTheAnswer() {
		when(redis.isSecondConfigured()).thenReturn(true);
		when(redis.secondAddress()).thenReturn("second.example.com:6380");
		when(redis.isSecondOn()).thenReturn(false);
		ConnectionRequestDto request = active(false);
		request.setKey("second");
		ConnectionDto dto = service.redisActive(request);
		verify(redis).setSecondEnabled(false);
		verify(redis, never()).setEnabled(org.mockito.ArgumentMatchers.anyBoolean());
		assertEquals("second.example.com:6380", dto.getSecondUrl());
		assertEquals("OFF", dto.getSecondStatus());
		assertEquals(false, dto.isSecondEnabled());
	}

	private ConnectionRequestDto refreshTime(Integer seconds) {
		ConnectionRequestDto request = new ConnectionRequestDto();
		request.setRefreshSeconds(seconds);
		return request;
	}

	@Test
	void theRefreshTimeIsForAnAdminAndBetweenFiveAndSixtySeconds() {
		when(kafka.refreshSeconds()).thenReturn(30);

		assertEquals(30, service.kafkaRefreshTime(refreshTime(30)).getRefreshSeconds());
		verify(kafka).setRefreshSeconds(30);
		service.kafkaRefreshTime(refreshTime(5));
		service.kafkaRefreshTime(refreshTime(60));
		for (Integer bad : new Integer[] { 4, 61, 0, -1, null }) {
			assertEquals(BaseError.REFRESH_TIME_INVALID, codeOf(() -> service.kafkaRefreshTime(refreshTime(bad))), String.valueOf(bad));
		}
		assertEquals(BaseError.REFRESH_TIME_INVALID, codeOf(() -> service.kafkaRefreshTime(null)));

		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireMenu(org.mockito.ArgumentMatchers.anyString());
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.kafkaRefreshTime(refreshTime(20))));
		verify(kafka, never()).setRefreshSeconds(20);
	}

	@Test
	void switchingKafkaOffReportsOffAndOnReportsTheLiveStatus() {
		when(kafka.isEnabled()).thenReturn(false);
		assertEquals("OFF", service.kafkaActive(active(false)).getStatus());
		verify(kafka).setEnabled(false);
		verify(kafka, never()).isUp(anyString(), any(), any());

		when(kafka.isEnabled()).thenReturn(true);
		when(kafka.current()).thenReturn("k.example.com:9092");
		when(kafka.isConfigured()).thenReturn(true);
		when(kafka.isUp("k.example.com:9092", null, null)).thenReturn(true);
		assertEquals("UP", service.kafkaActive(active(true)).getStatus());
		verify(kafka).setEnabled(true);
	}

	@Test
	void redisShowsTheAddressTheDeployedOneAndTheLiveStatus() {
		when(redis.isUp("redis.example.com", 6379, null, null)).thenReturn(true);
		ConnectionDto dto = service.redisGet();
		assertEquals("redis.example.com:6379", dto.getUrl());
		assertEquals("UP", dto.getStatus());
	}

	@Test
	void redisWithNoUrlConfiguredIsNotConfigured() {
		when(redis.isConfigured()).thenReturn(false);
		assertEquals("NOT_CONFIGURED", service.redisGet().getStatus());
	}

	@Test
	void redisAddressIsSavedOnlyWhenItAnswers() {
		when(redis.isUp("new.example.com", 6380, null, null)).thenReturn(false);
		assertEquals(BaseError.CONNECTION_NOT_UP, codeOf(() -> service.redisUpdate(request("new.example.com:6380"))));
		verify(redis, never()).set(anyString(), anyInt(), any(), any());

		when(redis.isUp("new.example.com", 6380, null, null)).thenReturn(true);
		service.redisUpdate(request(" new.example.com:6380 "));
		verify(redis).set("new.example.com", 6380, null, null);
	}

	@Test
	void badAddressesAreRefusedBeforeAnythingIsCalled() {
		for (String bad : new String[] { null, "", "host", "host:", ":6379", "host:0", "host:70000", "http://host:80", "host:80/path", "bad host:80",
				"169.254.169.254:80", "-x:80", "host:abc" }) {
			assertEquals(BaseError.ENVIRONMENT_ADDRESS_INVALID, codeOf(() -> service.redisUpdate(request(bad))), String.valueOf(bad));
		}
		verify(redis, never()).isUp(anyString(), anyInt(), any(), any());
	}

	@Test
	void credentialsAreOptionalPassedOnAndValidated() {
		ConnectionRequestDto withLogin = request("new.example.com:6380");
		withLogin.setUsername(" alice ");
		withLogin.setPassword("s3cret value");
		when(redis.isUp("new.example.com", 6380, "alice", "s3cret value")).thenReturn(true);
		service.redisUpdate(withLogin);
		verify(redis).set("new.example.com", 6380, "alice", "s3cret value");

		ConnectionRequestDto bad = request("new.example.com:6380");
		bad.setPassword("a" + (char) 7 + "b");
		assertEquals(BaseError.ENVIRONMENT_CREDENTIALS_INVALID, codeOf(() -> service.redisUpdate(bad)));
		bad.setPassword("x".repeat(201));
		assertEquals(BaseError.ENVIRONMENT_CREDENTIALS_INVALID, codeOf(() -> service.redisUpdate(bad)));
		bad.setPassword(null);
		bad.setUsername("u".repeat(101));
		assertEquals(BaseError.ENVIRONMENT_CREDENTIALS_INVALID, codeOf(() -> service.kafkaUpdate(bad)));
	}

	@Test
	void theInfoShowsTheUserAndWhetherAPasswordIsSetNeverThePassword() {
		when(redis.username()).thenReturn("default");
		when(redis.isPasswordSet()).thenReturn(true);
		ConnectionDto dto = service.redisGet();
		assertEquals("default", dto.getUsername());
		org.junit.jupiter.api.Assertions.assertTrue(dto.isPasswordSet());
	}

	@Test
	void redisResetGoesBackToTheDeployedAddress() {
		service.redisReset();
		verify(redis).reset();
	}

	@Test
	void postgresIsForAnAdminOnly() {
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireMenu(org.mockito.ArgumentMatchers.anyString());
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(service::postgresGet));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.postgresUpdate(request("db2.example.com:5432"))));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(service::postgresReset));
		verify(postgres, never()).change(anyString(), anyInt(), any(), any());
	}

	@Test
	void postgresShowsTheAddressUserAndLiveStatusButNeverThePassword() {
		when(postgres.username()).thenReturn("alice");
		when(postgres.isPasswordSet()).thenReturn(true);
		when(postgres.isUp("db.example.com", 5432, null, null)).thenReturn(true);
		ConnectionDto dto = service.postgresGet();
		assertEquals("db.example.com:5432", dto.getUrl());
		assertEquals("alice", dto.getUsername());
		assertTrue(dto.isPasswordSet());
		assertEquals("UP", dto.getStatus());
	}

	@Test
	void postgresIsChangedOnlyWhenTheNewSettingsConnect() {
		ConnectionRequestDto change = request("db2.example.com:5433");
		change.setUsername("bob");
		change.setPassword("pw");
		when(postgres.change("db2.example.com", 5433, "bob", "pw")).thenReturn(false);
		assertEquals(BaseError.CONNECTION_NOT_UP, codeOf(() -> service.postgresUpdate(change)));

		when(postgres.change("db2.example.com", 5433, "bob", "pw")).thenReturn(true);
		service.postgresUpdate(change);
		assertEquals(BaseError.ENVIRONMENT_ADDRESS_INVALID, codeOf(() -> service.postgresUpdate(request("not an address"))));
	}

	@Test
	void redisAndKafkaChangesAreSavedToTheTableBeforeTheyAreUsedAndResetsWriteTheDeployedValue() {
		when(redis.isUp("new.example.com", 6380, null, null)).thenReturn(true);
		service.redisUpdate(request("new.example.com:6380"));
		org.mockito.InOrder order = org.mockito.Mockito.inOrder(settings, redis);
		order.verify(settings).saveRedis("new.example.com:6380", null, null);
		order.verify(redis).set("new.example.com", 6380, null, null);

		service.redisReset();
		verify(settings).resetRedis();
		service.kafkaReset();
		verify(settings).resetKafka();
	}

	@Test
	void aChangeThatFailsTheCheckIsNotSavedToTheTable() {
		when(redis.isUp("dead.example.com", 6379, null, null)).thenReturn(false);
		codeOf(() -> service.redisUpdate(request("dead.example.com:6379")));
		verify(settings, never()).saveRedis(anyString(), any(), any());
	}

	@Test
	void serviceAddressesAreSavedByAnAdminOnlyAndOnlyForTheTwoKnownKeys() {
		ConnectionRequestDto save = request("http://172.27.99.226:8081/");
		save.setKey("bff_to_bss");
		service.addressSave(save);
		verify(settings).saveAddress("bff_to_bss", "http://172.27.99.226:8081");

		ConnectionRequestDto redisKey = request("http://x:1");
		redisKey.setKey("redis");
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.addressSave(redisKey)));
		ConnectionRequestDto bad = request("ftp://x");
		bad.setKey("ui_to_bff");
		assertEquals(BaseError.CONNECTION_ADDRESS_INVALID, codeOf(() -> service.addressSave(bad)));
	}

	@Test
	void aServicePicksItsAddressOnlyWithTheSharedKey() {
		ConnectionRequestDto pick = request("http://localhost:8081");
		pick.setKey("bff_to_bss");
		when(settings.pickAddress("bff_to_bss", "http://localhost:8081")).thenReturn("http://172.27.99.226:8081");

		assertEquals("http://172.27.99.226:8081", service.pickAddress("the-service-key", pick).getUrl());
		assertEquals(BaseError.SERVICE_KEY_REJECTED, codeOf(() -> service.pickAddress("wrong", pick)));
		assertEquals(BaseError.SERVICE_KEY_REJECTED, codeOf(() -> service.pickAddress(null, pick)));
		EnvironmentServiceImple noKey = new EnvironmentServiceImple(context, redis, kafka, postgres, settings, jobs, gmailJobs, evidenceJob, interestJob, researchJob, taskJob, databaseCopyJob, clusters, "", "");
		assertEquals(BaseError.SERVICE_KEY_REJECTED, codeOf(() -> noKey.pickAddress("", pick)));
	}

	@Test
	void postgresResetGoesBackToTheDeployedSettings() {
		service.postgresReset();
		verify(postgres).reset();
	}

	@Test
	void kafkaWithNoServersIsNotConfigured() {
		assertEquals("NOT_CONFIGURED", service.kafkaGet().getStatus());
	}

	@Test
	void kafkaAcceptsAListAndSavesItOnlyWhenABrokerAnswers() {
		when(kafka.isUp("a.example.com:9092,b.example.com:9092", null, null)).thenReturn(false);
		assertEquals(BaseError.CONNECTION_NOT_UP, codeOf(() -> service.kafkaUpdate(request("a.example.com:9092, b.example.com:9092"))));
		verify(kafka, never()).set(anyString(), any(), any());

		when(kafka.isUp("a.example.com:9092,b.example.com:9092", null, null)).thenReturn(true);
		service.kafkaUpdate(request("a.example.com:9092, b.example.com:9092"));
		verify(kafka).set("a.example.com:9092,b.example.com:9092", null, null);
	}

	@Test
	void kafkaListRulesAreEnforced() {
		assertEquals(BaseError.ENVIRONMENT_ADDRESS_INVALID, codeOf(() -> service.kafkaUpdate(request("a:1,,b:2"))));
		assertEquals(BaseError.ENVIRONMENT_ADDRESS_INVALID, codeOf(() -> service.kafkaUpdate(request("a:1,b:2,c:3,d:4,e:5,f:6"))));
		assertEquals(BaseError.ENVIRONMENT_ADDRESS_INVALID, codeOf(() -> service.kafkaUpdate(request("a:1,169.254.1.1:2"))));
		verify(kafka, never()).isUp(anyString(), any(), any());
	}

	// ---- sign-up access code ----

	private ConnectionRequestDto codeRequest(String text) {
		ConnectionRequestDto r = new ConnectionRequestDto();
		r.setPassword(text);
		return r;
	}

	@Test
	void signupCodeIsSavedOnlyWhenItIsLongEnoughAndClean() {
		when(settings.signupState()).thenReturn("saved");
		when(settings.signupCode("deployed-code")).thenReturn("a-long-enough-code");

		ConnectionDto info = service.signupUpdate(codeRequest("a-long-enough-code"));

		verify(settings).saveSignupCode("a-long-enough-code");
		assertEquals("saved", info.getStatus());
		assertTrue(info.isCustomised());
		assertTrue(info.isPasswordSet());
		assertEquals(BaseError.ACCESS_CODE_TOO_SHORT, codeOf(() -> service.signupUpdate(codeRequest("short"))));
		assertEquals(BaseError.ACCESS_CODE_TOO_SHORT, codeOf(() -> service.signupUpdate(codeRequest(null))));
		assertEquals(BaseError.ENVIRONMENT_CREDENTIALS_INVALID, codeOf(() -> service.signupUpdate(codeRequest("has a hidden\u0007char"))));
		verify(settings, never()).saveSignupCode("short");
	}

	@Test
	void signupCanBeClosedAndPutBackToTheDeployedKey() {
		when(settings.signupState()).thenReturn("closed");
		when(settings.signupCode("deployed-code")).thenReturn("");
		ConnectionDto closed = service.signupClose();
		verify(settings).closeSignup();
		assertEquals("closed", closed.getStatus());
		assertTrue(!closed.isPasswordSet());

		when(settings.signupState()).thenReturn("deployed");
		when(settings.signupCode("deployed-code")).thenReturn("deployed-code");
		ConnectionDto reset = service.signupReset();
		verify(settings).resetSignup();
		assertEquals("deployed", reset.getStatus());
		assertTrue(!reset.isCustomised());
		assertTrue(reset.isPasswordSet());
	}

	@Test
	void theStandbyAnswerAlsoShowsTheSecondStandbyWithoutItsPassword() {
		com.wealth.bss.config.DatabaseFailover failover = mock(com.wealth.bss.config.DatabaseFailover.class);
		when(failover.isConfigured()).thenReturn(true);
		when(failover.url()).thenReturn("jdbc:postgresql://first.example:5432/db");
		when(failover.username()).thenReturn("first_user");
		when(failover.isStandbyActive()).thenReturn(true);
		when(failover.isSecondActive()).thenReturn(true);
		when(failover.isStandbyUp()).thenReturn(false);
		when(failover.isSecondConfigured()).thenReturn(true);
		when(failover.url2()).thenReturn("jdbc:postgresql://second.example:20873/db?sslmode=require");
		when(failover.username2()).thenReturn("second_user");
		when(failover.isSecondUp()).thenReturn(true);
		when(failover.isOnFallback()).thenReturn(true);
		when(failover.isServingSecond()).thenReturn(true);
		service.setFailover(failover);
		ConnectionDto dto = service.postgresStandbyGet();
		assertEquals("DOWN", dto.getStatus());
		assertEquals("second.example:20873", dto.getSecondUrl());
		assertEquals("second_user", dto.getSecondUsername());
		assertEquals("UP", dto.getSecondStatus());
		assertTrue(dto.isSecondServing());
		assertEquals(false, dto.isCustomised());
	}

	@Test
	void theStandbyStatusIsCachedAndASlowCheckDoesNotHoldTheScreen() {
		com.wealth.bss.config.DatabaseFailover failover = mock(com.wealth.bss.config.DatabaseFailover.class);
		when(failover.isConfigured()).thenReturn(true);
		when(failover.url()).thenReturn("jdbc:postgresql://cache.example:5432/db");
		when(failover.isStandbyActive()).thenReturn(true);
		when(failover.isStandbyUp()).thenReturn(true);
		service.setFailover(failover);
		assertEquals("UP", service.postgresStandbyGet().getStatus());
		assertEquals("UP", service.postgresStandbyGet().getStatus());
		verify(failover, org.mockito.Mockito.times(1)).isStandbyUp();
	}

	@Test
	void aStandbyCheckThatHangsShowsDownAfterTheFirstWait() {
		com.wealth.bss.config.DatabaseFailover failover = mock(com.wealth.bss.config.DatabaseFailover.class);
		when(failover.isConfigured()).thenReturn(true);
		when(failover.url()).thenReturn("jdbc:postgresql://slow.example:5432/db");
		when(failover.isStandbyActive()).thenReturn(true);
		when(failover.isStandbyUp()).thenAnswer(i -> {
			Thread.sleep(4000);
			return true;
		});
		service.setFailover(failover);
		long start = System.currentTimeMillis();
		assertEquals("DOWN", service.postgresStandbyGet().getStatus());
		assertTrue(System.currentTimeMillis() - start < 3500);
	}

	@Test
	void theSignupCodeIsAdminOnlyAndNeverReturned() {
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireMenu(org.mockito.ArgumentMatchers.anyString());
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.signupGet()));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.signupUpdate(codeRequest("a-long-enough-code"))));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.signupClose()));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.signupReset()));
		verify(settings, never()).saveSignupCode(anyString());
		verify(settings, never()).closeSignup();
		verify(settings, never()).resetSignup();
	}

	private com.wealth.common.model.dto.admin.KafkaClusterRequestDto cluster(String name, String servers, String mechanism, String password) {
		com.wealth.common.model.dto.admin.KafkaClusterRequestDto r = new com.wealth.common.model.dto.admin.KafkaClusterRequestDto();
		r.setName(name);
		r.setServers(servers);
		r.setMechanism(mechanism);
		r.setUsername("default");
		r.setPassword(password);
		return r;
	}

	@Test
	void savingAKafkaClusterChecksItIsUpThenKeepsItAndSavesTheList() {
		org.mockito.Mockito.doReturn(true).when(clusters).isUp(any());
		com.wealth.common.model.dto.admin.KafkaClustersDto out = service.kafkaClusterSave(cluster("ntail", "eu.example.com:9092", "PLAIN", "s3cret"));
		assertEquals("ntail", clusters.find("ntail").orElseThrow().name());
		assertEquals("s3cret", clusters.find("ntail").orElseThrow().password());
		verify(settings).saveKafkaClusters();
		assertEquals("UP", out.getClusters().get(0).getStatus());
		assertTrue(out.getClusters().get(0).isPasswordSet());
		assertEquals(8, out.getPurposes().size());
		assertEquals("main", out.getPurposes().get(0).getCluster());
		assertTrue(out.getPurposes().get(0).isWired());
	}

	@Test
	void aKafkaClusterThatDoesNotAnswerIsNotSavedAndAnEmptyPasswordKeepsTheOldOne() {
		org.mockito.Mockito.doReturn(false).when(clusters).isUp(any());
		assertEquals(BaseError.CONNECTION_NOT_UP, codeOf(() -> service.kafkaClusterSave(cluster("ntail", "eu.example.com:9092", "PLAIN", "s3cret"))));
		assertTrue(clusters.find("ntail").isEmpty());
		verify(settings, never()).saveKafkaClusters();

		org.mockito.Mockito.doReturn(true).when(clusters).isUp(any());
		service.kafkaClusterSave(cluster("ntail", "eu.example.com:9092", "PLAIN", "s3cret"));
		service.kafkaClusterSave(cluster("ntail", "eu2.example.com:9092", "PLAIN", ""));
		assertEquals("s3cret", clusters.find("ntail").orElseThrow().password());
		assertEquals("eu2.example.com:9092", clusters.find("ntail").orElseThrow().servers());
	}

	@Test
	void aKafkaClusterWithABadNameMechanismCertificatePathOrAddressIsRefused() {
		assertEquals(BaseError.KAFKA_CLUSTER_INVALID, codeOf(() -> service.kafkaClusterSave(cluster("Bad Name", "a.example.com:9092", "PLAIN", "p"))));
		assertEquals(BaseError.KAFKA_CLUSTER_INVALID, codeOf(() -> service.kafkaClusterSave(cluster("main", "a.example.com:9092", "PLAIN", "p"))));
		assertEquals(BaseError.KAFKA_CLUSTER_INVALID, codeOf(() -> service.kafkaClusterSave(cluster("ok", "a.example.com:9092", "GSSAPI", "p"))));
		com.wealth.common.model.dto.admin.KafkaClusterRequestDto badPath = cluster("ok", "a.example.com:9092", "PLAIN", "p");
		badPath.setCaPath("../ca.pem");
		assertEquals(BaseError.KAFKA_CLUSTER_INVALID, codeOf(() -> service.kafkaClusterSave(badPath)));
		assertEquals(BaseError.ENVIRONMENT_ADDRESS_INVALID, codeOf(() -> service.kafkaClusterSave(cluster("ok", "not an address", "PLAIN", "p"))));
		assertEquals(BaseError.KAFKA_CLUSTER_INVALID, codeOf(() -> service.kafkaClusterSave(null)));
		verify(settings, never()).saveKafkaClusters();
	}

	@Test
	void atMostFiveExtraKafkaClustersCanBeSaved() {
		org.mockito.Mockito.doReturn(true).when(clusters).isUp(any());
		for (int i = 1; i <= 5; i++) {
			service.kafkaClusterSave(cluster("c" + i, "c" + i + ".example.com:9092", "PLAIN", "p"));
		}
		assertEquals(BaseError.KAFKA_CLUSTER_INVALID, codeOf(() -> service.kafkaClusterSave(cluster("c6", "c6.example.com:9092", "PLAIN", "p"))));
		service.kafkaClusterSave(cluster("c3", "other.example.com:9092", "PLAIN", ""));
		assertEquals(5, clusters.list().size(), "changing one that exists is still allowed");
	}

	@Test
	void aPurposeCanBeSentToASavedClusterAndBackToMainAndUnknownOnesAreRefused() {
		org.mockito.Mockito.doReturn(true).when(clusters).isUp(any());
		service.kafkaClusterSave(cluster("ntail", "eu.example.com:9092", "PLAIN", "p"));
		com.wealth.common.model.dto.admin.KafkaPurposeRequestDto set = new com.wealth.common.model.dto.admin.KafkaPurposeRequestDto();
		set.setPurpose("money-events");
		set.setCluster("ntail");
		assertEquals("ntail", service.kafkaPurposeSet(set).getPurposes().get(0).getCluster());
		set.setCluster("main");
		assertEquals("main", service.kafkaPurposeSet(set).getPurposes().get(0).getCluster());
		set.setCluster("nope");
		assertEquals(BaseError.KAFKA_CLUSTER_NOT_FOUND, codeOf(() -> service.kafkaPurposeSet(set)));
		set.setPurpose("not-a-purpose");
		set.setCluster("ntail");
		assertEquals(BaseError.KAFKA_CLUSTER_INVALID, codeOf(() -> service.kafkaPurposeSet(set)));
	}

	@Test
	void deletingAKafkaClusterSendsItsPurposesBackToMainAndAnUnknownNameIsNotFound() {
		org.mockito.Mockito.doReturn(true).when(clusters).isUp(any());
		service.kafkaClusterSave(cluster("ntail", "eu.example.com:9092", "PLAIN", "p"));
		com.wealth.common.model.dto.admin.KafkaPurposeRequestDto set = new com.wealth.common.model.dto.admin.KafkaPurposeRequestDto();
		set.setPurpose("cmd-uploads");
		set.setCluster("ntail");
		service.kafkaPurposeSet(set);
		com.wealth.common.model.dto.admin.KafkaClusterRequestDto gone = new com.wealth.common.model.dto.admin.KafkaClusterRequestDto();
		gone.setName("ntail");
		service.kafkaClusterDelete(gone);
		assertTrue(clusters.list().isEmpty());
		assertEquals("main", clusters.clusterOf("cmd-uploads"));
		assertEquals(BaseError.KAFKA_CLUSTER_NOT_FOUND, codeOf(() -> service.kafkaClusterDelete(gone)));
	}

	@Test
	void ifTheSaveFailsTheKafkaClusterListGoesBackToWhatItWas() {
		org.mockito.Mockito.doReturn(true).when(clusters).isUp(any());
		service.kafkaClusterSave(cluster("keep", "k.example.com:9092", "PLAIN", "p"));
		doThrow(new IllegalStateException("db down")).when(settings).saveKafkaClusters();
		assertThrows(IllegalStateException.class, () -> service.kafkaClusterSave(cluster("lost", "l.example.com:9092", "PLAIN", "p")));
		assertTrue(clusters.find("lost").isEmpty());
		assertTrue(clusters.find("keep").isPresent());
	}

	@Test
	void theKafkaClusterActionsAreForAnAdminOnly() {
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireMenu(org.mockito.ArgumentMatchers.anyString());
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(service::kafkaClustersGet));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.kafkaClusterSave(cluster("a", "a.example.com:9092", "PLAIN", "p"))));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.kafkaClusterDelete(cluster("a", "a.example.com:9092", "PLAIN", "p"))));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.kafkaPurposeSet(new com.wealth.common.model.dto.admin.KafkaPurposeRequestDto())));
		verify(settings, never()).saveKafkaClusters();
	}

	@Test
	void everySwitchAnAdminChangesIsSavedSoARestartKeepsIt() {
		service.redisActive(active(false));
		service.kafkaActive(active(false));
		service.kafkaRefreshTime(refreshTime(30));

		verify(settings, org.mockito.Mockito.times(3)).saveSwitches();
	}
}
