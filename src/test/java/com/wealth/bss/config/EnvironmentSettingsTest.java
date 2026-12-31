package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import com.wealth.bss.common.model.dao.IfWealthSettingDao;
import com.wealth.bss.common.model.entity.WealthSettingEntity;

class EnvironmentSettingsTest {

	private static final String KEY = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());

	private IfWealthSettingDao dao;
	private SettingsCipher cipher;
	private RedisEndpoint redis;
	private KafkaEndpoint kafka;
	private EnvironmentSettings settings;
	private JobSettings jobs;
	private GmailJobSettings gmailJobs;
	private EvidenceJobSettings evidenceJob;
	private InterestJobSettings interestJob;
	private ResearchJobSettings researchJob;
	private KafkaClusters clusters;

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthSettingDao.class);
		cipher = new SettingsCipher(KEY);
		redis = mock(RedisEndpoint.class);
		kafka = mock(KafkaEndpoint.class);
		jobs = new JobSettings();
		gmailJobs = new GmailJobSettings();
		evidenceJob = new EvidenceJobSettings();
		interestJob = new InterestJobSettings();
		researchJob = new ResearchJobSettings();
		clusters = new KafkaClusters(kafka);
		settings = new EnvironmentSettings(dao, cipher, redis, kafka, jobs, gmailJobs, evidenceJob, interestJob, researchJob, new DatabaseCopyJobSettings(), new DiscoveryJobSettings(), clusters);
		when(redis.defaultAddress()).thenReturn("redis.example.com:6379");
		when(redis.current()).thenReturn("redis.example.com:6379");
		when(kafka.defaultServers()).thenReturn("");
	}

	private WealthSettingEntity row(String key, String value, String username, String passwordEnc) {
		WealthSettingEntity e = new WealthSettingEntity();
		e.setSettingKey(key);
		e.setSettingValue(value);
		e.setUsername(username);
		e.setPasswordEnc(passwordEnc);
		return e;
	}

	private static final String SAVED_SWITCHES = "{\"redis1\":false,\"redis2\":true,\"kafka\":false,\"kafkaRefreshSeconds\":30,\"standby1\":true,\"standby2\":false}";

	@Test
	void beforeThePortOpensOnlyTheRedisSettingsAreAppliedAndNotAgainAtBoot() {
		when(redis.isSecondConfigured()).thenReturn(true);
		when(dao.findAll()).thenReturn(List.of(row("redis", "other.example.com:6380", "alice", cipher.encrypt("pw")), row("kafka", "b1:9092", null, null), row("env_switches", SAVED_SWITCHES, null, null)));

		settings.afterSingletonsInstantiated();

		verify(redis).set("other.example.com", 6380, "alice", "pw");
		verify(redis).setEnabled(false);
		verify(redis).setSecondEnabled(true);
		verify(kafka, never()).setEnabled(anyBoolean());
		verify(kafka, never()).set(any(), any(), any());

		settings.pickAtBoot();

		verify(redis, times(1)).set(any(), anyInt(), any(), any());
		verify(redis, times(1)).setEnabled(anyBoolean());
		verify(redis, times(1)).setSecondEnabled(anyBoolean());
		verify(kafka).setEnabled(false);
		verify(kafka).set("b1:9092", null, null);
	}

	@Test
	void beforeThePortOpensAMissingSwitchesRowChangesNothingAndIsCreatedAtBoot() {
		when(dao.findAll()).thenReturn(List.of(row("redis", "redis.example.com:6379", null, null)));

		settings.afterSingletonsInstantiated();

		verify(redis, never()).setEnabled(anyBoolean());
		verify(dao, never()).insertIfMissing(argThat(e -> "env_switches".equals(e.getSettingKey())));

		settings.pickAtBoot();

		verify(dao).insertIfMissing(argThat(e -> "env_switches".equals(e.getSettingKey())));
	}

	@Test
	void aTableThatCannotBeReadBeforeThePortOpensIsReadAgainAtBoot() {
		when(dao.findAll()).thenThrow(new IllegalStateException("no connection")).thenReturn(List.of(row("redis", "other.example.com:6380", null, null), row("env_switches", SAVED_SWITCHES, null, null)));

		settings.afterSingletonsInstantiated();

		verify(redis, never()).set(any(), anyInt(), any(), any());
		verify(redis, never()).setEnabled(anyBoolean());

		settings.pickAtBoot();

		verify(redis).set("other.example.com", 6380, null, null);
		verify(redis).setEnabled(false);
	}

	// The web server opens its port in a lifecycle start, as this bean starts: the Redis switch must already be done by then.
	@Test
	void springAppliesTheRedisSwitchBeforeAnythingIsStarted() {
		List<String> order = new ArrayList<>();
		doAnswer(call -> order.add("redis switch")).when(redis).setEnabled(false);
		when(dao.findAll()).thenReturn(List.of(row("env_switches", SAVED_SWITCHES, null, null)));
		SmartLifecycle server = new SmartLifecycle() {
			private boolean running;

			@Override
			public void start() {
				order.add("server start");
				running = true;
			}

			@Override
			public void stop() {
				running = false;
			}

			@Override
			public boolean isRunning() {
				return running;
			}
		};
		try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
			context.registerBean("server", SmartLifecycle.class, () -> server);
			context.registerBean(EnvironmentSettings.class, () -> settings);
			context.refresh();
			assertEquals(List.of("redis switch", "server start"), order);
		}
	}

	@Test
	void atBootTheTableWinsAndIsHeldInMemory() {
		when(dao.findAll()).thenReturn(List.of(row("redis", "other.example.com:6380", "alice", cipher.encrypt("pw")), row("kafka", "b1:9092,b2:9092", null, null)));

		settings.pickAtBoot();

		verify(redis).set("other.example.com", 6380, "alice", "pw");
		verify(kafka).set("b1:9092,b2:9092", null, null);
	}

	@Test
	void atBootAMissingRowIsCreatedFromTheDeployedSettingBySystem() {
		when(dao.findAll()).thenReturn(List.of());

		settings.pickAtBoot();

		verify(dao).insertIfMissing(argThat(e -> "redis".equals(e.getSettingKey()) && "redis.example.com:6379".equals(e.getSettingValue()) && "cron".equals(e.getActor())));
		verify(dao).insertIfMissing(argThat(e -> "kafka".equals(e.getSettingKey()) && " ".equals(e.getSettingValue())));
		verify(redis, never()).set(any(), anyInt(), any(), any());
	}

	@Test
	void atBootASavedRowThatMatchesWhatIsRunningChangesNothing() {
		when(dao.findAll()).thenReturn(List.of(row("redis", "redis.example.com:6379", null, null), row("kafka", " ", null, null)));
		settings.pickAtBoot();
		verify(redis, never()).set(any(), anyInt(), any(), any());
		verify(kafka, never()).set(any(), any(), any());
	}

	private static final String SAVED_JOBS = "{\"enabled\":false,\"defaultMinutes\":5,\"minutes\":[5,15],\"holidayRuns\":4,\"holidayMinutes\":45,\"customised\":true}";

	@Test
	void atBootTheSavedJobSettingsAreUsedAndAMissingRowIsCreatedFromTheDefaults() {
		when(dao.findAll()).thenReturn(List.of(row("job_broker_fetch", SAVED_JOBS, null, null)));
		settings.pickAtBoot();
		assertEquals(new JobSettings.Values(false, 5, List.of(5, 15), 4, 45), jobs.current());
		verify(dao, never()).insertIfMissing(argThat(e -> "job_broker_fetch".equals(e.getSettingKey())));

		JobSettings fresh = new JobSettings();
		EnvironmentSettings second = new EnvironmentSettings(dao, cipher, redis, kafka, fresh, new GmailJobSettings(), new EvidenceJobSettings(), new InterestJobSettings(), new ResearchJobSettings(), new DatabaseCopyJobSettings(), new DiscoveryJobSettings(), new KafkaClusters(kafka));
		when(dao.findAll()).thenReturn(List.of());
		second.pickAtBoot();
		assertEquals(JobSettings.defaults(), fresh.current());
		verify(dao).insertIfMissing(argThat(e -> "job_broker_fetch".equals(e.getSettingKey()) && e.getSettingValue().contains("\"minutes\":[1,5,10,15,30,60]") && "cron".equals(e.getActor())));
	}

	@Test
	void aSavedJobRowThatIsNotValidKeepsTheDefaultsAndNeverStopsTheOtherSettings() {
		when(dao.findAll()).thenReturn(List.of(row("redis", "other.example.com:6380", null, null), row("job_broker_fetch", "{\"enabled\":true,\"defaultMinutes\":7,\"minutes\":[7],\"holidayRuns\":3,\"holidayMinutes\":30}", null, null)));
		settings.pickAtBoot();
		assertEquals(JobSettings.defaults(), jobs.current());
		verify(redis).set("other.example.com", 6380, null, null);

		when(dao.findAll()).thenReturn(List.of(row("job_broker_fetch", "not json", null, null)));
		settings.pickAtBoot();
		assertEquals(JobSettings.defaults(), jobs.current());
	}

	@Test
	void beforeTheMigrationTheJobRowCannotBeCreatedAndBootStillWorks() {
		when(dao.findAll()).thenReturn(List.of(row("redis", "other.example.com:6380", null, null)));
		doThrow(new IllegalStateException("violates check constraint")).when(dao).insertIfMissing(argThat(e -> "job_broker_fetch".equals(e.getSettingKey())));
		settings.pickAtBoot();
		verify(redis).set("other.example.com", 6380, null, null);
		assertEquals(JobSettings.defaults(), jobs.current());
	}

	private static final String SAVED_GMAIL_JOBS = "{\"enabled\":false,\"defaultMinutes\":30,\"minutes\":[30,60],\"customised\":true}";

	@Test
	void atBootTheSavedGmailJobSettingsAreUsedAnAbsentRowIsCreatedAndABadOneKeepsTheDefaults() {
		when(dao.findAll()).thenReturn(List.of(row("job_gmail_fetch", SAVED_GMAIL_JOBS, null, null)));
		settings.pickAtBoot();
		assertEquals(new GmailJobSettings.Values(false, 30, List.of(30, 60)), gmailJobs.current());
		verify(dao, never()).insertIfMissing(argThat(e -> "job_gmail_fetch".equals(e.getSettingKey())));

		GmailJobSettings fresh = new GmailJobSettings();
		EnvironmentSettings second = new EnvironmentSettings(dao, cipher, redis, kafka, new JobSettings(), fresh, new EvidenceJobSettings(), new InterestJobSettings(), new ResearchJobSettings(), new DatabaseCopyJobSettings(), new DiscoveryJobSettings(), new KafkaClusters(kafka));
		when(dao.findAll()).thenReturn(List.of());
		second.pickAtBoot();
		assertEquals(GmailJobSettings.defaults(), fresh.current());
		verify(dao).insertIfMissing(argThat(e -> "job_gmail_fetch".equals(e.getSettingKey()) && e.getSettingValue().contains("\"minutes\":[5,15,30,60]") && "cron".equals(e.getActor())));

		GmailJobSettings bad = new GmailJobSettings();
		EnvironmentSettings third = new EnvironmentSettings(dao, cipher, redis, kafka, new JobSettings(), bad, new EvidenceJobSettings(), new InterestJobSettings(), new ResearchJobSettings(), new DatabaseCopyJobSettings(), new DiscoveryJobSettings(), new KafkaClusters(kafka));
		when(dao.findAll()).thenReturn(List.of(row("job_gmail_fetch", "{\"enabled\":true,\"defaultMinutes\":10,\"minutes\":[10],\"customised\":false}", null, null)));
		third.pickAtBoot();
		assertEquals(GmailJobSettings.defaults(), bad.current());
	}

	@Test
	void beforeTheGmailMigrationTheRowCannotBeCreatedAndTheAngelOneSettingsStillLoad() {
		when(dao.findAll()).thenReturn(List.of(row("job_broker_fetch", SAVED_JOBS, null, null)));
		doThrow(new IllegalStateException("violates check constraint")).when(dao).insertIfMissing(argThat(e -> "job_gmail_fetch".equals(e.getSettingKey())));
		settings.pickAtBoot();
		assertEquals(new JobSettings.Values(false, 5, List.of(5, 15), 4, 45), jobs.current());
		assertEquals(GmailJobSettings.defaults(), gmailJobs.current());
	}

	@Test
	void savingAndResettingTheGmailJobSettingsWritesTheRowAsJson() {
		settings.saveGmailJobs(new GmailJobSettings.Values(false, 30, List.of(30, 60)));
		verify(dao).upsert(argThat(e -> "job_gmail_fetch".equals(e.getSettingKey()) && e.getSettingValue().contains("\"enabled\":false") && e.getSettingValue().contains("\"minutes\":[30,60]")
				&& e.getUsername() == null && e.getPasswordEnc() == null));
		settings.resetGmailJobs();
		verify(dao).upsert(argThat(e -> "job_gmail_fetch".equals(e.getSettingKey()) && e.getSettingValue().contains("\"enabled\":true") && e.getSettingValue().contains("\"defaultMinutes\":15")));
	}

	private static final String SAVED_EVIDENCE = "{\"enabled\":false,\"runHour\":18,\"runMinute\":30,\"customised\":true,\"lastRunAt\":null,\"lastNote\":null}";

	@Test
	void atBootTheSavedEvidenceJobSettingsAreUsedAnAbsentRowIsCreatedAndABadOneKeepsTheDefaults() {
		when(dao.findAll()).thenReturn(List.of(row("job_evidence", SAVED_EVIDENCE, null, null)));
		settings.pickAtBoot();
		assertEquals(new EvidenceJobSettings.Values(false, 18, 30), evidenceJob.current());
		verify(dao, never()).insertIfMissing(argThat(e -> "job_evidence".equals(e.getSettingKey())));

		EvidenceJobSettings fresh = new EvidenceJobSettings();
		EnvironmentSettings second = new EnvironmentSettings(dao, cipher, redis, kafka, new JobSettings(), new GmailJobSettings(), fresh, new InterestJobSettings(), new ResearchJobSettings(), new DatabaseCopyJobSettings(), new DiscoveryJobSettings(), new KafkaClusters(kafka));
		when(dao.findAll()).thenReturn(List.of());
		second.pickAtBoot();
		assertEquals(EvidenceJobSettings.defaults(), fresh.current());
		verify(dao).insertIfMissing(argThat(e -> "job_evidence".equals(e.getSettingKey()) && e.getSettingValue().contains("\"runHour\":17") && "cron".equals(e.getActor())));

		EvidenceJobSettings bad = new EvidenceJobSettings();
		EnvironmentSettings third = new EnvironmentSettings(dao, cipher, redis, kafka, new JobSettings(), new GmailJobSettings(), bad, new InterestJobSettings(), new ResearchJobSettings(), new DatabaseCopyJobSettings(), new DiscoveryJobSettings(), new KafkaClusters(kafka));
		when(dao.findAll()).thenReturn(List.of(row("job_evidence", "{\"enabled\":true,\"runHour\":9,\"runMinute\":0}", null, null)));
		third.pickAtBoot();
		assertEquals(EvidenceJobSettings.defaults(), bad.current(), "9:00 is before the market closes");
	}

	@Test
	void beforeTheEvidenceMigrationTheRowCannotBeCreatedAndTheOtherJobSettingsStillLoad() {
		when(dao.findAll()).thenReturn(List.of(row("job_broker_fetch", SAVED_JOBS, null, null)));
		doThrow(new IllegalStateException("violates check constraint")).when(dao).insertIfMissing(argThat(e -> "job_evidence".equals(e.getSettingKey())));
		settings.pickAtBoot();
		assertEquals(new JobSettings.Values(false, 5, List.of(5, 15), 4, 45), jobs.current());
		assertEquals(EvidenceJobSettings.defaults(), evidenceJob.current());
	}

	@Test
	void savingAndResettingTheEvidenceJobSettingsWritesTheRowAsJson() {
		settings.saveEvidenceJob(new EvidenceJobSettings.Values(false, 19, 5));
		verify(dao).upsert(argThat(e -> "job_evidence".equals(e.getSettingKey()) && e.getSettingValue().contains("\"enabled\":false") && e.getSettingValue().contains("\"runHour\":19")
				&& e.getUsername() == null && e.getPasswordEnc() == null));
		settings.resetEvidenceJob();
		verify(dao).upsert(argThat(e -> "job_evidence".equals(e.getSettingKey()) && e.getSettingValue().contains("\"enabled\":true") && e.getSettingValue().contains("\"runHour\":17")));
	}

	@Test
	void atBootTheSavedInterestJobSettingsAreUsedAnAbsentRowIsCreatedAndABadOneKeepsTheDefaults() {
		when(dao.findAll()).thenReturn(List.of(row("job_interest", "{\"enabled\":false,\"runHour\":3,\"runMinute\":15}", null, null)));
		settings.pickAtBoot();
		assertEquals(new InterestJobSettings.Values(false, 3, 15), interestJob.current());
		verify(dao, never()).insertIfMissing(argThat(e -> "job_interest".equals(e.getSettingKey())));

		InterestJobSettings fresh = new InterestJobSettings();
		EnvironmentSettings second = new EnvironmentSettings(dao, cipher, redis, kafka, new JobSettings(), new GmailJobSettings(), new EvidenceJobSettings(), fresh, new ResearchJobSettings(), new DatabaseCopyJobSettings(), new DiscoveryJobSettings(), new KafkaClusters(kafka));
		when(dao.findAll()).thenReturn(List.of());
		second.pickAtBoot();
		assertEquals(InterestJobSettings.defaults(), fresh.current());
		verify(dao).insertIfMissing(argThat(e -> "job_interest".equals(e.getSettingKey()) && e.getSettingValue().contains("\"runHour\":2") && "cron".equals(e.getActor())));

		InterestJobSettings bad = new InterestJobSettings();
		EnvironmentSettings third = new EnvironmentSettings(dao, cipher, redis, kafka, new JobSettings(), new GmailJobSettings(), new EvidenceJobSettings(), bad, new ResearchJobSettings(), new DatabaseCopyJobSettings(), new DiscoveryJobSettings(), new KafkaClusters(kafka));
		when(dao.findAll()).thenReturn(List.of(row("job_interest", "{\"enabled\":true,\"runHour\":24,\"runMinute\":0}", null, null)));
		third.pickAtBoot();
		assertEquals(InterestJobSettings.defaults(), bad.current(), "24:00 is not a time of day");
	}

	@Test
	void savingAndResettingTheInterestJobSettingsWritesTheRowAsJson() {
		settings.saveInterestJob(new InterestJobSettings.Values(false, 4, 5));
		verify(dao).upsert(argThat(e -> "job_interest".equals(e.getSettingKey()) && e.getSettingValue().contains("\"enabled\":false") && e.getSettingValue().contains("\"runHour\":4")
				&& e.getUsername() == null && e.getPasswordEnc() == null));
		settings.resetInterestJob();
		verify(dao).upsert(argThat(e -> "job_interest".equals(e.getSettingKey()) && e.getSettingValue().contains("\"enabled\":true") && e.getSettingValue().contains("\"runHour\":2")));
	}

	@Test
	void atBootTheSavedNewsResearchSettingsAreUsedAnAbsentRowIsCreatedFromTheTableDefaultsAndABadOneKeepsTheDefaults() {
		when(dao.findAll()).thenReturn(List.of(row("job_research", "{\"enabled\":false,\"intervalHours\":6}", null, null)));
		settings.pickAtBoot();
		assertEquals(new ResearchJobSettings.Values(false, 6), researchJob.current());
		verify(dao, never()).insertIfMissing(argThat(e -> "job_research".equals(e.getSettingKey())));

		ResearchJobSettings fresh = new ResearchJobSettings();
		EnvironmentSettings second = new EnvironmentSettings(dao, cipher, redis, kafka, new JobSettings(), new GmailJobSettings(), new EvidenceJobSettings(), new InterestJobSettings(), fresh, new DatabaseCopyJobSettings(), new DiscoveryJobSettings(), new KafkaClusters(kafka));
		when(dao.findAll()).thenReturn(List.of());
		second.pickAtBoot();
		assertEquals(ResearchJobSettings.defaults(), fresh.current());
		verify(dao).insertIfMissing(argThat(e -> "job_research".equals(e.getSettingKey()) && e.getSettingValue().contains("\"intervalHours\":3") && "cron".equals(e.getActor())));

		ResearchJobSettings bad = new ResearchJobSettings();
		EnvironmentSettings third = new EnvironmentSettings(dao, cipher, redis, kafka, new JobSettings(), new GmailJobSettings(), new EvidenceJobSettings(), new InterestJobSettings(), bad, new DatabaseCopyJobSettings(), new DiscoveryJobSettings(), new KafkaClusters(kafka));
		when(dao.findAll()).thenReturn(List.of(row("job_research", "{\"enabled\":true,\"intervalHours\":0}", null, null)));
		third.pickAtBoot();
		assertEquals(ResearchJobSettings.defaults(), bad.current(), "0 hours is not an interval");
	}

	@Test
	void savingAndResettingTheNewsResearchSettingsWritesTheRowAsJson() {
		settings.saveResearchJob(new ResearchJobSettings.Values(false, 12));
		verify(dao).upsert(argThat(e -> "job_research".equals(e.getSettingKey()) && e.getSettingValue().contains("\"enabled\":false") && e.getSettingValue().contains("\"intervalHours\":12")
				&& e.getUsername() == null && e.getPasswordEnc() == null));
		settings.resetResearchJob();
		verify(dao).upsert(argThat(e -> "job_research".equals(e.getSettingKey()) && e.getSettingValue().contains("\"enabled\":true") && e.getSettingValue().contains("\"intervalHours\":3")));
	}
	@Test
	void savingAndResettingTheJobSettingsWritesTheRowAsJson() {
		settings.saveJobs(new JobSettings.Values(false, 15, List.of(15, 30), 3, 60));
		verify(dao).upsert(argThat(e -> "job_broker_fetch".equals(e.getSettingKey()) && e.getSettingValue().contains("\"enabled\":false") && e.getSettingValue().contains("\"minutes\":[15,30]")
				&& e.getUsername() == null && e.getPasswordEnc() == null));
		settings.resetJobs();
		verify(dao).upsert(argThat(e -> "job_broker_fetch".equals(e.getSettingKey()) && e.getSettingValue().contains("\"enabled\":true") && e.getSettingValue().contains("\"defaultMinutes\":10")));
	}

	@Test
	void ifTheTableCannotBeReadTheDeployedSettingsStayAndBootContinues() {
		doThrow(new IllegalStateException("table missing")).when(dao).findAll();
		settings.pickAtBoot();
		verify(redis, never()).set(any(), anyInt(), any(), any());
	}

	@Test
	void aSavedPasswordIsEncryptedAndAnEmptyOneKeepsTheStoredOne() {
		String firstCipher = cipher.encrypt("first");
		when(dao.findAll()).thenReturn(List.of(row("redis", "old:6379", "bob", firstCipher)));

		settings.saveRedis("new.example.com:6380", null, null);

		verify(dao).upsert(argThat(e -> "new.example.com:6380".equals(e.getSettingValue()) && "bob".equals(e.getUsername()) && firstCipher.equals(e.getPasswordEnc())));

		settings.saveRedis("new.example.com:6380", "carol", "second");

		verify(dao).upsert(argThat(e -> "carol".equals(e.getUsername()) && e.getPasswordEnc() != null && !"second".equals(e.getPasswordEnc())
				&& "second".equals(cipher.decrypt(e.getPasswordEnc()))));
	}

	@Test
	void aResetWritesTheDeployedValueWithNoLoginOfItsOwn() {
		settings.resetRedis();
		verify(dao).upsert(argThat(e -> "redis".equals(e.getSettingKey()) && "redis.example.com:6379".equals(e.getSettingValue()) && e.getUsername() == null
				&& e.getPasswordEnc() == null));
	}

	@Test
	void serviceAddressesArePickedFromTheTableOrSeededWithTheDeployedOne() {
		when(dao.insertIfMissing(argThat(e -> e != null && "bff_to_bss".equals(e.getSettingKey())))).thenReturn(row("bff_to_bss", "http://172.27.99.226:8081", null, null));
		assertEquals("http://172.27.99.226:8081", settings.pickAddress("bff_to_bss", "http://localhost:8081"));

		when(dao.insertIfMissing(argThat(e -> e != null && "ui_to_bff".equals(e.getSettingKey())))).thenReturn(null);
		assertEquals("http://localhost:8080", settings.pickAddress("ui_to_bff", "http://localhost:8080"));
	}

	@Test
	void aSavedSignupCodeIsStoredEncryptedAndReadBack() {
		settings.saveSignupCode("a-long-enough-code");
		verify(dao).upsert(argThat(e -> "signup_code".equals(e.getSettingKey()) && "saved".equals(e.getSettingValue()) && e.getPasswordEnc() != null
				&& !e.getPasswordEnc().contains("a-long-enough-code")));

		String stored = cipher.encrypt("a-long-enough-code");
		when(dao.findAll()).thenReturn(List.of(row("signup_code", "saved", null, stored)));
		assertEquals("a-long-enough-code", settings.signupCode("deployed"));
		assertEquals("saved", settings.signupState());
	}

	@Test
	void signupFallsBackToTheDeployedKeyUnlessClosed() {
		when(dao.findAll()).thenReturn(List.of());
		assertEquals("deployed-key", settings.signupCode("deployed-key"));
		assertEquals("", settings.signupCode(null));
		assertEquals("deployed", settings.signupState());

		when(dao.findAll()).thenReturn(List.of(row("signup_code", "deployed", null, null)));
		assertEquals("deployed-key", settings.signupCode("deployed-key"));

		when(dao.findAll()).thenReturn(List.of(row("signup_code", "closed", null, null)));
		assertEquals("", settings.signupCode("deployed-key"));
		assertEquals("closed", settings.signupState());
	}

	@Test
	void signupIsClosedWhenTheSavedCodeCannotBeReadOrTheTableFails() {
		SettingsCipher otherKey = new SettingsCipher(Base64.getEncoder().encodeToString("ffffffffffffffffffffffffffffffff".getBytes()));
		when(dao.findAll()).thenReturn(List.of(row("signup_code", "saved", null, otherKey.encrypt("a-long-enough-code"))));
		assertEquals("", settings.signupCode("deployed-key"));

		when(dao.findAll()).thenThrow(new IllegalStateException("db down"));
		assertEquals("", settings.signupCode("deployed-key"));
	}

	@Test
	void closingOrResettingSignupKeepsNoCode() {
		settings.closeSignup();
		verify(dao).upsert(argThat(e -> "signup_code".equals(e.getSettingKey()) && "closed".equals(e.getSettingValue()) && e.getPasswordEnc() == null));
		settings.resetSignup();
		verify(dao).upsert(argThat(e -> "signup_code".equals(e.getSettingKey()) && "deployed".equals(e.getSettingValue()) && e.getPasswordEnc() == null));
	}

	@Test
	void theKafkaClustersAreSavedAsOneJsonRowWithEncryptedPasswordsAndPickedBackAtBoot() {
		clusters.put(new KafkaClusters.Cluster("ntail", "eu.example.com:9092", "PLAIN", "default", "s3cret", "", true));
		clusters.choose("money-events", "ntail");
		settings.saveKafkaClusters();
		String[] json = new String[1];
		verify(dao).upsert(argThat(e -> {
			json[0] = e.getSettingValue();
			return "kafka_clusters".equals(e.getSettingKey()) && e.getUsername() == null && e.getPasswordEnc() == null;
		}));
		assertFalse(json[0].contains("s3cret"), "the password is stored encrypted");
		assertTrue(json[0].contains("\"mechanism\":\"PLAIN\""));

		KafkaClusters fresh = new KafkaClusters(kafka);
		EnvironmentSettings second = new EnvironmentSettings(dao, cipher, redis, kafka, new JobSettings(), new GmailJobSettings(), new EvidenceJobSettings(), new InterestJobSettings(),
				new ResearchJobSettings(), new DatabaseCopyJobSettings(), new DiscoveryJobSettings(), fresh);
		when(dao.findAll()).thenReturn(List.of(row("kafka_clusters", json[0], null, null)));
		second.pickAtBoot();
		assertEquals("s3cret", fresh.find("ntail").orElseThrow().password());
		assertEquals("ntail", fresh.clusterOf("money-events"));
	}

	@Test
	void atBootAnAbsentKafkaClustersRowIsCreatedEmptyAndABadOneLeavesOnlyTheDeployedKafka() {
		when(dao.findAll()).thenReturn(List.of());
		settings.pickAtBoot();
		verify(dao).insertIfMissing(argThat(e -> "kafka_clusters".equals(e.getSettingKey()) && e.getSettingValue().contains("\"clusters\":[]") && "cron".equals(e.getActor())));
		assertTrue(clusters.list().isEmpty());

		String saved = "{\"clusters\":[{\"name\":\"odd\",\"servers\":\"a.example.com:9092\",\"mechanism\":\"GSSAPI\",\"username\":\"u\",\"enabled\":true},"
				+ "{\"name\":\"ok\",\"servers\":\"b.example.com:9092\",\"mechanism\":\"SCRAM-SHA-512\",\"username\":\"u\",\"enabled\":true}],\"purposes\":{\"money-events\":\"gone\",\"cmd-uploads\":\"ok\"}}";
		when(dao.findAll()).thenReturn(List.of(row("kafka_clusters", saved, null, null)));
		settings.pickAtBoot();
		assertEquals(1, clusters.list().size(), "an unknown login type is dropped");
		assertEquals("main", clusters.clusterOf("money-events"), "a choice naming an unknown cluster is dropped");
		assertEquals("ok", clusters.clusterOf("cmd-uploads"));

		KafkaClusters untouched = new KafkaClusters(kafka);
		EnvironmentSettings third = new EnvironmentSettings(dao, cipher, redis, kafka, new JobSettings(), new GmailJobSettings(), new EvidenceJobSettings(), new InterestJobSettings(),
				new ResearchJobSettings(), new DatabaseCopyJobSettings(), new DiscoveryJobSettings(), untouched);
		when(dao.findAll()).thenReturn(List.of(row("kafka_clusters", "not json", null, null)));
		third.pickAtBoot();
		assertTrue(untouched.list().isEmpty());
	}

	private DatabaseFailover withFailover() throws Exception {
		DatabaseFailover failover = mock(DatabaseFailover.class);
		java.lang.reflect.Field field = EnvironmentSettings.class.getDeclaredField("failover");
		field.setAccessible(true);
		field.set(settings, failover);
		return failover;
	}

	@Test
	void atBootTheSavedSwitchesAreAppliedSoARestartDoesNotForgetThem() throws Exception {
		DatabaseFailover failover = withFailover();
		when(redis.isSecondConfigured()).thenReturn(true);
		when(dao.findAll()).thenReturn(List.of(row("env_switches", "{\"redis1\":false,\"redis2\":true,\"kafka\":false,\"kafkaRefreshSeconds\":30,\"standby1\":true,\"standby2\":false}", null, null)));

		settings.pickAtBoot();

		verify(redis).setEnabled(false);
		verify(redis).setSecondEnabled(true);
		verify(kafka).setEnabled(false);
		verify(kafka).setRefreshSeconds(30);
		verify(failover).setStandbyActive(true);
		verify(failover).setSecondActive(false);
	}

	@Test
	void atBootAMissingSwitchesRowIsCreatedAllOnAndARefreshTimeOutOfRangeIsIgnored() throws Exception {
		when(redis.isFirstOn()).thenReturn(true);
		when(kafka.isEnabled()).thenReturn(true);
		when(kafka.refreshSeconds()).thenReturn(10);
		when(dao.findAll()).thenReturn(List.of());

		settings.pickAtBoot();

		verify(dao).insertIfMissing(argThat(e -> "env_switches".equals(e.getSettingKey()) && e.getSettingValue().contains("\"redis1\":true") && e.getSettingValue().contains("\"kafka\":true")));

		when(dao.findAll()).thenReturn(List.of(row("env_switches", "{\"kafkaRefreshSeconds\":999}", null, null)));
		settings.pickAtBoot();
		verify(kafka, never()).setRefreshSeconds(anyInt());
	}

	@Test
	void changingASwitchSavesAllTheSwitchesAsOneJsonRow() throws Exception {
		DatabaseFailover failover = withFailover();
		when(redis.isFirstOn()).thenReturn(false);
		when(redis.isSecondConfigured()).thenReturn(false);
		when(kafka.isEnabled()).thenReturn(true);
		when(kafka.refreshSeconds()).thenReturn(20);
		when(failover.isStandbyActive()).thenReturn(true);
		when(failover.isSecondActive()).thenReturn(false);

		settings.saveSwitches();

		verify(dao).upsert(argThat(e -> "env_switches".equals(e.getSettingKey()) && e.getSettingValue().equals(
				"{\"redis1\":false,\"redis2\":true,\"kafka\":true,\"kafkaRefreshSeconds\":20,\"standby1\":true,\"standby2\":false}")));
	}

	@Test
	void beforeTheMigrationASwitchCannotBeSavedButTheSwitchStillWorksAndBootStillLoads() {
		when(dao.upsert(any())).thenThrow(new IllegalStateException("violates check constraint"));
		settings.saveSwitches();

		doThrow(new IllegalStateException("violates check constraint")).when(dao).insertIfMissing(argThat(e -> "env_switches".equals(e.getSettingKey())));
		when(dao.findAll()).thenReturn(List.of(row("kafka", "b1:9092", null, null)));
		settings.pickAtBoot();
		verify(kafka).set("b1:9092", null, null);
	}
}
