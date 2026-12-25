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
import com.wealth.bss.config.DatabaseFailover;
import com.wealth.bss.config.EvidenceJobSettings;
import com.wealth.bss.config.ResearchJobSettings;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfApiUsageService;
import com.wealth.bss.nexus.service.IfNexusCacheService;
import com.wealth.bss.serviceinterface.IfBrokerSyncService;
import com.wealth.bss.serviceinterface.IfDatabaseCopyService;
import com.wealth.bss.serviceinterface.IfStockAdvisorService;
import com.wealth.bss.serviceinterface.IfStockDiscoveryService;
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
	// AI Discover takes one step at most every few minutes, and only on a tick where nothing else was due.
	private static final String DISCOVERY_LOCK = "wealth:stock-discovery";
	private static final int DISCOVERY_LOCK_MINUTES = 5;
	// A copy already running is waited out this many polls before the debates go ahead without their own copy.
	private static final int COPY_ATTEMPTS = 8;

	private final IfWealthConnectionDao connectionDao;
	private final IfBrokerSyncService broker;
	private final IfStockEvidenceService evidence;
	private final IfStockAdvisorService advisor;
	private final IfStockDiscoveryService discovery;
	private final IfNexusCacheService nexusCache;
	private final IfApiUsageService usage;
	private final EvidenceJobSettings settings;
	private final ResearchJobSettings researchSettings;
	private final IfDatabaseCopyService copy;
	private final DatabaseFailover failover;
	private final String serviceKey;
	private final Clock clock;
	private final Executor worker;
	private final long pollMillis;
	private final long maxWaitMillis;

	@Autowired
	public StockEvidenceJobServiceImple(IfWealthConnectionDao connectionDao, IfBrokerSyncService broker, IfStockEvidenceService evidence, IfStockAdvisorService advisor, IfStockDiscoveryService discovery,
			IfNexusCacheService nexusCache, IfApiUsageService usage, EvidenceJobSettings settings, ResearchJobSettings researchSettings, IfDatabaseCopyService copy, DatabaseFailover failover,
			@Value("${WEALTH_SERVICE_KEY:}") String serviceKey) {
		this(connectionDao, broker, evidence, advisor, discovery, nexusCache, usage, settings, researchSettings, copy, failover, serviceKey, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)),
				Executors.newSingleThreadExecutor(runnable -> {
					Thread thread = new Thread(runnable, "stock-evidence-job");
					thread.setDaemon(true);
					return thread;
				}), WealthServiceConstants.EVIDENCE_JOB_POLL_MILLIS, WealthServiceConstants.EVIDENCE_JOB_MAX_WAIT_MILLIS);
	}

	StockEvidenceJobServiceImple(IfWealthConnectionDao connectionDao, IfBrokerSyncService broker, IfStockEvidenceService evidence, IfStockAdvisorService advisor, IfStockDiscoveryService discovery,
			IfNexusCacheService nexusCache, IfApiUsageService usage, EvidenceJobSettings settings, ResearchJobSettings researchSettings, IfDatabaseCopyService copy, DatabaseFailover failover,
			String serviceKey, Clock clock, Executor worker, long pollMillis, long maxWaitMillis) {
		this.connectionDao = connectionDao;
		this.broker = broker;
		this.evidence = evidence;
		this.advisor = advisor;
		this.discovery = discovery;
		this.nexusCache = nexusCache;
		this.usage = usage;
		this.settings = settings;
		this.researchSettings = researchSettings;
		this.copy = copy;
		this.failover = failover;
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
		resumeStalledDebates();
		return evidenceDue();
	}

	// Every tick, whatever the job settings say: a Stock Advisor debate whose driver stopped (a restart of this server in the middle of it) is continued. Never stops the tick.
	private void resumeStalledDebates() {
		try {
			advisor.resumeStalledRuns();
		} catch (RuntimeException e) {
			LOGGER.warn("Stalled Stock Advisor runs could not be looked up (" + e.getClass().getSimpleName() + ")");
		}
	}

	// The daily evidence run, the chain for new stocks and, in free time, a step of AI Discover; nothing when the evidence job is switched off.
	private int evidenceDue() {
		EvidenceJobSettings.Values now = settings.current();
		if (!now.enabled()) {
			return 0;
		}
		ZonedDateTime time = ZonedDateTime.now(clock);
		boolean weekday = time.getDayOfWeek() != DayOfWeek.SATURDAY && time.getDayOfWeek() != DayOfWeek.SUNDAY;
		boolean dailyDue = weekday && time.getHour() * 60 + time.getMinute() >= now.minuteOfDay();
		// One run a day: the lock for today's date is taken once and kept for the day, so a restart or a second instance does not run it again.
		if (dailyDue && nexusCache.tryLock(WealthServiceConstants.EVIDENCE_JOB_LOCK_PREFIX + time.toLocalDate(), Duration.ofHours(WealthServiceConstants.EVIDENCE_JOB_LOCK_HOURS))) {
			worker.execute(this::runOnce);
			return 1;
		}
		// Whenever a stock that has no Stock Advisor run yet is held by anyone, it gets the whole chain at once, whatever the time of day.
		if (advisor.newStockCount() > 0 && nexusCache.tryLock(WealthServiceConstants.EVIDENCE_NEW_STOCKS_LOCK, Duration.ofMinutes(WealthServiceConstants.EVIDENCE_NEW_STOCKS_LOCK_MINUTES))) {
			worker.execute(this::runNewStocks);
			return 1;
		}
		// Free time: nothing else was due on this tick, so AI Discover may take a step. It is not counted as a job run.
		if (nexusCache.tryLock(DISCOVERY_LOCK, Duration.ofMinutes(DISCOVERY_LOCK_MINUTES))) {
			worker.execute(this::runDiscovery);
		}
		return 0;
	}

	// One step of AI Discover, on the job's own thread: what has finished is closed and, when a share should be looked at now, its price history and its evidence are collected and its debate
	// is started (the debate then runs in the background; a later step lists the share when it passed). The price history call covers the share because it is being looked at.
	private void runDiscovery() {
		try {
			String owner = angelOneOwner();
			if (owner == null) {
				return;
			}
			String symbol = discovery.prepareNext();
			if (symbol == null) {
				return;
			}
			LOGGER.info(WealthServiceConstants.ENTERING + "stockDiscovery | " + symbol);
			// A refusal by the broker or by NSE is not about this share. It is never written off for that: it goes back in the queue and the search waits before it asks again.
			String history = historyStep(owner);
			if (history.startsWith("Not started")) {
				discovery.waitAfterRefusedFetch(symbol, "the broker sign-in did not work");
				LOGGER.warn("AI Discover left " + symbol + " for a later try. Price history: " + history);
				return;
			}
			if (history.startsWith("Failed")) {
				discovery.waitAfterRefusedFetch(symbol, "the prices could not be fetched");
				LOGGER.warn("AI Discover left " + symbol + " for a later try. Price history: " + history);
				return;
			}
			String collected = evidence.collectOne(owner, symbol);
			if (collected.startsWith("statement refused")) {
				discovery.waitAfterRefusedFetch(symbol, "NSE refused to give the filings");
				LOGGER.warn("AI Discover left " + symbol + " for a later try. Price history: " + history + " Evidence: " + collected);
				return;
			}
			copyStep();
			String runId = discovery.startDebate(symbol, owner);
			LOGGER.info(WealthServiceConstants.EXITING + "stockDiscovery | " + symbol + " | Price history: " + history + " Evidence: " + collected + (runId == null ? ". The debate did not start." : ". The debate started."));
		} catch (RuntimeException e) {
			LOGGER.warn("The AI Discover step stopped (" + e.getClass().getSimpleName() + ")");
		}
	}

	// The news step of the one evidence job: the AI agent searches Google News for every held stock and saves the fresh headlines as unverified evidence. Skipped when its switch in Settings > Environment is off;
	// a failure here never stops the other steps. How it ended is kept for the Environment screen.
	private String newsStep() {
		if (!researchSettings.current().enabled()) {
			return "switched off.";
		}
		String note;
		try {
			int stored = advisor.researchHeldStocks();
			note = stored < 0 ? "Not run: the AI agent is not set up (Connections, provider ai-agent)." : stored + " new headlines stored.";
		} catch (RuntimeException e) {
			LOGGER.warn("The news research stopped (" + e.getClass().getSimpleName() + ")");
			note = "The step stopped before it finished.";
		}
		researchSettings.finished(Instant.now(clock), note);
		return note;
	}

	// New stocks, on the job's own thread: the price history and the evidence (each fetches only what is not stored yet), then the Stock Advisor run of each new stock, which everyone then sees.
	private void runNewStocks() {
		LOGGER.info(WealthServiceConstants.ENTERING + "stockEvidenceJob.newStocks");
		String note;
		try {
			String owner = angelOneOwner();
			if (owner == null) {
				note = "Nothing ran for the new stocks: no admin owns the Angel One connection (Connections > Common).";
			} else {
				String history = historyStep(owner);
				String collected = collectStep(owner);
				String news = newsStep();
				copyStep();
				int debated = advisor.runNewStocks();
				note = "New stocks. Price history: " + history + " Evidence: " + collected + " News: " + news + " Stock Advisor runs: " + debated + ".";
			}
		} catch (RuntimeException e) {
			LOGGER.warn("The run for the new stocks stopped (" + e.getClass().getSimpleName() + ")");
			note = "The run for the new stocks stopped before it finished.";
		}
		settings.finished(Instant.now(clock), note);
		LOGGER.info(WealthServiceConstants.EXITING + "stockEvidenceJob.newStocks | " + note);
	}

	// The steps, in order, on the job's own thread: evidence, news, prediction judging, then a fresh debate for whatever is stale. Prices are not fetched here; the Angel One fetch job already
	// stores them. Each step is on its own.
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
					String collected = collectStep(owner);
					result[0] = "Evidence: " + collected + " News: " + newsStep();
					return !collected.startsWith("Not started");
				});
				note = (result[0] == null ? "The run did not finish." : result[0]) + " " + evaluateStep() + " " + redebateStep();
			}
		} catch (RuntimeException e) {
			LOGGER.warn("The stock evidence job stopped (" + e.getClass().getSimpleName() + ")");
			note = "The run stopped before it finished.";
		}
		settings.finished(Instant.now(clock), note);
		LOGGER.info(WealthServiceConstants.EXITING + "stockEvidenceJob | " + note);
	}

	// The AI agent reads the standby, not the main: the figures just collected are copied there before a debate starts, or the agent refuses the stock for old data. Nothing is copied with no
	// standby in use or with the copy job switched off (Settings > Environment). A copy already running is waited out and a fresh one run after it. Never stops the job.
	private void copyStep() {
		try {
			if ((!failover.isConfigured() && !failover.isSecondConfigured()) || !failover.isAnyStandbyActive() || failover.isOnFallback() || !copy.pickCron(serviceKey).isEnabled()) {
				return;
			}
			if (copy.failedRecently()) {
				LOGGER.warn("The database copy failed a moment ago; the debates go ahead with what the standby already holds");
				return;
			}
			for (int attempt = 0; attempt < COPY_ATTEMPTS; attempt++) {
				if (copy.run(serviceKey) > 0) {
					return;
				}
				if (copy.failedRecently() || !pause()) {
					return;
				}
			}
			LOGGER.warn("The database copy reported nothing copied before the Stock Advisor debates; they go ahead with what the standby already holds");
		} catch (RuntimeException e) {
			LOGGER.warn("The database copy before the Stock Advisor debates stopped (" + e.getClass().getSimpleName() + ")");
		}
	}

	// A HOLD or SELL from an earlier day is re-tested against today's fresh evidence and news, same as pressing Run all by hand; a failure here never stops the steps before it.
	private String redebateStep() {
		try {
			copyStep();
			return "Redebated: " + advisor.redebateStale() + ".";
		} catch (RuntimeException e) {
			LOGGER.warn("Redebating stale Stock Advisor runs stopped (" + e.getClass().getSimpleName() + ")");
			return "Redebated: the step stopped before it finished.";
		}
	}

	// Today's fresh prices are exactly what a maturing prediction needs; judging them here, on its own, means a failure here never stops the price and evidence steps above.
	private String evaluateStep() {
		try {
			return "Predictions judged: " + advisor.evaluatePredictions() + ".";
		} catch (RuntimeException e) {
			LOGGER.warn("Judging Stock Advisor predictions stopped (" + e.getClass().getSimpleName() + ")");
			return "Predictions judged: the step stopped before it finished.";
		}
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
