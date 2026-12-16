package com.wealth.bss.serviceimplement;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.wealth.bss.config.EnvironmentSettings;
import com.wealth.bss.config.EvidenceJobSettings;
import com.wealth.bss.config.AllJobsSwitch;
import com.wealth.bss.config.InterestJobSettings;
import com.wealth.bss.config.DatabaseCopyJobSettings;
import com.wealth.bss.config.DiscoveryJobSettings;
import com.wealth.bss.config.ResearchJobSettings;
import com.wealth.bss.config.GmailJobSettings;
import com.wealth.bss.config.JobSettings;
import com.wealth.bss.config.KafkaClusters;
import com.wealth.bss.config.KafkaEndpoint;
import com.wealth.bss.config.DatabaseFailover;
import com.wealth.bss.config.PostgresEndpoint;
import com.wealth.bss.config.RedisEndpoint;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfEnvironmentService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.admin.ConnectionDto;
import com.wealth.common.model.dto.admin.ConnectionRequestDto;
import com.wealth.common.model.dto.admin.KafkaClusterDto;
import com.wealth.common.model.dto.admin.KafkaClusterRequestDto;
import com.wealth.common.model.dto.admin.KafkaClustersDto;
import com.wealth.common.model.dto.admin.KafkaPurposeDto;
import com.wealth.common.model.dto.admin.KafkaPurposeRequestDto;
import com.wealth.common.model.dto.admin.EvidenceJobSettingsDto;
import com.wealth.common.model.dto.admin.AllJobsSwitchDto;
import com.wealth.common.model.dto.admin.InterestJobSettingsDto;
import com.wealth.common.model.dto.admin.ResearchJobSettingsDto;
import com.wealth.common.model.dto.admin.DatabaseCopyJobSettingsDto;
import com.wealth.common.model.dto.admin.DiscoveryJobSettingsDto;
import com.wealth.common.model.dto.admin.GmailJobSettingsDto;
import com.wealth.common.model.dto.admin.JobSettingsDto;

@Service
public class EnvironmentServiceImple implements IfEnvironmentService {

	private static final KarthiLogger LOGGER = new KarthiLogger(EnvironmentServiceImple.class);
	private static final Pattern HOST_PORT = Pattern.compile("^([A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?):(\\d{1,5})$");
	private static final int MAX_PORT = 65535;
	private static final Pattern ORIGIN = Pattern.compile("^(https?)://([A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?(?::\\d{1,5})?)$");
	private static final Pattern CONTROL = Pattern.compile("\\p{Cntrl}");
	private static final Pattern KAFKA_NAME = Pattern.compile("^[a-z0-9][a-z0-9-]{0,29}$");
	private static final Pattern KAFKA_CA_PATH = Pattern.compile("^/[A-Za-z0-9_./-]{1,200}$");

	private final IfRequestContextService requestContextService;
	private final RedisEndpoint redis;
	private final KafkaEndpoint kafka;
	private final PostgresEndpoint postgres;
	private final EnvironmentSettings settings;
	@org.springframework.beans.factory.annotation.Autowired
	private AllJobsSwitch allJobs;
	private final JobSettings jobs;
	private final GmailJobSettings gmailJobs;
	private final EvidenceJobSettings evidenceJob;
	private final InterestJobSettings interestJob;
	private final ResearchJobSettings researchJob;
	private final DatabaseCopyJobSettings databaseCopyJob;
	private final DiscoveryJobSettings discoveryJob;
	private final KafkaClusters kafkaClusters;
	private final String serviceKey;
	private final String accessKey;
	private static final long STATUS_FRESH_MS = 30_000L;
	private static final long STATUS_FIRST_WAIT_MS = 2_000L;
	private static final ExecutorService PROBES = Executors.newCachedThreadPool(r -> {
		Thread t = new Thread(r, "env-status-probe");
		t.setDaemon(true);
		return t;
	});
	private final Map<String, Probe> probeCache = new ConcurrentHashMap<>();

	private static final class Probe {
		volatile boolean up;
		volatile long at;
		final AtomicBoolean running = new AtomicBoolean();
	}

	public EnvironmentServiceImple(IfRequestContextService requestContextService, RedisEndpoint redis, KafkaEndpoint kafka, PostgresEndpoint postgres, EnvironmentSettings settings,
			JobSettings jobs, GmailJobSettings gmailJobs, EvidenceJobSettings evidenceJob, InterestJobSettings interestJob, ResearchJobSettings researchJob,
			DatabaseCopyJobSettings databaseCopyJob, DiscoveryJobSettings discoveryJob, KafkaClusters kafkaClusters, @Value("${WEALTH_SERVICE_KEY:}") String serviceKey,
			@Value("${wealth.access.key:}") String accessKey) {
		this.evidenceJob = evidenceJob;
		this.interestJob = interestJob;
		this.researchJob = researchJob;
		this.databaseCopyJob = databaseCopyJob;
		this.discoveryJob = discoveryJob;
		this.kafkaClusters = kafkaClusters;
		this.jobs = jobs;
		this.gmailJobs = gmailJobs;
		this.requestContextService = requestContextService;
		this.redis = redis;
		this.kafka = kafka;
		this.postgres = postgres;
		this.settings = settings;
		this.serviceKey = serviceKey == null ? "" : serviceKey;
		this.accessKey = accessKey == null ? "" : accessKey;
	}

	@Override
	public ConnectionDto redisGet() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		return redisInfo();
	}

	@Override
	public ConnectionDto redisUpdate(ConnectionRequestDto request) {
		String methodName = "redisUpdate";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		Matcher address = parseOne(request == null ? null : request.getUrl());
		String host = address.group(1);
		int port = Integer.parseInt(address.group(3));
		String username = username(request);
		String password = password(request);
		if (!redis.isUp(host, port, username, password)) {
			throw new KarthiException(BaseError.CONNECTION_NOT_UP);
		}
		settings.saveRedis(host + ":" + port, username, password);
		redis.set(host, port, username, password);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return redisInfo();
	}

	@Override
	public ConnectionDto redisReset() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		settings.resetRedis();
		redis.reset();
		return redisInfo();
	}

	@Override
	public ConnectionDto redisActive(ConnectionRequestDto request) {
		String methodName = "redisActive";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		boolean on = switchValue(request);
		if ("second".equals(request.getKey())) {
			if (!redis.isSecondConfigured()) {
				throw new KarthiException(BaseError.INVALID_REQUEST);
			}
			redis.setSecondEnabled(on);
		} else {
			redis.setEnabled(on);
		}
		settings.saveSwitches();
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return redisInfo();
	}

	@Override
	public ConnectionDto kafkaActive(ConnectionRequestDto request) {
		String methodName = "kafkaActive";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		kafka.setEnabled(switchValue(request));
		settings.saveSwitches();
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return kafkaInfo();
	}

	@Override
	public ConnectionDto kafkaRefreshTime(ConnectionRequestDto request) {
		String methodName = "kafkaRefreshTime";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		Integer seconds = request == null ? null : request.getRefreshSeconds();
		if (seconds == null || seconds < WealthServiceConstants.NEXUS_REFRESH_MIN_SECONDS || seconds > WealthServiceConstants.NEXUS_REFRESH_MAX_SECONDS) {
			throw new KarthiException(BaseError.REFRESH_TIME_INVALID);
		}
		kafka.setRefreshSeconds(seconds);
		settings.saveSwitches();
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return kafkaInfo();
	}

	@Override
	public ConnectionDto kafkaGet() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		return kafkaInfo();
	}

	@Override
	public ConnectionDto kafkaUpdate(ConnectionRequestDto request) {
		String methodName = "kafkaUpdate";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		String servers = parseList(request == null ? null : request.getUrl());
		String username = username(request);
		String password = password(request);
		if (!kafka.isUp(servers, username, password)) {
			throw new KarthiException(BaseError.CONNECTION_NOT_UP);
		}
		settings.saveKafka(servers, username, password);
		kafka.set(servers, username, password);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return kafkaInfo();
	}

	@Override
	public ConnectionDto kafkaReset() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		settings.resetKafka();
		kafka.reset();
		return kafkaInfo();
	}

	@Override
	public KafkaClustersDto kafkaClustersGet() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		return kafkaClustersInfo();
	}

	@Override
	public KafkaClustersDto kafkaClusterSave(KafkaClusterRequestDto request) {
		String methodName = "kafkaClusterSave";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		if (request == null || request.getName() == null || !KAFKA_NAME.matcher(request.getName()).matches() || KafkaClusters.MAIN.equals(request.getName())
				|| !KafkaClusters.MECHANISMS.contains(request.getMechanism()) || !validCaPath(request.getCaPath())) {
			throw new KarthiException(BaseError.KAFKA_CLUSTER_INVALID);
		}
		boolean isNew = kafkaClusters.find(request.getName()).isEmpty();
		if (isNew && kafkaClusters.list().size() >= WealthServiceConstants.KAFKA_CLUSTERS_MAX) {
			throw new KarthiException(BaseError.KAFKA_CLUSTER_INVALID);
		}
		String servers = parseList(request.getServers());
		String typed = credential(request.getUsername() == null ? "" : request.getUsername().trim(), WealthServiceConstants.USERNAME_MAX_LENGTH);
		String username = typed == null ? "" : typed;
		String password = credential(request.getPassword() == null ? "" : request.getPassword(), WealthServiceConstants.PASSWORD_MAX_LENGTH);
		String caPath = request.getCaPath() == null ? "" : request.getCaPath().trim();
		boolean enabled = request.getEnabled() == null || request.getEnabled();
		String kept = kafkaClusters.find(request.getName()).map(KafkaClusters.Cluster::password).orElse("");
		if (enabled && !kafkaClusters.isUp(new KafkaClusters.Cluster(request.getName(), servers, request.getMechanism(), username, password != null ? password : kept, caPath, true))) {
			throw new KarthiException(BaseError.CONNECTION_NOT_UP);
		}
		changeKafkaClusters(() -> kafkaClusters.put(new KafkaClusters.Cluster(request.getName(), servers, request.getMechanism(), username, password, caPath, enabled)));
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return kafkaClustersInfo();
	}

	@Override
	public KafkaClustersDto kafkaClusterDelete(KafkaClusterRequestDto request) {
		String methodName = "kafkaClusterDelete";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		if (request == null || request.getName() == null || kafkaClusters.find(request.getName()).isEmpty()) {
			throw new KarthiException(BaseError.KAFKA_CLUSTER_NOT_FOUND);
		}
		changeKafkaClusters(() -> kafkaClusters.remove(request.getName()));
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return kafkaClustersInfo();
	}

	@Override
	public KafkaClustersDto kafkaPurposeSet(KafkaPurposeRequestDto request) {
		String methodName = "kafkaPurposeSet";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		if (request == null || !KafkaClusters.PURPOSES.containsKey(request.getPurpose())) {
			throw new KarthiException(BaseError.KAFKA_CLUSTER_INVALID);
		}
		String cluster = request.getCluster() == null ? "" : request.getCluster().trim();
		if (!cluster.isEmpty() && !KafkaClusters.MAIN.equals(cluster) && kafkaClusters.find(cluster).isEmpty()) {
			throw new KarthiException(BaseError.KAFKA_CLUSTER_NOT_FOUND);
		}
		changeKafkaClusters(() -> kafkaClusters.choose(request.getPurpose(), cluster));
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return kafkaClustersInfo();
	}

	// Applies the change, then saves it; if the save fails the list and choices go back to what they were.
	private void changeKafkaClusters(Runnable change) {
		List<KafkaClusters.Cluster> before = kafkaClusters.list();
		Map<String, String> choicesBefore = kafkaClusters.choices();
		change.run();
		try {
			settings.saveKafkaClusters();
		} catch (RuntimeException e) {
			kafkaClusters.load(before, choicesBefore);
			throw e;
		}
	}

	private static boolean validCaPath(String path) {
		return path == null || path.isBlank() || KAFKA_CA_PATH.matcher(path.trim()).matches();
	}

	private KafkaClustersDto kafkaClustersInfo() {
		KafkaClustersDto dto = new KafkaClustersDto();
		for (KafkaClusters.Cluster cluster : kafkaClusters.list()) {
			KafkaClusterDto one = new KafkaClusterDto();
			one.setName(cluster.name());
			one.setServers(cluster.servers());
			one.setMechanism(cluster.mechanism());
			one.setUsername(cluster.username());
			one.setPasswordSet(!cluster.password().isEmpty());
			one.setCaPath(cluster.caPath());
			one.setEnabled(cluster.enabled());
			one.setStatus(!cluster.enabled() ? WealthServiceConstants.STATUS_OFF
					: cluster.servers().isBlank() ? WealthServiceConstants.STATUS_NOT_CONFIGURED
					: shown("cluster|" + cluster.name() + "|" + cluster.servers(), () -> kafkaClusters.isUp(cluster)) ? WealthServiceConstants.STATUS_UP : WealthServiceConstants.STATUS_DOWN);
			dto.getClusters().add(one);
		}
		KafkaClusters.PURPOSES.forEach((purpose, topic) -> {
			KafkaPurposeDto row = new KafkaPurposeDto();
			row.setPurpose(purpose);
			row.setTopic(topic);
			row.setCluster(kafkaClusters.clusterOf(purpose));
			row.setWired(java.util.Set.of(WealthServiceConstants.KAFKA_PURPOSE_MONEY, WealthServiceConstants.KAFKA_PURPOSE_TRANSACTIONS, WealthServiceConstants.KAFKA_PURPOSE_INVESTMENTS, WealthServiceConstants.KAFKA_PURPOSE_DEAD_LETTERS).contains(purpose));
			dto.getPurposes().add(row);
		});
		return dto;
	}

	@Override
	public ConnectionDto postgresGet() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		return postgresInfo();
	}

	@Override
	public ConnectionDto postgresUpdate(ConnectionRequestDto request) {
		String methodName = "postgresUpdate";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		Matcher address = parseOne(request == null ? null : request.getUrl());
		String username = username(request);
		String password = password(request);
		// change() builds a pool for the new settings, tests it and swaps it in only when it connects.
		if (!postgres.change(address.group(1), Integer.parseInt(address.group(3)), username, password)) {
			throw new KarthiException(BaseError.CONNECTION_NOT_UP);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return postgresInfo();
	}

	@Override
	public ConnectionDto postgresReset() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		postgres.reset();
		return postgresInfo();
	}

	@Override
	public ConnectionDto addressSave(ConnectionRequestDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		String key = serviceAddressKey(request);
		// The BFF to BSS address is admin only, as it is in the BFF; a role holding this screen can change the other address only.
		if (WealthServiceConstants.SETTING_BFF_TO_BSS.equals(key)) {
			requestContextService.requireAdmin();
		}
		String url = origin(request.getUrl());
		settings.saveAddress(key, url);
		return addressInfo(url);
	}

	@Override
	public JobSettingsDto jobsGet() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		return jobsInfo();
	}

	@Override
	public JobSettingsDto jobsUpdate(JobSettingsDto request) {
		String methodName = "jobsUpdate";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		JobSettings.Values values = request == null ? null
				: new JobSettings.Values(request.isEnabled(), request.getDefaultMinutes(), request.getMinutes(), request.getHolidayRuns(), request.getHolidayMinutes());
		if (!JobSettings.valid(values)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		settings.saveJobs(values);
		jobs.set(values);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return jobsInfo();
	}

	@Override
	public JobSettingsDto jobsReset() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		settings.resetJobs();
		jobs.reset();
		return jobsInfo();
	}

	@Override
	public EvidenceJobSettingsDto evidenceJobGet() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		return evidenceJobInfo();
	}

	@Override
	public EvidenceJobSettingsDto evidenceJobUpdate(EvidenceJobSettingsDto request) {
		String methodName = "evidenceJobUpdate";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		EvidenceJobSettings.Values values = request == null ? null : new EvidenceJobSettings.Values(request.isEnabled(), request.getRunHour(), request.getRunMinute());
		if (!EvidenceJobSettings.valid(values)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		settings.saveEvidenceJob(values);
		evidenceJob.set(values);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return evidenceJobInfo();
	}

	@Override
	public EvidenceJobSettingsDto evidenceJobReset() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		settings.resetEvidenceJob();
		evidenceJob.reset();
		return evidenceJobInfo();
	}

	private EvidenceJobSettingsDto evidenceJobInfo() {
		EvidenceJobSettings.Values now = evidenceJob.current();
		EvidenceJobSettingsDto dto = new EvidenceJobSettingsDto();
		dto.setEnabled(now.enabled());
		dto.setRunHour(now.runHour());
		dto.setRunMinute(now.runMinute());
		dto.setCustomised(evidenceJob.isCustomised());
		dto.setLastRunAt(evidenceJob.lastRunAt() == null ? null : evidenceJob.lastRunAt().toString());
		dto.setLastNote(evidenceJob.lastNote());
		return dto;
	}

	@Override
	public AllJobsSwitchDto allJobsGet() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		return allJobsInfo();
	}

	@Override
	public AllJobsSwitchDto allJobsUpdate(AllJobsSwitchDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		if (request == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		settings.saveAllJobs(request.isEnabled());
		allJobs.set(request.isEnabled());
		return allJobsInfo();
	}

	private AllJobsSwitchDto allJobsInfo() {
		AllJobsSwitchDto dto = new AllJobsSwitchDto();
		dto.setEnabled(allJobs.isOn());
		return dto;
	}

	@Override
	public InterestJobSettingsDto interestJobGet() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		return interestJobInfo();
	}

	@Override
	public InterestJobSettingsDto interestJobUpdate(InterestJobSettingsDto request) {
		String methodName = "interestJobUpdate";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		InterestJobSettings.Values values = request == null ? null : new InterestJobSettings.Values(request.isEnabled(), request.getRunHour(), request.getRunMinute());
		if (!InterestJobSettings.valid(values)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		settings.saveInterestJob(values);
		interestJob.set(values);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return interestJobInfo();
	}

	@Override
	public InterestJobSettingsDto interestJobReset() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		settings.resetInterestJob();
		interestJob.reset();
		return interestJobInfo();
	}

	private InterestJobSettingsDto interestJobInfo() {
		InterestJobSettings.Values now = interestJob.current();
		InterestJobSettingsDto dto = new InterestJobSettingsDto();
		dto.setEnabled(now.enabled());
		dto.setRunHour(now.runHour());
		dto.setRunMinute(now.runMinute());
		dto.setCustomised(interestJob.isCustomised());
		dto.setLastRunAt(interestJob.lastRunAt() == null ? null : interestJob.lastRunAt().toString());
		dto.setLastNote(interestJob.lastNote());
		return dto;
	}

	@Override
	public ResearchJobSettingsDto researchJobGet() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		return researchJobInfo();
	}

	@Override
	public ResearchJobSettingsDto researchJobUpdate(ResearchJobSettingsDto request) {
		String methodName = "researchJobUpdate";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		ResearchJobSettings.Values values = request == null ? null : new ResearchJobSettings.Values(request.isEnabled(), request.getIntervalHours());
		if (!ResearchJobSettings.valid(values)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		settings.saveResearchJob(values);
		researchJob.set(values);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return researchJobInfo();
	}

	@Override
	public ResearchJobSettingsDto researchJobReset() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		settings.resetResearchJob();
		researchJob.reset();
		return researchJobInfo();
	}

	private ResearchJobSettingsDto researchJobInfo() {
		ResearchJobSettings.Values now = researchJob.current();
		ResearchJobSettingsDto dto = new ResearchJobSettingsDto();
		dto.setEnabled(now.enabled());
		dto.setIntervalHours(now.intervalHours());
		dto.setCustomised(researchJob.isCustomised());
		dto.setLastRunAt(researchJob.lastRunAt() == null ? null : researchJob.lastRunAt().toString());
		dto.setLastNote(researchJob.lastNote());
		return dto;
	}

	@Override
	public DiscoveryJobSettingsDto discoveryJobGet() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		return discoveryJobInfo();
	}

	@Override
	public DiscoveryJobSettingsDto discoveryJobUpdate(DiscoveryJobSettingsDto request) {
		String methodName = "discoveryJobUpdate";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		DiscoveryJobSettings.Values values = request == null ? null : new DiscoveryJobSettings.Values(request.getMaxDebatesPerDay());
		if (!DiscoveryJobSettings.valid(values)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		settings.saveDiscoveryJob(values);
		discoveryJob.set(values);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return discoveryJobInfo();
	}

	@Override
	public DiscoveryJobSettingsDto discoveryJobReset() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		settings.resetDiscoveryJob();
		discoveryJob.reset();
		return discoveryJobInfo();
	}

	private DiscoveryJobSettingsDto discoveryJobInfo() {
		DiscoveryJobSettings.Values now = discoveryJob.current();
		DiscoveryJobSettingsDto dto = new DiscoveryJobSettingsDto();
		dto.setMaxDebatesPerDay(now.maxDebatesPerDay());
		dto.setCustomised(discoveryJob.isCustomised());
		return dto;
	}

	@Override
	public DatabaseCopyJobSettingsDto databaseCopyJobGet() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		return databaseCopyJobInfo();
	}

	@Override
	public DatabaseCopyJobSettingsDto databaseCopyJobUpdate(DatabaseCopyJobSettingsDto request) {
		String methodName = "databaseCopyJobUpdate";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		DatabaseCopyJobSettings.Values values = request == null || request.getCron() == null ? null : new DatabaseCopyJobSettings.Values(request.isEnabled(), request.getCron().trim(), request.getTarget());
		if (!DatabaseCopyJobSettings.valid(values)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		settings.saveDatabaseCopyJob(values);
		databaseCopyJob.set(values);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return databaseCopyJobInfo();
	}

	@Override
	public DatabaseCopyJobSettingsDto databaseCopyJobReset() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		settings.resetDatabaseCopyJob();
		databaseCopyJob.reset();
		return databaseCopyJobInfo();
	}

	private DatabaseCopyJobSettingsDto databaseCopyJobInfo() {
		DatabaseCopyJobSettingsDto dto = new DatabaseCopyJobSettingsDto();
		dto.setEnabled(databaseCopyJob.current().enabled());
		dto.setCron(databaseCopyJob.current().cron());
		dto.setTarget(databaseCopyJob.current().target());
		dto.setCustomised(databaseCopyJob.isCustomised());
		return dto;
	}

	@Override
	public GmailJobSettingsDto gmailJobsGet() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		return gmailJobsInfo();
	}

	@Override
	public GmailJobSettingsDto gmailJobsUpdate(GmailJobSettingsDto request) {
		String methodName = "gmailJobsUpdate";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		GmailJobSettings.Values values = request == null ? null : GmailJobSettings.of(request.isEnabled(), request.getDefaultMinutes(), request.getMinutes(), request.getStatementDefaultMinutes(), request.getStatementMinutes());
		if (!GmailJobSettings.valid(values)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		settings.saveGmailJobs(values);
		gmailJobs.set(values);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return gmailJobsInfo();
	}

	@Override
	public GmailJobSettingsDto gmailJobsReset() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		settings.resetGmailJobs();
		gmailJobs.reset();
		return gmailJobsInfo();
	}

	private GmailJobSettingsDto gmailJobsInfo() {
		GmailJobSettings.Values now = gmailJobs.current();
		GmailJobSettingsDto dto = new GmailJobSettingsDto();
		dto.setEnabled(now.enabled());
		dto.setDefaultMinutes(now.defaultMinutes());
		dto.setMinutes(now.minutes());
		dto.setStatementDefaultMinutes(now.statementDefaultMinutes());
		dto.setStatementMinutes(now.statementMinutes());
		dto.setCustomised(gmailJobs.isCustomised());
		return dto;
	}

	private JobSettingsDto jobsInfo() {
		JobSettings.Values now = jobs.current();
		JobSettingsDto dto = new JobSettingsDto();
		dto.setEnabled(now.enabled());
		dto.setDefaultMinutes(now.defaultMinutes());
		dto.setMinutes(now.minutes());
		dto.setHolidayRuns(now.holidayRuns());
		dto.setHolidayMinutes(now.holidayMinutes());
		dto.setCustomised(jobs.isCustomised());
		return dto;
	}

	@Override
	public ConnectionDto signupGet() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		return signupInfo();
	}

	@Override
	public ConnectionDto signupUpdate(ConnectionRequestDto request) {
		String methodName = "signupUpdate";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		String code = request == null ? null : request.getPassword();
		if (code == null || code.length() < WealthServiceConstants.ACCESS_CODE_MIN_LENGTH) {
			throw new KarthiException(BaseError.ACCESS_CODE_TOO_SHORT);
		}
		if (code.length() > WealthServiceConstants.PASSWORD_MAX_LENGTH || CONTROL.matcher(code).find()) {
			throw new KarthiException(BaseError.ENVIRONMENT_CREDENTIALS_INVALID);
		}
		settings.saveSignupCode(code);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return signupInfo();
	}

	@Override
	public ConnectionDto signupClose() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		settings.closeSignup();
		return signupInfo();
	}

	@Override
	public ConnectionDto signupReset() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		settings.resetSignup();
		return signupInfo();
	}

	// The state only: whether sign-up has a code to match, never the code.
	private ConnectionDto signupInfo() {
		ConnectionDto dto = new ConnectionDto();
		String state = settings.signupState();
		dto.setStatus(state);
		dto.setCustomised(!WealthServiceConstants.SIGNUP_DEPLOYED.equals(state));
		dto.setPasswordSet(!settings.signupCode(accessKey).isEmpty());
		return dto;
	}

	@Override
	public ConnectionDto pickAddress(String presentedKey, ConnectionRequestDto request) {
		// Another service, not a user: it proves itself with the shared key. With no key set on this server the call is always refused.
		if (serviceKey.isEmpty() || presentedKey == null
				|| !MessageDigest.isEqual(serviceKey.getBytes(StandardCharsets.UTF_8), presentedKey.getBytes(StandardCharsets.UTF_8))) {
			throw new KarthiException(BaseError.SERVICE_KEY_REJECTED);
		}
		String key = serviceAddressKey(request);
		return addressInfo(settings.pickAddress(key, origin(request.getUrl())));
	}

	private ConnectionDto addressInfo(String url) {
		ConnectionDto dto = new ConnectionDto();
		dto.setUrl(url);
		return dto;
	}

	// Only the two service addresses can be saved or picked this way: Redis and Kafka have their own actions and hold passwords.
	private String serviceAddressKey(ConnectionRequestDto request) {
		String key = request == null ? null : request.getKey();
		if (!WealthServiceConstants.SETTING_UI_TO_BFF.equals(key) && !WealthServiceConstants.SETTING_BFF_TO_BSS.equals(key)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return key;
	}

	// http(s)://host[:port], nothing else.
	private String origin(String text) {
		String url = text == null ? "" : text.trim().replaceAll("/+$", "");
		Matcher matcher = ORIGIN.matcher(url);
		if (!matcher.matches() || matcher.group(2).startsWith(WealthServiceConstants.LINK_LOCAL_PREFIX) || url.length() > WealthServiceConstants.ORIGIN_MAX_LENGTH) {
			throw new KarthiException(BaseError.CONNECTION_ADDRESS_INVALID);
		}
		return url;
	}

	// Set by Spring after construction; absent when no standby is configured.
	private DatabaseFailover failover;

	@Autowired(required = false)
	public void setFailover(DatabaseFailover failover) {
		this.failover = failover;
	}

	@Override
	public ConnectionDto postgresActive(ConnectionRequestDto request) {
		String methodName = "postgresActive";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		boolean on = switchValue(request);
		if (failover == null || !failover.isConfigured()) {
			if (!on) {
				throw new KarthiException(BaseError.INVALID_REQUEST);
			}
			return postgresInfo();
		}
		// Off needs a standby that is on and answering; on needs the main database to answer.
		if (!on && !standbyAnswering()) {
			throw new KarthiException(BaseError.CONNECTION_NOT_UP);
		}
		if (!failover.setPrimaryActive(on)) {
			throw new KarthiException(BaseError.CONNECTION_NOT_UP);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return postgresInfo();
	}

	@Override
	public ConnectionDto postgresStandbyActive(ConnectionRequestDto request) {
		String methodName = "postgresStandbyActive";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		boolean on = switchValue(request);
		boolean second = "second".equals(request.getKey());
		// Each standby is switched on its own: the second one works without the first being set up.
		if (failover == null || !(second ? failover.isSecondConfigured() : failover.isConfigured())) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		// The standby in use cannot be switched off.
		if (!on && failover.isOnFallback() && failover.isServingSecond() == second) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		if (second) {
			failover.setSecondActive(on);
		} else {
			failover.setStandbyActive(on);
		}
		settings.saveSwitches();
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return postgresStandbyGet();
	}

	private boolean standbyAnswering() {
		return (failover.isStandbyActive() && failover.isStandbyUp()) || (failover.isSecondActive() && failover.isSecondUp());
	}

	@Override
	public ConnectionDto postgresStandbyGet() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		ConnectionDto dto = new ConnectionDto();
		if (failover != null && failover.isSecondConfigured()) {
			dto.setSecondUrl(DatabaseFailover.hostPort(failover.url2()));
			dto.setSecondUsername(failover.username2());
			dto.setSecondServing(failover.isServingSecond());
			dto.setSecondEnabled(failover.isSecondActive());
			dto.setSecondStatus(failover.isSecondActive() ? (shown("second|" + failover.url2(), failover::isSecondUp) ? WealthServiceConstants.STATUS_UP : WealthServiceConstants.STATUS_DOWN) : WealthServiceConstants.STATUS_OFF);
		}
		if (failover == null || !failover.isConfigured()) {
			dto.setStatus(WealthServiceConstants.STATUS_NOT_CONFIGURED);
			return dto;
		}
		dto.setUrl(DatabaseFailover.hostPort(failover.url()));
		dto.setUsername(failover.username());
		dto.setPasswordSet(true);
		dto.setCustomised(failover.isOnFallback() && !failover.isServingSecond());
		dto.setEnabled(failover.isStandbyActive());
		if (!failover.isStandbyActive()) {
			dto.setStatus(WealthServiceConstants.STATUS_OFF);
			return dto;
		}
		dto.setStatus(shown("standby|" + failover.url(), failover::isStandbyUp) ? WealthServiceConstants.STATUS_UP : WealthServiceConstants.STATUS_DOWN);
		return dto;
	}

	private ConnectionDto postgresInfo() {
		ConnectionDto dto = new ConnectionDto();
		dto.setUrl(postgres.current());
		dto.setDefaultUrl(postgres.defaultAddress());
		dto.setCustomised(postgres.isCustomised());
		dto.setUsername(postgres.username());
		dto.setPasswordSet(postgres.isPasswordSet());
		boolean primaryOn = failover == null || failover.isPrimaryActive();
		dto.setEnabled(primaryOn);
		Matcher now = HOST_PORT.matcher(dto.getUrl());
		if (!primaryOn) {
			dto.setStatus(WealthServiceConstants.STATUS_OFF);
			return dto;
		}
		dto.setStatus(now.matches() && postgres.isUp(now.group(1), Integer.parseInt(now.group(3)), null, null) ? WealthServiceConstants.STATUS_UP
				: WealthServiceConstants.STATUS_DOWN);
		return dto;
	}

	// Display-only status: cached 30 s, refreshed in the background; saves and guards still probe live.
	private boolean shown(String key, BooleanSupplier check) {
		Probe p = probeCache.computeIfAbsent(key, k -> new Probe());
		long now = System.currentTimeMillis();
		if (p.at != 0 && now - p.at < STATUS_FRESH_MS) {
			return p.up;
		}
		CompletableFuture<Void> run = null;
		if (p.running.compareAndSet(false, true)) {
			run = CompletableFuture.runAsync(() -> {
				try {
					boolean up = check.getAsBoolean();
					p.up = up;
				} catch (RuntimeException e) {
					p.up = false;
				} finally {
					p.at = System.currentTimeMillis();
					p.running.set(false);
				}
			}, PROBES);
		}
		if (p.at == 0 && run != null) {
			try {
				run.get(STATUS_FIRST_WAIT_MS, TimeUnit.MILLISECONDS);
			} catch (Exception e) {
				return false;
			}
		}
		return p.up;
	}

	private ConnectionDto redisInfo() {
		ConnectionDto dto = new ConnectionDto();
		dto.setUrl(redis.current());
		dto.setDefaultUrl(redis.defaultAddress());
		dto.setCustomised(redis.isCustomised());
		dto.setUsername(redis.username());
		dto.setPasswordSet(redis.isPasswordSet());
		dto.setEnabled(redis.isFirstOn());
		if (redis.isSecondConfigured()) {
			dto.setSecondUrl(redis.secondAddress());
			dto.setSecondUsername(redis.secondUsername());
			dto.setSecondEnabled(redis.isSecondOn());
			dto.setSecondServing(redis.isServingSecond());
			dto.setSecondStatus(!redis.isSecondOn() ? WealthServiceConstants.STATUS_OFF : (redis.isSecondUp() ? WealthServiceConstants.STATUS_UP : WealthServiceConstants.STATUS_DOWN));
		}
		if (!redis.isFirstOn()) {
			dto.setStatus(WealthServiceConstants.STATUS_OFF);
		} else if (!redis.isConfigured()) {
			dto.setStatus(WealthServiceConstants.STATUS_NOT_CONFIGURED);
		} else {
			Matcher now = HOST_PORT.matcher(dto.getUrl());
			dto.setStatus(now.matches() && redis.isUp(now.group(1), Integer.parseInt(now.group(3)), null, null) ? WealthServiceConstants.STATUS_UP
					: WealthServiceConstants.STATUS_DOWN);
		}
		return dto;
	}

	private ConnectionDto kafkaInfo() {
		ConnectionDto dto = new ConnectionDto();
		dto.setUrl(kafka.current());
		dto.setDefaultUrl(kafka.defaultServers());
		dto.setCustomised(kafka.isCustomised());
		dto.setUsername(kafka.username());
		dto.setPasswordSet(kafka.isPasswordSet());
		dto.setEnabled(kafka.isEnabled());
		dto.setRefreshSeconds(kafka.refreshSeconds());
		dto.setStatus(!kafka.isEnabled() ? WealthServiceConstants.STATUS_OFF
				: !kafka.isConfigured() ? WealthServiceConstants.STATUS_NOT_CONFIGURED
				: shown("kafka|" + dto.getUrl(), () -> kafka.isUp(dto.getUrl(), null, null)) ? WealthServiceConstants.STATUS_UP : WealthServiceConstants.STATUS_DOWN);
		return dto;
	}

	// The Active / Inactive switch: the request must say true or false.
	private boolean switchValue(ConnectionRequestDto request) {
		if (request == null || request.getEnabled() == null) {
			throw new KarthiException(BaseError.PROVIDER_INVALID);
		}
		return request.getEnabled();
	}

	// Empty means keep what is set now (null); too long or with hidden characters is refused.
	private String username(ConnectionRequestDto request) {
		String text = request == null || request.getUsername() == null ? "" : request.getUsername().trim();
		return credential(text, WealthServiceConstants.USERNAME_MAX_LENGTH);
	}

	private String password(ConnectionRequestDto request) {
		return credential(request == null || request.getPassword() == null ? "" : request.getPassword(), WealthServiceConstants.PASSWORD_MAX_LENGTH);
	}

	private String credential(String text, int max) {
		if (text.isEmpty()) {
			return null;
		}
		if (text.length() > max || CONTROL.matcher(text).find()) {
			throw new KarthiException(BaseError.ENVIRONMENT_CREDENTIALS_INVALID);
		}
		return text;
	}

	// One host:port, or the BAD address error. A link-local address (cloud metadata) is never accepted.
	private Matcher parseOne(String text) {
		Matcher matcher = HOST_PORT.matcher(text == null ? "" : text.trim());
		if (!matcher.matches() || matcher.group(1).startsWith(WealthServiceConstants.LINK_LOCAL_PREFIX)) {
			throw new KarthiException(BaseError.ENVIRONMENT_ADDRESS_INVALID);
		}
		int port = Integer.parseInt(matcher.group(3));
		if (port < 1 || port > MAX_PORT) {
			throw new KarthiException(BaseError.ENVIRONMENT_ADDRESS_INVALID);
		}
		return matcher;
	}

	private String parseList(String text) {
		List<String> servers = new ArrayList<>();
		for (String part : (text == null ? "" : text).split(",")) {
			Matcher one = parseOne(part);
			servers.add(one.group(1) + ":" + one.group(3));
		}
		if (servers.size() > WealthServiceConstants.KAFKA_SERVERS_MAX) {
			throw new KarthiException(BaseError.ENVIRONMENT_ADDRESS_INVALID);
		}
		return String.join(",", servers);
	}
}
