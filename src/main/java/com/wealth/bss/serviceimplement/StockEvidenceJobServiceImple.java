package com.wealth.bss.serviceimplement;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.config.EvidenceJobSettings;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfApiUsageService;
import com.wealth.bss.nexus.service.IfNexusCacheService;
import com.wealth.bss.serviceinterface.IfBrokerSyncService;
import com.wealth.bss.serviceinterface.IfStockEvidenceJobService;
import com.wealth.bss.serviceinterface.IfStockEvidenceService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.admin.BrokerHistoryResultDto;
import com.wealth.common.model.dto.advisor.EvidenceRunDto;

@Service
public class StockEvidenceJobServiceImple implements IfStockEvidenceJobService {

	private static final KarthiLogger LOGGER = new KarthiLogger(StockEvidenceJobServiceImple.class);

	private final IfWealthConnectionDao connectionDao;
	private final IfBrokerSyncService broker;
	private final IfStockEvidenceService evidence;
	private final IfNexusCacheService nexusCache;
	private final IfApiUsageService usage;
	private final EvidenceJobSettings settings;
	private final String serviceKey;
	private final Clock clock;
	private final Executor worker;
	private final long pollMillis;
	private final long maxWaitMillis;

	@Autowired
	public StockEvidenceJobServiceImple(IfWealthConnectionDao connectionDao, IfBrokerSyncService broker, IfStockEvidenceService evidence, IfNexusCacheService nexusCache, IfApiUsageService usage,
			EvidenceJobSettings settings, @Value("${WEALTH_SERVICE_KEY:}") String serviceKey) {
		this(connectionDao, broker, evidence, nexusCache, usage, settings, serviceKey, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)),
				Executors.newSingleThreadExecutor(runnable -> {
					Thread thread = new Thread(runnable, "stock-evidence-job");
					thread.setDaemon(true);
					return thread;
				}), WealthServiceConstants.EVIDENCE_JOB_POLL_MILLIS, WealthServiceConstants.EVIDENCE_JOB_MAX_WAIT_MILLIS);
	}

	StockEvidenceJobServiceImple(IfWealthConnectionDao connectionDao, IfBrokerSyncService broker, IfStockEvidenceService evidence, IfNexusCacheService nexusCache, IfApiUsageService usage,
			EvidenceJobSettings settings, String serviceKey, Clock clock, Executor worker, long pollMillis, long maxWaitMillis) {
		this.connectionDao = connectionDao;
		this.broker = broker;
		this.evidence = evidence;
		this.nexusCache = nexusCache;
		this.usage = usage;
		this.settings = settings;
		this.serviceKey = serviceKey == null ? "" : serviceKey;
		this.clock = clock;
		this.worker = worker;
		this.pollMillis = pollMillis;
		this.maxWaitMillis = maxWaitMillis;
	}

	@Override
	public int runDue(String presentedKey) {
		if (serviceKey.isEmpty() || presentedKey == null
				|| !MessageDigest.isEqual(serviceKey.getBytes(StandardCharsets.UTF_8), presentedKey.getBytes(StandardCharsets.UTF_8))) {
			throw new KarthiException(BaseError.SERVICE_KEY_REJECTED);
		}
		EvidenceJobSettings.Values now = settings.current();
		ZonedDateTime time = ZonedDateTime.now(clock);
		boolean weekday = time.getDayOfWeek() != DayOfWeek.SATURDAY && time.getDayOfWeek() != DayOfWeek.SUNDAY;
		if (!now.enabled() || !weekday || time.getHour() * 60 + time.getMinute() < now.minuteOfDay()) {
			return 0;
		}
		// One run a day: the lock for today's date is taken once and kept for the day, so a restart or a second instance does not run it again.
		if (!nexusCache.tryLock(WealthServiceConstants.EVIDENCE_JOB_LOCK_PREFIX + time.toLocalDate(), Duration.ofHours(WealthServiceConstants.EVIDENCE_JOB_LOCK_HOURS))) {
			return 0;
		}
		worker.execute(this::runOnce);
		return 1;
	}

	// The steps, in order, on the job's own thread. Each step is on its own: a price history that cannot start (no login) does not stop the evidence collection.
	private void runOnce() {
		LOGGER.info(WealthServiceConstants.ENTERING + "stockEvidenceJob");
		String note;
		try {
			String owner = angelOneOwner();
			if (owner == null) {
				note = "Nothing ran: no admin owns the Angel One connection (Connections > Common).";
			} else {
				String[] result = new String[1];
				usage.runJob(WealthServiceConstants.USAGE_JOB_EVIDENCE, (BooleanSupplier) () -> {
					String history = historyStep(owner);
					String collected = collectStep(owner);
					result[0] = "Price history: " + history + " Evidence: " + collected;
					return !history.startsWith("Not started") && !collected.startsWith("Not started");
				});
				note = result[0] == null ? "The run did not finish." : result[0];
			}
		} catch (RuntimeException e) {
			LOGGER.warn("The stock evidence job stopped (" + e.getClass().getSimpleName() + ")");
			note = "The run stopped before it finished.";
		}
		settings.finished(Instant.now(clock), note);
		LOGGER.info(WealthServiceConstants.EXITING + "stockEvidenceJob | " + note);
	}

	// The admin who saved the Angel One connection (the owner of its row); the price history signs in with their own saved login.
	private String angelOneOwner() {
		return connectionDao.findAll().stream().filter(row -> WealthServiceConstants.BROKER_ANGEL_ONE.equals(row.getProvider())).map(WealthConnectionEntity::getOwnerUserId)
				.filter(id -> id != null && !id.isBlank()).findFirst().orElse(null);
	}

	private String historyStep(String owner) {
		try {
			BrokerHistoryResultDto result = broker.priceHistoryStartAs(owner);
			long waited = 0;
			while (result.isRunning() && waited < maxWaitMillis) {
				if (!pause()) {
					break;
				}
				waited += Math.max(pollMillis, 1L);
				result = broker.priceHistoryProgress();
			}
			return result.isRunning() ? "still running after the wait." : (result.getNote() == null ? "done." : result.getNote() + ".");
		} catch (KarthiException e) {
			return "Not started (" + e.getMessage() + ").";
		}
	}

	private String collectStep(String owner) {
		try {
			EvidenceRunDto result = evidence.collectAs(owner);
			long waited = 0;
			while (result.isRunning() && waited < maxWaitMillis) {
				if (!pause()) {
					break;
				}
				waited += Math.max(pollMillis, 1L);
				result = evidence.progress();
			}
			return result.isRunning() ? "still running after the wait." : (result.getNote() == null ? "done." : result.getNote() + ".");
		} catch (KarthiException e) {
			return "Not started (" + e.getMessage() + ").";
		}
	}

	// false when the thread was interrupted (the wait then stops).
	private boolean pause() {
		if (pollMillis <= 0) {
			return true;
		}
		try {
			Thread.sleep(pollMillis);
			return true;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}
}
