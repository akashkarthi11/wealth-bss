package com.wealth.bss.config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthSettingDao;
import com.wealth.bss.common.model.entity.WealthSettingEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.admin.DatabaseCopyJobSettingsDto;
import com.wealth.common.model.dto.admin.DiscoveryJobSettingsDto;
import com.wealth.common.model.dto.admin.EvidenceJobSettingsDto;
import com.wealth.common.model.dto.admin.AllJobsSwitchDto;
import com.wealth.common.model.dto.admin.InterestJobSettingsDto;
import com.wealth.common.model.dto.admin.ResearchJobSettingsDto;
import com.wealth.common.model.dto.admin.GmailJobSettingsDto;
import com.wealth.common.model.dto.admin.JobSettingsDto;

// The table wealth_settings is the source of truth for Redis, Kafka and the two service addresses. When the BSS boots it picks Redis and Kafka from
// the table and holds them in memory (RedisEndpoint, KafkaEndpoint); a missing row is created from the deployed setting. Every change an admin
// makes is saved to the table first. Postgres is not here: the BSS needs it to read the table.
@Component
public class EnvironmentSettings implements SmartInitializingSingleton {

	private static final KarthiLogger LOGGER = new KarthiLogger(EnvironmentSettings.class);
	private static final Pattern HOST_PORT = Pattern.compile("^([^:]+):(\\d{1,5})$");
	private static final ObjectMapper JSON = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

	private final IfWealthSettingDao dao;
	private final SettingsCipher cipher;
	private final RedisEndpoint redis;
	private final KafkaEndpoint kafka;
	private final JobSettings jobs;
	private final GmailJobSettings gmailJobs;
	private final EvidenceJobSettings evidenceJob;
	private final InterestJobSettings interestJob;
	private final ResearchJobSettings researchJob;
	private final DatabaseCopyJobSettings databaseCopyJob;
	private final DiscoveryJobSettings discoveryJob;
	private final KafkaClusters kafkaClusters;
	// The standby database switches; absent when there is no standby database (and in the unit tests).
	@org.springframework.beans.factory.annotation.Autowired(required = false)
	private DatabaseFailover failover;
	@org.springframework.beans.factory.annotation.Autowired(required = false)
	private AllJobsSwitch allJobs;
	// True once the saved Redis address and switches were applied, before the web port opened.
	private boolean redisPicked;

	public EnvironmentSettings(IfWealthSettingDao dao, SettingsCipher cipher, RedisEndpoint redis, KafkaEndpoint kafka, JobSettings jobs, GmailJobSettings gmailJobs,
			EvidenceJobSettings evidenceJob, InterestJobSettings interestJob, ResearchJobSettings researchJob, DatabaseCopyJobSettings databaseCopyJob, DiscoveryJobSettings discoveryJob,
			KafkaClusters kafkaClusters) {
		this.kafkaClusters = kafkaClusters;
		this.evidenceJob = evidenceJob;
		this.interestJob = interestJob;
		this.researchJob = researchJob;
		this.databaseCopyJob = databaseCopyJob;
		this.discoveryJob = discoveryJob;
		this.gmailJobs = gmailJobs;
		this.dao = dao;
		this.cipher = cipher;
		this.redis = redis;
		this.kafka = kafka;
		this.jobs = jobs;
	}

	// Before the web port opens: the saved Redis address and switches. On 30 Dec 2026 this change, made after the port was open, met the
	// first requests and left every one of them waiting for Redis. If the table cannot be read it is tried again in pickAtBoot.
	@Override
	public void afterSingletonsInstantiated() {
		try {
			List<WealthSettingEntity> rows = dao.findAll();
			pickRedis(find(rows, WealthServiceConstants.SETTING_REDIS));
			pickRedisSwitches(find(rows, WealthServiceConstants.SETTING_SWITCHES));
			redisPicked = true;
			LOGGER.info("Redis settings picked from wealth_settings before the web port opens");
		} catch (RuntimeException e) {
			LOGGER.warn("The Redis settings could not be read before the web port opens; they are read again once the start is complete: " + e.getClass().getSimpleName());
		}
	}

	// Boot: read the table once and hold what it says. If the table cannot be read the deployed settings stay in use.
	@EventListener(ApplicationReadyEvent.class)
	public void pickAtBoot() {
		try {
			List<WealthSettingEntity> rows = dao.findAll();
			if (!redisPicked) {
				pickRedis(find(rows, WealthServiceConstants.SETTING_REDIS));
			}
			pickKafka(find(rows, WealthServiceConstants.SETTING_KAFKA));
			pickKafkaClusters(find(rows, WealthServiceConstants.SETTING_KAFKA_CLUSTERS));
			pickSwitches(find(rows, WealthServiceConstants.SETTING_SWITCHES));
			LOGGER.info("Environment settings picked from wealth_settings");
			pickJobs(find(rows, WealthServiceConstants.SETTING_JOB_BROKER));
			pickGmailJobs(find(rows, WealthServiceConstants.SETTING_JOB_GMAIL));
			pickEvidenceJob(find(rows, WealthServiceConstants.SETTING_JOB_EVIDENCE));
			pickInterestJob(find(rows, WealthServiceConstants.SETTING_JOB_INTEREST));
			pickResearchJob(find(rows, WealthServiceConstants.SETTING_JOB_RESEARCH));
			pickDatabaseCopyJob(find(rows, WealthServiceConstants.SETTING_JOB_DATABASE_COPY));
			pickDiscoveryJob(find(rows, WealthServiceConstants.SETTING_JOB_DISCOVERY));
			pickAllJobs(find(rows, WealthServiceConstants.SETTING_JOB_ALL));
		} catch (RuntimeException e) {
			LOGGER.warn("Environment settings could not be read from wealth_settings; the deployed ones are used: " + e.getClass().getSimpleName());
		}
	}

	// The job settings are on their own: a table that cannot hold the row yet (migration not applied) or a row that is not valid leaves the deployed defaults in use.
	private void pickJobs(Optional<WealthSettingEntity> row) {
		try {
			if (row.isEmpty()) {
				dao.insertIfMissing(atBoot(entity(WealthServiceConstants.SETTING_JOB_BROKER, jobsJson(JobSettings.defaults()), null, null)));
				return;
			}
			JobSettingsDto saved = JSON.readValue(row.get().getSettingValue(), JobSettingsDto.class);
			JobSettings.Values values = new JobSettings.Values(saved.isEnabled(), saved.getDefaultMinutes(), saved.getMinutes(), saved.getHolidayRuns(), saved.getHolidayMinutes());
			if (JobSettings.valid(values)) {
				jobs.set(values);
			} else {
				LOGGER.warn("The saved job settings are not valid; the deployed ones are used");
			}
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("The job settings could not be picked from wealth_settings; the deployed ones are used: " + e.getClass().getSimpleName());
		}
	}

	// Same as the Angel One job settings: on their own, so a missing migration or a row that is not valid leaves the deployed defaults in use.
	private void pickGmailJobs(Optional<WealthSettingEntity> row) {
		try {
			if (row.isEmpty()) {
				dao.insertIfMissing(atBoot(entity(WealthServiceConstants.SETTING_JOB_GMAIL, gmailJobsJson(GmailJobSettings.defaults()), null, null)));
				return;
			}
			GmailJobSettingsDto saved = JSON.readValue(row.get().getSettingValue(), GmailJobSettingsDto.class);
			GmailJobSettings.Values values = GmailJobSettings.of(saved.isEnabled(), saved.getDefaultMinutes(), saved.getMinutes(), saved.getStatementDefaultMinutes(), saved.getStatementMinutes());
			if (GmailJobSettings.valid(values)) {
				gmailJobs.set(values);
			} else {
				LOGGER.warn("The saved Gmail job settings are not valid; the deployed ones are used");
			}
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("The Gmail job settings could not be picked from wealth_settings; the deployed ones are used: " + e.getClass().getSimpleName());
		}
	}

	// Same again for the evidence job: on its own, so a missing migration or a row that is not valid leaves the deployed defaults in use.
	private void pickEvidenceJob(Optional<WealthSettingEntity> row) {
		try {
			if (row.isEmpty()) {
				dao.insertIfMissing(atBoot(entity(WealthServiceConstants.SETTING_JOB_EVIDENCE, evidenceJson(EvidenceJobSettings.defaults()), null, null)));
				return;
			}
			EvidenceJobSettingsDto saved = JSON.readValue(row.get().getSettingValue(), EvidenceJobSettingsDto.class);
			EvidenceJobSettings.Values values = new EvidenceJobSettings.Values(saved.isEnabled(), saved.getRunHour(), saved.getRunMinute());
			if (EvidenceJobSettings.valid(values)) {
				evidenceJob.set(values);
			} else {
				LOGGER.warn("The saved evidence job settings are not valid; the deployed ones are used");
			}
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("The evidence job settings could not be picked from wealth_settings; the deployed ones are used: " + e.getClass().getSimpleName());
		}
	}

	public void saveEvidenceJob(EvidenceJobSettings.Values values) {
		dao.upsert(entity(WealthServiceConstants.SETTING_JOB_EVIDENCE, evidenceJson(values), null, null));
	}

	public void resetEvidenceJob() {
		dao.upsert(entity(WealthServiceConstants.SETTING_JOB_EVIDENCE, evidenceJson(EvidenceJobSettings.defaults()), null, null));
	}

	private static String evidenceJson(EvidenceJobSettings.Values values) {
		EvidenceJobSettingsDto dto = new EvidenceJobSettingsDto();
		dto.setEnabled(values.enabled());
		dto.setRunHour(values.runHour());
		dto.setRunMinute(values.runMinute());
		try {
			return JSON.writeValueAsString(dto);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("The evidence job settings could not be written", e);
		}
	}

	// The overall jobs switch, on its own: no row yet (or a row that cannot be read) leaves it on.
	private void pickAllJobs(Optional<WealthSettingEntity> row) {
		try {
			if (row.isEmpty() || allJobs == null) {
				return;
			}
			allJobs.set(JSON.readValue(row.get().getSettingValue(), AllJobsSwitchDto.class).isEnabled());
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("The all jobs switch could not be picked from wealth_settings; it stays on: " + e.getClass().getSimpleName());
		}
	}

	public void saveAllJobs(boolean enabled) {
		AllJobsSwitchDto dto = new AllJobsSwitchDto();
		dto.setEnabled(enabled);
		try {
			dao.upsert(entity(WealthServiceConstants.SETTING_JOB_ALL, JSON.writeValueAsString(dto), null, null));
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("The all jobs switch could not be written", e);
		}
	}

	// Same again for the interest job: on its own, so a missing migration or a row that is not valid leaves the deployed defaults in use.
	private void pickInterestJob(Optional<WealthSettingEntity> row) {
		try {
			if (row.isEmpty()) {
				dao.insertIfMissing(atBoot(entity(WealthServiceConstants.SETTING_JOB_INTEREST, interestJson(InterestJobSettings.defaults()), null, null)));
				return;
			}
			InterestJobSettingsDto saved = JSON.readValue(row.get().getSettingValue(), InterestJobSettingsDto.class);
			InterestJobSettings.Values values = new InterestJobSettings.Values(saved.isEnabled(), saved.getRunHour(), saved.getRunMinute());
			if (InterestJobSettings.valid(values)) {
				interestJob.set(values);
			} else {
				LOGGER.warn("The saved interest job settings are not valid; the deployed ones are used");
			}
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("The interest job settings could not be picked from wealth_settings; the deployed ones are used: " + e.getClass().getSimpleName());
		}
	}

	public void saveInterestJob(InterestJobSettings.Values values) {
		dao.upsert(entity(WealthServiceConstants.SETTING_JOB_INTEREST, interestJson(values), null, null));
	}

	public void resetInterestJob() {
		dao.upsert(entity(WealthServiceConstants.SETTING_JOB_INTEREST, interestJson(InterestJobSettings.defaults()), null, null));
	}

	private static String interestJson(InterestJobSettings.Values values) {
		InterestJobSettingsDto dto = new InterestJobSettingsDto();
		dto.setEnabled(values.enabled());
		dto.setRunHour(values.runHour());
		dto.setRunMinute(values.runMinute());
		try {
			return JSON.writeValueAsString(dto);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("The interest job settings could not be written", e);
		}
	}

	// Same again for the news research job: on its own, so a missing migration or a row that is not valid leaves the deployed defaults in use.
	private void pickResearchJob(Optional<WealthSettingEntity> row) {
		try {
			if (row.isEmpty()) {
				dao.insertIfMissing(atBoot(entity(WealthServiceConstants.SETTING_JOB_RESEARCH, researchJson(ResearchJobSettings.defaults()), null, null)));
				return;
			}
			ResearchJobSettingsDto saved = JSON.readValue(row.get().getSettingValue(), ResearchJobSettingsDto.class);
			ResearchJobSettings.Values values = new ResearchJobSettings.Values(saved.isEnabled(), saved.getIntervalHours());
			if (ResearchJobSettings.valid(values)) {
				researchJob.set(values);
			} else {
				LOGGER.warn("The saved news research job settings are not valid; the deployed ones are used");
			}
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("The news research job settings could not be picked from wealth_settings; the deployed ones are used: " + e.getClass().getSimpleName());
		}
	}

	public void saveResearchJob(ResearchJobSettings.Values values) {
		dao.upsert(entity(WealthServiceConstants.SETTING_JOB_RESEARCH, researchJson(values), null, null));
	}

	public void resetResearchJob() {
		dao.upsert(entity(WealthServiceConstants.SETTING_JOB_RESEARCH, researchJson(ResearchJobSettings.defaults()), null, null));
	}

	private static String researchJson(ResearchJobSettings.Values values) {
		ResearchJobSettingsDto dto = new ResearchJobSettingsDto();
		dto.setEnabled(values.enabled());
		dto.setIntervalHours(values.intervalHours());
		try {
			return JSON.writeValueAsString(dto);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("The news research job settings could not be written", e);
		}
	}

	// Same again for AI Discover's daily debate cap: on its own, so a missing migration or a row that is not valid leaves the deployed default in use.
	private void pickDiscoveryJob(Optional<WealthSettingEntity> row) {
		try {
			if (row.isEmpty()) {
				dao.insertIfMissing(atBoot(entity(WealthServiceConstants.SETTING_JOB_DISCOVERY, discoveryJson(DiscoveryJobSettings.defaults()), null, null)));
				return;
			}
			DiscoveryJobSettingsDto saved = JSON.readValue(row.get().getSettingValue(), DiscoveryJobSettingsDto.class);
			DiscoveryJobSettings.Values values = new DiscoveryJobSettings.Values(saved.getMaxDebatesPerDay());
			if (DiscoveryJobSettings.valid(values)) {
				discoveryJob.set(values);
			} else {
				LOGGER.warn("The saved AI Discover debate cap is not valid; the deployed one is used");
			}
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("AI Discover's debate cap could not be picked from wealth_settings; the deployed one is used: " + e.getClass().getSimpleName());
		}
	}

	public void saveDiscoveryJob(DiscoveryJobSettings.Values values) {
		dao.upsert(entity(WealthServiceConstants.SETTING_JOB_DISCOVERY, discoveryJson(values), null, null));
	}

	public void resetDiscoveryJob() {
		dao.upsert(entity(WealthServiceConstants.SETTING_JOB_DISCOVERY, discoveryJson(DiscoveryJobSettings.defaults()), null, null));
	}

	private static String discoveryJson(DiscoveryJobSettings.Values values) {
		DiscoveryJobSettingsDto dto = new DiscoveryJobSettingsDto();
		dto.setMaxDebatesPerDay(values.maxDebatesPerDay());
		try {
			return JSON.writeValueAsString(dto);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("AI Discover's debate cap could not be written", e);
		}
	}

	// The extra Kafka clusters and the purpose choices are one row of JSON; each password inside is stored encrypted. On their own: a missing migration or a row
	// that is not valid leaves only the deployed Kafka in use.
	record StoredKafkaCluster(String name, String servers, String mechanism, String username, String passwordEnc, String caPath, boolean enabled) {
	}

	record StoredKafka(List<StoredKafkaCluster> clusters, Map<String, String> purposes) {
	}

	private void pickKafkaClusters(Optional<WealthSettingEntity> row) {
		try {
			if (row.isEmpty()) {
				dao.insertIfMissing(atBoot(entity(WealthServiceConstants.SETTING_KAFKA_CLUSTERS, kafkaClustersJson(), null, null)));
				return;
			}
			StoredKafka saved = JSON.readValue(row.get().getSettingValue(), StoredKafka.class);
			List<KafkaClusters.Cluster> list = new ArrayList<>();
			for (StoredKafkaCluster c : saved.clusters() == null ? List.<StoredKafkaCluster>of() : saved.clusters()) {
				if (c.name() != null && c.servers() != null && KafkaClusters.MECHANISMS.contains(c.mechanism())) {
					list.add(new KafkaClusters.Cluster(c.name(), c.servers(), c.mechanism(), c.username() == null ? "" : c.username(), c.passwordEnc() == null ? "" : cipher.decrypt(c.passwordEnc()),
							c.caPath() == null ? "" : c.caPath(), c.enabled()));
				}
			}
			kafkaClusters.load(list, saved.purposes() == null ? Map.of() : saved.purposes());
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("The Kafka clusters could not be picked from wealth_settings; only the deployed Kafka is used: " + e.getClass().getSimpleName());
		}
	}

	public void saveKafkaClusters() {
		dao.upsert(entity(WealthServiceConstants.SETTING_KAFKA_CLUSTERS, kafkaClustersJson(), null, null));
	}

	private String kafkaClustersJson() {
		List<StoredKafkaCluster> list = new ArrayList<>();
		for (KafkaClusters.Cluster c : kafkaClusters.list()) {
			list.add(new StoredKafkaCluster(c.name(), c.servers(), c.mechanism(), c.username(), c.password().isEmpty() ? null : cipher.encrypt(c.password()), c.caPath(), c.enabled()));
		}
		try {
			return JSON.writeValueAsString(new StoredKafka(list, kafkaClusters.choices()));
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("The Kafka clusters could not be written", e);
		}
	}
	// Same again for the standby database copy job cron: on its own, so a missing migration or a row that is not valid leaves no override (the BFF env cron is used).
	private void pickDatabaseCopyJob(Optional<WealthSettingEntity> row) {
		try {
			if (row.isEmpty()) {
				dao.insertIfMissing(atBoot(entity(WealthServiceConstants.SETTING_JOB_DATABASE_COPY, databaseCopyJson(DatabaseCopyJobSettings.defaults()), null, null)));
				return;
			}
			DatabaseCopyJobSettingsDto saved = JSON.readValue(row.get().getSettingValue(), DatabaseCopyJobSettingsDto.class);
			DatabaseCopyJobSettings.Values values = new DatabaseCopyJobSettings.Values(saved.isEnabled(), saved.getCron() == null ? "" : saved.getCron().trim(), saved.getTarget() == null ? DatabaseCopyJobSettings.TARGET_BOTH : saved.getTarget());
			if (DatabaseCopyJobSettings.valid(values)) {
				databaseCopyJob.set(values);
			} else {
				LOGGER.warn("The saved database copy job cron is not valid; the BFF env cron is used");
			}
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("The database copy job cron could not be picked from wealth_settings; the BFF env cron is used: " + e.getClass().getSimpleName());
		}
	}

	public void saveDatabaseCopyJob(DatabaseCopyJobSettings.Values values) {
		dao.upsert(entity(WealthServiceConstants.SETTING_JOB_DATABASE_COPY, databaseCopyJson(values), null, null));
	}

	public void resetDatabaseCopyJob() {
		dao.upsert(entity(WealthServiceConstants.SETTING_JOB_DATABASE_COPY, databaseCopyJson(DatabaseCopyJobSettings.defaults()), null, null));
	}

	private static String databaseCopyJson(DatabaseCopyJobSettings.Values values) {
		DatabaseCopyJobSettingsDto dto = new DatabaseCopyJobSettingsDto();
		dto.setEnabled(values.enabled());
		dto.setCron(values.cron());
		dto.setTarget(values.target());
		try {
			return JSON.writeValueAsString(dto);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("The database copy job cron could not be written", e);
		}
	}

	public void saveGmailJobs(GmailJobSettings.Values values) {
		dao.upsert(entity(WealthServiceConstants.SETTING_JOB_GMAIL, gmailJobsJson(values), null, null));
	}

	public void resetGmailJobs() {
		dao.upsert(entity(WealthServiceConstants.SETTING_JOB_GMAIL, gmailJobsJson(GmailJobSettings.defaults()), null, null));
	}

	private static String gmailJobsJson(GmailJobSettings.Values values) {
		GmailJobSettingsDto dto = new GmailJobSettingsDto();
		dto.setEnabled(values.enabled());
		dto.setDefaultMinutes(values.defaultMinutes());
		dto.setMinutes(values.minutes());
		dto.setStatementDefaultMinutes(values.statementDefaultMinutes());
		dto.setStatementMinutes(values.statementMinutes());
		try {
			return JSON.writeValueAsString(dto);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("The Gmail job settings could not be written", e);
		}
	}

	// ---- the Angel One fetch job settings: saved before they are used ----

	public void saveJobs(JobSettings.Values values) {
		dao.upsert(entity(WealthServiceConstants.SETTING_JOB_BROKER, jobsJson(values), null, null));
	}

	public void resetJobs() {
		dao.upsert(entity(WealthServiceConstants.SETTING_JOB_BROKER, jobsJson(JobSettings.defaults()), null, null));
	}

	private static String jobsJson(JobSettings.Values values) {
		JobSettingsDto dto = new JobSettingsDto();
		dto.setEnabled(values.enabled());
		dto.setDefaultMinutes(values.defaultMinutes());
		dto.setMinutes(values.minutes());
		dto.setHolidayRuns(values.holidayRuns());
		dto.setHolidayMinutes(values.holidayMinutes());
		try {
			return JSON.writeValueAsString(dto);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("The job settings could not be written", e);
		}
	}

	private void pickRedis(Optional<WealthSettingEntity> row) {
		if (row.isEmpty()) {
			dao.insertIfMissing(atBoot(entity(WealthServiceConstants.SETTING_REDIS, redis.defaultAddress(), null, null)));
			return;
		}
		Matcher address = HOST_PORT.matcher(row.get().getSettingValue());
		if (!address.matches()) {
			LOGGER.warn("The saved Redis address is not host:port; the deployed one is used");
			return;
		}
		String host = address.group(1);
		int port = Integer.parseInt(address.group(2));
		String username = row.get().getUsername();
		String password = cipher.decrypt(row.get().getPasswordEnc());
		boolean same = (host + ":" + port).equals(redis.current()) && username == null && password == null;
		if (!same) {
			redis.set(host, port, username, password);
		}
	}

	// The switches are on their own: a table that cannot hold the row yet (migration not applied) or a row that is not valid leaves everything switched on.
	private void pickSwitches(Optional<WealthSettingEntity> row) {
		try {
			if (row.isEmpty()) {
				dao.insertIfMissing(atBoot(entity(WealthServiceConstants.SETTING_SWITCHES, switchesJson(), null, null)));
				return;
			}
			JsonNode saved = JSON.readTree(row.get().getSettingValue());
			if (!redisPicked) {
				applyRedisSwitches(saved);
			}
			kafka.setEnabled(saved.path("kafka").asBoolean(true));
			int seconds = saved.path("kafkaRefreshSeconds").asInt(WealthServiceConstants.NEXUS_REFRESH_DEFAULT_SECONDS);
			if (seconds >= WealthServiceConstants.NEXUS_REFRESH_MIN_SECONDS && seconds <= WealthServiceConstants.NEXUS_REFRESH_MAX_SECONDS) {
				kafka.setRefreshSeconds(seconds);
			}
			if (failover != null) {
				failover.setStandbyActive(saved.path("standby1").asBoolean(true));
				failover.setSecondActive(saved.path("standby2").asBoolean(true));
			}
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("The switches could not be picked from wealth_settings; everything stays switched on: " + e.getClass().getSimpleName());
		}
	}

	// Only the two Redis switches; a missing row is left for pickSwitches to create and a row that is not valid leaves both switched on.
	private void pickRedisSwitches(Optional<WealthSettingEntity> row) {
		if (row.isEmpty()) {
			return;
		}
		try {
			applyRedisSwitches(JSON.readTree(row.get().getSettingValue()));
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("The Redis switches could not be picked from wealth_settings; both stay switched on: " + e.getClass().getSimpleName());
		}
	}

	private void applyRedisSwitches(JsonNode saved) {
		redis.setEnabled(saved.path("redis1").asBoolean(true));
		if (redis.isSecondConfigured()) {
			redis.setSecondEnabled(saved.path("redis2").asBoolean(true));
		}
	}

	// Called after an admin changes a switch. A failed save (migration 0112 not applied) is logged and never undoes the switch itself.
	public void saveSwitches() {
		try {
			dao.upsert(entity(WealthServiceConstants.SETTING_SWITCHES, switchesJson(), null, null));
		} catch (RuntimeException e) {
			LOGGER.warn("The switches could not be saved to wealth_settings; they are forgotten on a restart: " + e.getClass().getSimpleName());
		}
	}

	private String switchesJson() {
		ObjectNode node = JSON.createObjectNode();
		node.put("redis1", redis.isFirstOn());
		node.put("redis2", !redis.isSecondConfigured() || redis.isSecondOn());
		node.put("kafka", kafka.isEnabled());
		node.put("kafkaRefreshSeconds", kafka.refreshSeconds());
		node.put("standby1", failover == null || failover.isStandbyActive());
		node.put("standby2", failover == null || failover.isSecondActive());
		return node.toString();
	}

	private void pickKafka(Optional<WealthSettingEntity> row) {
		if (row.isEmpty()) {
			dao.insertIfMissing(atBoot(entity(WealthServiceConstants.SETTING_KAFKA, notSetAsSpace(kafka.defaultServers()), null, null)));
			return;
		}
		String servers = row.get().getSettingValue().trim();
		if (!servers.isEmpty()) {
			kafka.set(servers, row.get().getUsername(), cipher.decrypt(row.get().getPasswordEnc()));
		}
	}

	// ---- saving: called with the new settings after they were checked, before they are used ----

	public void saveRedis(String address, String username, String password) {
		save(WealthServiceConstants.SETTING_REDIS, address, username, password);
	}

	public void resetRedis() {
		reset(WealthServiceConstants.SETTING_REDIS, redis.defaultAddress());
	}

	public void saveKafka(String servers, String username, String password) {
		save(WealthServiceConstants.SETTING_KAFKA, servers, username, password);
	}

	public void resetKafka() {
		reset(WealthServiceConstants.SETTING_KAFKA, notSetAsSpace(kafka.defaultServers()));
	}

	// A service address (ui_to_bff or bff_to_bss): the callers save the address after they checked it.
	public void saveAddress(String key, String url) {
		dao.upsert(entity(key, url, null, null));
	}

	// ---- the sign-up access code: saved (encrypted), closed, or the deployed WEALTH_ACCESS_KEY ----

	public void saveSignupCode(String code) {
		dao.upsert(entity(WealthServiceConstants.SETTING_SIGNUP_CODE, WealthServiceConstants.SIGNUP_SAVED, null, cipher.encrypt(code)));
	}

	public void closeSignup() {
		dao.upsert(entity(WealthServiceConstants.SETTING_SIGNUP_CODE, WealthServiceConstants.SIGNUP_CLOSED, null, null));
	}

	public void resetSignup() {
		dao.upsert(entity(WealthServiceConstants.SETTING_SIGNUP_CODE, WealthServiceConstants.SIGNUP_DEPLOYED, null, null));
	}

	// saved, closed or deployed (no row counts as deployed).
	public String signupState() {
		return find(dao.findAll(), WealthServiceConstants.SETTING_SIGNUP_CODE).map(WealthSettingEntity::getSettingValue)
				.filter(value -> WealthServiceConstants.SIGNUP_SAVED.equals(value) || WealthServiceConstants.SIGNUP_CLOSED.equals(value)).orElse(WealthServiceConstants.SIGNUP_DEPLOYED);
	}

	// The code a new user must give; empty means sign-up is closed. A saved code that cannot be read closes it too.
	public String signupCode(String deployedKey) {
		try {
			Optional<WealthSettingEntity> row = find(dao.findAll(), WealthServiceConstants.SETTING_SIGNUP_CODE);
			String state = row.map(WealthSettingEntity::getSettingValue).orElse(WealthServiceConstants.SIGNUP_DEPLOYED);
			if (WealthServiceConstants.SIGNUP_CLOSED.equals(state)) {
				return "";
			}
			if (WealthServiceConstants.SIGNUP_SAVED.equals(state)) {
				String code = cipher.decrypt(row.get().getPasswordEnc());
				return code == null ? "" : code;
			}
		} catch (RuntimeException e) {
			LOGGER.warn("The sign-up code could not be read; sign-up is closed: " + e.getClass().getSimpleName());
			return "";
		}
		return deployedKey == null ? "" : deployedKey;
	}

	// The address a service should use: the saved one, or its deployed one saved now when there is none yet.
	public String pickAddress(String key, String deployedUrl) {
		WealthSettingEntity row = dao.insertIfMissing(atBoot(entity(key, deployedUrl, null, null)));
		return row == null ? deployedUrl : row.getSettingValue();
	}

	// An empty username or password keeps what the row has now; a new password is stored encrypted.
	private void save(String key, String value, String username, String password) {
		WealthSettingEntity existing = find(dao.findAll(), key).orElse(null);
		String keptUser = username != null ? username : existing == null ? null : existing.getUsername();
		String keptPassword = password != null ? cipher.encrypt(password) : existing == null ? null : existing.getPasswordEnc();
		dao.upsert(entity(key, value, keptUser, keptPassword));
	}

	// Back to the deployed setting: its address and no username or password of its own.
	private void reset(String key, String deployedValue) {
		dao.upsert(entity(key, deployedValue, null, null));
	}

	private Optional<WealthSettingEntity> find(List<WealthSettingEntity> rows, String key) {
		return rows.stream().filter(row -> key.equals(row.getSettingKey())).findFirst();
	}

	// The table needs a value; a space stands for "no Kafka servers set".
	private String notSetAsSpace(String servers) {
		return servers.isEmpty() ? " " : servers;
	}

	// Boot and service-to-service writes carry no user: the audit trigger records them as the system user 1.
	private WealthSettingEntity atBoot(WealthSettingEntity entity) {
		entity.setActor(WealthServiceConstants.ACTOR_CRON);
		return entity;
	}

	private WealthSettingEntity entity(String key, String value, String username, String passwordEnc) {
		WealthSettingEntity entity = new WealthSettingEntity();
		entity.setSettingKey(key);
		entity.setSettingValue(value);
		entity.setUsername(username);
		entity.setPasswordEnc(passwordEnc);
		return entity;
	}
}
