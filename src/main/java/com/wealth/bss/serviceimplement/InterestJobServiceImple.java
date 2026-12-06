package com.wealth.bss.serviceimplement;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.wealth.bss.config.InterestEngine;
import com.wealth.bss.config.InterestJobSettings;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfApiUsageService;
import com.wealth.bss.nexus.service.IfNexusCacheService;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfInterestAccrualService;
import com.wealth.bss.serviceinterface.IfInterestAccrualService.Outcome;
import com.wealth.bss.serviceinterface.IfInterestJobService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;

@Service
public class InterestJobServiceImple implements IfInterestJobService {

	private static final KarthiLogger LOGGER = new KarthiLogger(InterestJobServiceImple.class);

	private final IfInterestAccrualService accrual;
	private final IfNexusCacheService nexusCache;
	private final IfNexusReadService nexusRead;
	private final IfApiUsageService usage;
	private final InterestJobSettings settings;
	private final String serviceKey;
	private final Clock clock;
	private final Executor worker;

	@Autowired
	public InterestJobServiceImple(IfInterestAccrualService accrual, IfNexusCacheService nexusCache, IfNexusReadService nexusRead, IfApiUsageService usage,
			InterestJobSettings settings, @Value("${WEALTH_SERVICE_KEY:}") String serviceKey) {
		this(accrual, nexusCache, nexusRead, usage, settings, serviceKey, Clock.system(InterestEngine.IST), Executors.newSingleThreadExecutor(runnable -> {
			Thread thread = new Thread(runnable, "interest-job");
			thread.setDaemon(true);
			return thread;
		}));
	}

	InterestJobServiceImple(IfInterestAccrualService accrual, IfNexusCacheService nexusCache, IfNexusReadService nexusRead, IfApiUsageService usage, InterestJobSettings settings, String serviceKey,
			Clock clock, Executor worker) {
		this.settings = settings;
		this.accrual = accrual;
		this.nexusCache = nexusCache;
		this.nexusRead = nexusRead;
		this.usage = usage;
		this.serviceKey = serviceKey == null ? "" : serviceKey;
		this.clock = clock;
		this.worker = worker;
	}

	@Override
	public int runDue(String presentedKey) {
		if (serviceKey.isEmpty() || presentedKey == null
				|| !MessageDigest.isEqual(serviceKey.getBytes(StandardCharsets.UTF_8), presentedKey.getBytes(StandardCharsets.UTF_8))) {
			throw new KarthiException(BaseError.SERVICE_KEY_REJECTED);
		}
		InterestJobSettings.Values now = settings.current();
		if (!now.enabled()) {
			return 0;
		}
		ZonedDateTime time = ZonedDateTime.now(clock);
		if (time.getHour() * 60 + time.getMinute() < now.minuteOfDay()) {
			return 0;
		}
		// One run a day: the lock for today's date is taken once and kept for the day, so a restart or a second instance does not run it again.
		if (!nexusCache.tryLock(WealthServiceConstants.INTEREST_JOB_LOCK_PREFIX + time.toLocalDate(), Duration.ofHours(WealthServiceConstants.INTEREST_JOB_LOCK_HOURS))) {
			return 0;
		}
		worker.execute(this::runOnce);
		return 1;
	}

	// The nightly run also brings the mutual fund NAVs up to date; set by Spring after construction, and a failure there never touches the interest.
	private com.wealth.bss.serviceinterface.IfMutualFundService mutualFunds;

	@Autowired(required = false)
	public void setMutualFunds(com.wealth.bss.serviceinterface.IfMutualFundService mutualFunds) {
		this.mutualFunds = mutualFunds;
	}

	// The nightly run first brings the bank rates up to date (and sets up or moves the accounts that follow them), so the interest is worked out at the rate of the day. Set by Spring after
	// construction; a failure there never stops the interest.
	private com.wealth.bss.serviceinterface.IfInterestRateService rates;

	@Autowired(required = false)
	public void setRates(com.wealth.bss.serviceinterface.IfInterestRateService rates) {
		this.rates = rates;
	}

	private String rateStep() {
		if (rates == null) {
			return "";
		}
		try {
			return " " + rates.refresh();
		} catch (RuntimeException e) {
			LOGGER.warn("The bank rate step stopped (" + e.getClass().getSimpleName() + ")");
			return " Bank rates: the check stopped before it finished.";
		}
	}

	// After the interest, today's net worth is saved for every user; set by Spring after construction, and a failure there never touches the interest.
	private com.wealth.bss.serviceinterface.IfNetWorthService netWorth;

	@Autowired(required = false)
	public void setNetWorth(com.wealth.bss.serviceinterface.IfNetWorthService netWorth) {
		this.netWorth = netWorth;
	}

	// Every user with interest set up, one after the other. A user that fails does not stop the others; the run is then recorded as partly failed.
	private void runOnce() {
		LOGGER.info(WealthServiceConstants.ENTERING + "interestJob");
		usage.runJob(WealthServiceConstants.USAGE_JOB_INTEREST, (BooleanSupplier) () -> {
			boolean clean = true;
			String rateNote = rateStep();
			List<String> users = accrual.userIds();
			int rows = 0;
			for (String userId : users) {
				try {
					List<Outcome> outcomes = accrual.accrue(userId);
					for (Outcome outcome : outcomes) {
						rows += outcome.rowsWritten();
						clean &= !"failed".equals(outcome.status());
					}
					nexusRead.evict(WealthServiceConstants.NEXUS_READ_ACCOUNTS, userId);
					nexusRead.evict(WealthServiceConstants.NEXUS_READ_TRANSACTIONS, userId);
				} catch (RuntimeException e) {
					clean = false;
					LOGGER.warn("The interest job failed for one user (" + e.getClass().getSimpleName() + ")");
				}
			}
			LOGGER.info(WealthServiceConstants.EXITING + "interestJob | users=" + users.size() + " rowsWritten=" + rows);
			settings.finished(Instant.now(clock), users.size() + " users, " + rows + " rows written" + (clean ? "." : "; some accounts failed.") + rateNote);
			return clean;
		});
		if (mutualFunds != null) {
			mutualFunds.refreshNavs();
		}
		if (netWorth != null) {
			try {
				netWorth.snapshotAll();
			} catch (RuntimeException e) {
				LOGGER.warn("The net worth step stopped (" + e.getClass().getSimpleName() + ")");
			}
		}
	}
}
