package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthAccountBalanceDao;
import com.wealth.bss.common.model.dao.IfWealthAccountDao;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthInvestmentDao;
import com.wealth.bss.common.model.dao.IfWealthUserConnectionDao;
import com.wealth.bss.common.model.entity.WealthUserConnectionEntity;
import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthAccountBalanceEntity;
import com.wealth.bss.common.model.entity.WealthBrokerTradeEntity;
import com.wealth.bss.common.model.entity.WealthAccountEntity;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.common.model.entity.WealthDailyCloseEntity;
import com.wealth.bss.common.model.entity.WealthHoldingEntity;
import com.wealth.bss.common.model.entity.WealthInstrumentEntity;
import com.wealth.bss.common.model.entity.WealthPriceHistoryRowEntity;
import com.wealth.bss.common.model.entity.WealthPriceHistorySummaryEntity;
import com.wealth.bss.config.AngelOneClient;
import com.wealth.bss.config.AngelOneClient.Candle;
import com.wealth.bss.config.AngelOneClient.Credentials;
import com.wealth.bss.config.AngelOneClient.Holding;
import com.wealth.bss.config.JobSettings;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.YahooClient;
import com.wealth.bss.config.ShareChanges;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfApiUsageService;
import com.wealth.bss.nexus.service.IfNexusCacheService;
import com.wealth.bss.nexus.service.IfNexusEventService;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfBrokerSyncService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.bss.serviceinterface.IfThirdPartyService;
import com.wealth.bss.serviceinterface.IfGrowwService;
import com.wealth.bss.serviceinterface.IfIndstocksService;
import com.wealth.bss.serviceinterface.IfUpstoxService;
import com.wealth.bss.serviceinterface.IfStockListService;
import com.wealth.bss.serviceinterface.IfZerodhaService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.admin.BrokerHistoryResultDto;
import com.wealth.common.model.dto.admin.BrokerUserSaveRequestDto;
import com.wealth.common.model.dto.admin.BrokerUserStatusDto;
import com.wealth.common.model.dto.admin.ProviderRequestDto;
import com.wealth.common.model.dto.admin.ThirdPartyDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class BrokerSyncServiceImple implements IfBrokerSyncService {

	private static final KarthiLogger LOGGER = new KarthiLogger(BrokerSyncServiceImple.class);

	private final IfRequestContextService requestContextService;
	private final IfWealthConnectionDao connectionDao;
	private final IfWealthAccountDao accountDao;
	private final IfWealthInvestmentDao investmentDao;
	private final IfWealthAccountBalanceDao balanceDao;
	private final SettingsCipher cipher;
	private final AngelOneClient angelOne;
	private final YahooClient yahoo;
	private final IfThirdPartyService thirdPartyService;
	private final IfNexusCacheService nexusCache;
	private final IfNexusReadService nexusReadService;
	private final IfApiUsageService usage;
	private final IfWealthUserConnectionDao userDao;
	private final Clock clock;
	private final long historyPauseMillis;
	private final long[] historyRetryPausesMillis;
	// Where the price history fetch is (one for everyone: running, or how the last one ended). Kept in memory: after a restart the screen shows nothing running and the stored days from the data.
	private final Map<String, BrokerHistoryResultDto> historyProgress = new ConcurrentHashMap<>();
	private final Executor historyWorker;
	private final String serviceKey;
	private final JobSettings jobs;
	private final IfZerodhaService zerodha;
	private final IfUpstoxService upstox;
	private final IfIndstocksService indstocks;
	private final IfGrowwService groww;
	private final IfStockListService stockList;
	// Per user, the holdings last seen by the timed fetch (for the holiday guard). In memory: a restart starts the count again.
	private final Map<String, Run> runs = new ConcurrentHashMap<>();
	private static final String HISTORY_KEY = "all";
	private static final int TRADES_EVERY_MINUTES = 30;
	private final Map<String, Long> tradesAsked = new ConcurrentHashMap<>();
	private static final int STORE_FAILED = -1;
	private static final int STORE_SKIPPED = -2;
	// Stocks that were asked for days older than their first stored close and had none (a recent listing), so they are not asked again until the BSS restarts.
	private final java.util.Set<String> noOlderHistory = ConcurrentHashMap.newKeySet();
	// the stocks whose stored closes were looked through for a price step (once per run of the program)
	private final java.util.Set<String> stepsChecked = ConcurrentHashMap.newKeySet();
	// The prices that come from Yahoo alone (US shares): once a day from 07:00 in India, looked for every tenth minute until the day's run has begun.
	private static final int OTHER_PRICES_HOUR = 7;
	private static final int OTHER_PRICES_CHECK_MINUTES = 10;
	private static final String OTHER_PRICES_LOCK_PREFIX = "wealth:other-prices:";
	private static final int OTHER_PRICES_LOCK_HOURS = 20;
	// Yahoo's bar of a day is final only when every market it covers has closed: New York by 02:30, COMEX by 03:30 and currencies by 05:30 the next morning in India.
	private static final int OTHER_PRICES_FINAL_HOUR = 6;
	// India's most traded gold and silver ETFs, in Yahoo's form: what the owner's entered gold and silver prices follow from day to day.
	private static final String METAL_ETF_GOLD = "GOLDBEES.NS";
	private static final String METAL_ETF_SILVER = "SILVERBEES.NS";
	// Yahoo keeps hourly bars for about two years: an older day is not asked for by the hour.
	private static final int YAHOO_HOURLY_REACH_DAYS = 700;
	// A US bar is stamped when New York closed that day: 16:00 there, 01:30 or 02:30 the next morning in India.
	private static final ZoneId US_MARKET_ZONE = ZoneId.of("America/New_York");
	private static final int US_MARKET_CLOSE_HOUR = 16;
	private volatile LocalDate otherPricesDay;
	// Kafka side of the timed fetch: absent in the unit tests, and the tick then runs every task itself as before.
	@Autowired(required = false)
	private IfNexusEventService events;
	// Runs the fetches that came back from Kafka, so a slow broker call never holds up the consumer's polling.
	private final Executor fetchWorkers = Executors.newFixedThreadPool(WealthServiceConstants.BROKER_WORKERS, runnable -> {
		Thread thread = new Thread(runnable, "angel-one-fetch");
		thread.setDaemon(true);
		return thread;
	});

	@jakarta.annotation.PostConstruct
	void listen() {
		if (events != null) {
			events.onBrokerSync(this::onBrokerFetch);
		}
	}

	@Autowired
	public BrokerSyncServiceImple(IfRequestContextService requestContextService, IfWealthConnectionDao connectionDao, IfWealthAccountDao accountDao,
			IfWealthInvestmentDao investmentDao, SettingsCipher cipher, AngelOneClient angelOne, YahooClient yahoo, IfThirdPartyService thirdPartyService,
			IfNexusCacheService nexusCache, IfApiUsageService usage, IfNexusReadService nexusReadService, IfWealthAccountBalanceDao balanceDao, IfWealthUserConnectionDao userDao,
			IfZerodhaService zerodha, IfUpstoxService upstox, IfIndstocksService indstocks, IfGrowwService groww, IfStockListService stockList, JobSettings jobs, @Value("${WEALTH_SERVICE_KEY:}") String serviceKey) {
		this(requestContextService, connectionDao, accountDao, investmentDao, cipher, angelOne, yahoo, thirdPartyService, nexusCache, usage, nexusReadService, balanceDao, userDao, zerodha, upstox, indstocks, groww, stockList, jobs,
				Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)), WealthServiceConstants.BROKER_HISTORY_PAUSE_MILLIS, WealthServiceConstants.BROKER_HISTORY_RETRY_PAUSES_MILLIS,
				Executors.newSingleThreadExecutor(runnable -> {
					Thread thread = new Thread(runnable, "angel-one-history");
					thread.setDaemon(true);
					return thread;
				}), serviceKey);
	}

	BrokerSyncServiceImple(IfRequestContextService requestContextService, IfWealthConnectionDao connectionDao, IfWealthAccountDao accountDao,
			IfWealthInvestmentDao investmentDao, SettingsCipher cipher, AngelOneClient angelOne, YahooClient yahoo, IfThirdPartyService thirdPartyService,
			IfNexusCacheService nexusCache, IfApiUsageService usage, IfNexusReadService nexusReadService, IfWealthAccountBalanceDao balanceDao, IfWealthUserConnectionDao userDao,
			IfZerodhaService zerodha, IfUpstoxService upstox, IfIndstocksService indstocks, IfGrowwService groww, IfStockListService stockList, JobSettings jobs, Clock clock, long historyPauseMillis, long[] historyRetryPausesMillis, Executor historyWorker, String serviceKey) {
		this.jobs = jobs;
		this.zerodha = zerodha;
		this.upstox = upstox;
		this.indstocks = indstocks;
		this.groww = groww;
		this.stockList = stockList;
		this.serviceKey = serviceKey == null ? "" : serviceKey;
		this.historyWorker = historyWorker;
		this.clock = clock;
		this.historyPauseMillis = historyPauseMillis;
		this.historyRetryPausesMillis = historyRetryPausesMillis;
		this.userDao = userDao;
		this.balanceDao = balanceDao;
		this.nexusCache = nexusCache;
		this.nexusReadService = nexusReadService;
		this.usage = usage;
		this.requestContextService = requestContextService;
		this.connectionDao = connectionDao;
		this.accountDao = accountDao;
		this.investmentDao = investmentDao;
		this.cipher = cipher;
		this.angelOne = angelOne;
		this.yahoo = yahoo;
		this.thirdPartyService = thirdPartyService;
	}

	@Override
	public ThirdPartyDto fetchNow(ProviderRequestDto request) {
		String methodName = "fetchNow";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireAdmin();
		String provider = request == null ? null : request.getProvider();
		if (!WealthServiceConstants.BROKER_ANGEL_ONE.equals(provider)) {
			throw new KarthiException(BaseError.PROVIDER_INVALID);
		}
		WealthConnectionEntity row = connectionDao.findAll().stream().filter(r -> r.getProvider().equals(provider)).findFirst()
				.orElseThrow(() -> new KarthiException(BaseError.PROVIDER_NOT_FOUND));
		String owner = row.getOwnerUserId() == null ? RequestHeaderUtil.getUserId() : row.getOwnerUserId();
		try {
			String note = sync(row, owner, WealthServiceConstants.ACTOR_OWNER);
			LOGGER.info(WealthServiceConstants.EXITING + methodName + " | " + note);
			noted(row, note, WealthServiceConstants.ACTOR_OWNER);
			return thirdPartyService.list().stream().filter(dto -> provider.equals(dto.getProvider())).findFirst()
					.orElseThrow(() -> new KarthiException(BaseError.PROVIDER_NOT_FOUND));
		} catch (KarthiException e) {
			if (BaseError.BROKER_FETCH_FAILED.equals(e.getMessage())) {
				noted(row, "Failed: " + failureReason(e), WealthServiceConstants.ACTOR_OWNER);
			}
			throw e;
		}
	}

	// The BFF calls this once a minute with the service key. Outside the market window (weekdays 09:15-15:30 IST) it does nothing; inside, it fetches only the users whose own interval has passed
	// and who are not paused as a holiday. The nexus lock (Redis, or internal when Redis is down, rules 10a) keeps a second instance from running the same minute. Returns the users fetched.
	@Override
	public int syncDue(String presentedKey) {
		if (serviceKey.isEmpty() || presentedKey == null
				|| !MessageDigest.isEqual(serviceKey.getBytes(StandardCharsets.UTF_8), presentedKey.getBytes(StandardCharsets.UTF_8))) {
			throw new KarthiException(BaseError.SERVICE_KEY_REJECTED);
		}
		ZonedDateTime now = ZonedDateTime.now(clock);
		otherPricesDue(now);
		if (!jobs.current().enabled() || !inWindow(now) || !nexusCache.tryLock(WealthServiceConstants.BROKER_LOCK, Duration.ofSeconds(WealthServiceConstants.BROKER_TICK_LOCK_SECONDS))) {
			return 0;
		}
		int[] queued = { 0 };
		List<BooleanSupplier> tasks = dueTasks(now, queued);
		if (tasks.isEmpty()) {
			return queued[0];
		}
		LOGGER.info(WealthServiceConstants.ENTERING + "syncDue | due=" + tasks.size());
		usage.runJob(WealthServiceConstants.USAGE_JOB_BROKER_FETCH, () -> {
			boolean allWorked = true;
			for (BooleanSupplier task : tasks) {
				allWorked = task.getAsBoolean() && allWorked;
			}
			return allWorked;
		});
		return tasks.size() + queued[0];
	}

	// Once a day, on every day of the week and whatever the broker job's switch says: these prices need no broker, only an enabled Yahoo connection. The day's lock keeps a restart or a
	// second instance from running it again; it is not counted as a broker fetch.
	private void otherPricesDue(ZonedDateTime now) {
		LocalDate today = now.toLocalDate();
		if (now.getHour() < OTHER_PRICES_HOUR || today.equals(otherPricesDay) || now.getMinute() % OTHER_PRICES_CHECK_MINUTES != 0 || yahooRow() == null) {
			return;
		}
		otherPricesDay = today;
		if (nexusCache.tryLock(OTHER_PRICES_LOCK_PREFIX + today, Duration.ofHours(OTHER_PRICES_LOCK_HOURS))) {
			historyWorker.execute(() -> refreshManualAssetPrices(WealthServiceConstants.ACTOR_CRON));
		}
	}

	private static boolean inWindow(ZonedDateTime now) {
		int minute = now.getHour() * 60 + now.getMinute();
		return now.getDayOfWeek() != DayOfWeek.SATURDAY && now.getDayOfWeek() != DayOfWeek.SUNDAY
				&& minute >= WealthServiceConstants.BROKER_WINDOW_OPEN_MINUTE && minute <= WealthServiceConstants.BROKER_WINDOW_CLOSE_MINUTE;
	}

	// One task per user (or leftover shared row) that is due now. A failure is noted on that user's connection only and never stops the next one; a task is true when it worked.
	private List<BooleanSupplier> dueTasks(ZonedDateTime now, int[] queued) {
		List<BooleanSupplier> tasks = new ArrayList<>();
		WealthConnectionEntity provider = providerRow();
		if (provider != null && provider.getOwnerUserId() != null) {
			adoptShared(provider.getOwnerUserId());
		}
		if (provider != null && provider.isEnabled() && filled(provider.getBaseUrl())) {
			String baseUrl = provider.getBaseUrl();
			for (WealthUserConnectionEntity row : userDao.findByProvider(WealthServiceConstants.BROKER_ANGEL_ONE)) {
				Map<String, String> values = angelOne.readExtra(cipher.decrypt(row.getCredentialEnc()));
				if (angelOne.credentials(values.get(KEY_API), values).complete() && isDue(row.getUserId(), parseMillis(values.get(KEY_AT)), jobs.current().defaultMinutes(), now) && !backingOff(row.getUserId())) {
					if (handedToKafka(row.getUserId())) {
						queued[0]++;
					} else {
						tasks.add(userTask(baseUrl, values, row.getUserId()));
					}
				}
			}
		}
		for (WealthConnectionEntity row : connectionDao.findAll()) {
			if (WealthServiceConstants.BROKER_ANGEL_ONE.equals(row.getProvider()) && row.isEnabled() && row.isAutoFetch() && row.getOwnerUserId() != null && row.getCredentialEnc() != null
					&& userDao.find(row.getOwnerUserId(), WealthServiceConstants.BROKER_ANGEL_ONE) == null
					&& isDue(row.getOwnerUserId(), row.getLastFetchAt() == null ? 0L : row.getLastFetchAt().getTime(), jobs.current().defaultMinutes(), now)) {
				tasks.add(() -> {
					String note;
					try {
						note = sync(row, row.getOwnerUserId(), WealthServiceConstants.ACTOR_CRON);
					} catch (KarthiException e) {
						note = "Failed: " + failureReason(e);
					} catch (RuntimeException e) {
						LOGGER.warn("Broker fetch failed: " + e.getClass().getSimpleName());
						note = "Failed: the fetch could not be saved";
					}
					noted(row, note, WealthServiceConstants.ACTOR_CRON);
					return !note.startsWith("Failed");
				});
			}
		}
		tasks.addAll(zerodha.dueTasks(jobs.current().defaultMinutes()));
		tasks.addAll(upstox.dueTasks(jobs.current().defaultMinutes()));
		tasks.addAll(indstocks.dueTasks(jobs.current().defaultMinutes()));
		tasks.addAll(groww.dueTasks(jobs.current().defaultMinutes()));
		tasks.addAll(stockList.dueTasks());
		return tasks;
	}

	// One user's timed fetch: the note is saved on that user's connection; a failure only starts that user's wait and never stops another user.
	private BooleanSupplier userTask(String baseUrl, Map<String, String> values, String userId) {
		return () -> {
			String note;
			try {
				note = syncWith(baseUrl, angelOne.credentials(values.get(KEY_API), values), userId, WealthServiceConstants.ACTOR_CRON);
			} catch (KarthiException e) {
				note = "Failed: " + failureReason(e);
			} catch (RuntimeException e) {
				LOGGER.warn("Broker fetch failed for a user: " + e.getClass().getSimpleName());
				note = "Failed: the fetch could not be saved";
			}
			saveNote(userId, note);
			boolean worked = !note.startsWith("Failed");
			trackFailure(userId, worked);
			return worked;
		};
	}

	// A user whose fetch keeps failing waits 1, 2, 4 and then 8 minutes between tries, so a broker that is down is not called every minute.
	private boolean backingOff(String userId) {
		try {
			return nexusCache.get(WealthServiceConstants.BROKER_USER_FAILS + userId + ":wait") != null;
		} catch (RuntimeException e) {
			return false;
		}
	}

	private void trackFailure(String userId, boolean worked) {
		try {
			String key = WealthServiceConstants.BROKER_USER_FAILS + userId;
			if (worked) {
				nexusCache.remove(key);
				nexusCache.remove(key + ":wait");
				return;
			}
			long fails = Math.max(1, nexusCache.increment(key, Duration.ofHours(1)));
			long minutes = Math.min(1L << Math.min(fails - 1, 10), WealthServiceConstants.BROKER_USER_BACKOFF_MAX_MINUTES);
			nexusCache.put(key + ":wait", "1", Duration.ofMinutes(minutes));
		} catch (RuntimeException e) {
			LOGGER.warn("A broker fetch wait could not be kept (" + e.getClass().getSimpleName() + ")");
		}
	}

	// Sends the user's fetch to Kafka so the tick does not wait for it. True when it is queued or already running; false (nothing sent) and the tick runs it itself.
	private boolean handedToKafka(String userId) {
		if (events == null) {
			return false;
		}
		String claim = WealthServiceConstants.BROKER_USER_CLAIM + userId;
		if (!nexusCache.tryLock(claim, Duration.ofSeconds(WealthServiceConstants.BROKER_USER_CLAIM_SECONDS))) {
			return true;
		}
		if (events.publishBrokerSync(userId, userId)) {
			return true;
		}
		nexusCache.remove(claim);
		return false;
	}

	// A fetch that came back from Kafka: the consumer thread only hands it to a worker.
	private void onBrokerFetch(String userId) {
		if (userId == null || userId.isBlank()) {
			return;
		}
		fetchWorkers.execute(() -> runUserFetch(userId));
	}

	private void runUserFetch(String userId) {
		try {
			WealthConnectionEntity provider = providerRow();
			WealthUserConnectionEntity row = userDao.find(userId, WealthServiceConstants.BROKER_ANGEL_ONE);
			if (provider == null || !provider.isEnabled() || !filled(provider.getBaseUrl()) || row == null) {
				return;
			}
			Map<String, String> values = angelOne.readExtra(cipher.decrypt(row.getCredentialEnc()));
			usage.runJob(WealthServiceConstants.USAGE_JOB_BROKER_FETCH, userTask(provider.getBaseUrl(), values, userId));
		} catch (RuntimeException e) {
			LOGGER.warn("A queued broker fetch could not run (" + e.getClass().getSimpleName() + ")");
		} finally {
			nexusCache.remove(WealthServiceConstants.BROKER_USER_CLAIM + userId);
		}
	}

	// Due when the interval has passed since the last fetch (a little early counts, the tick is once a minute) and the user is not paused for today.
	private boolean isDue(String userId, long lastFetchMillis, int intervalMinutes, ZonedDateTime now) {
		Run run = runs.get(userId);
		if (run != null && run.day().equals(now.toLocalDate()) && run.paused()) {
			return false;
		}
		return now.toInstant().toEpochMilli() - lastFetchMillis >= intervalMinutes * 60_000L - WealthServiceConstants.BROKER_DUE_TOLERANCE_MILLIS;
	}

	private static long parseMillis(String value) {
		try {
			return filled(value) ? Long.parseLong(value) : 0L;
		} catch (NumberFormatException e) {
			return 0L;
		}
	}

	// Holiday guard: the same holdings in several runs spread over half an hour mean the market is not trading, so the user's fetch stops for the rest of the day.
	private void track(String userId, String signature) {
		ZonedDateTime now = ZonedDateTime.now(clock);
		long at = now.toInstant().toEpochMilli();
		runs.compute(userId, (id, old) -> {
			if (old == null || !old.day().equals(now.toLocalDate()) || !old.signature().equals(signature)) {
				return new Run(now.toLocalDate(), signature, at, 1, false);
			}
			int count = old.count() + 1;
			JobSettings.Values guard = jobs.current();
			boolean pause = count >= guard.holidayRuns() && at - old.since() >= guard.holidayMinutes() * 60_000L;
			if (pause && !old.paused()) {
				LOGGER.info("Broker fetch paused for today for a user: holdings unchanged");
			}
			return new Run(old.day(), signature, old.since(), count, pause);
		});
	}

	private static String signature(List<Holding> fetched) {
		StringBuilder text = new StringBuilder();
		for (Holding item : fetched) {
			text.append(item.symbol()).append('|').append(item.quantity()).append('|').append(item.lastPrice()).append('|').append(item.close()).append(';');
		}
		return text.toString();
	}

	// The same holdings seen since (time of the first), how many runs saw them, and whether the user is paused for the day.
	private record Run(LocalDate day, String signature, long since, int count, boolean paused) {
	}

	// Reads the holdings with the saved login and writes them to the owner's demat account; returns the note, e.g. "12 holdings, 1 closed".
	private String sync(WealthConnectionEntity row, String ownerUserId, String actor) {
		Credentials login = angelOne.credentials(cipher.decrypt(row.getCredentialEnc()), angelOne.readExtra(cipher.decrypt(row.getCredentialExtraEnc())));
		return syncWith(row.getBaseUrl(), login, ownerUserId, actor);
	}

	private String syncWith(String baseUrl, Credentials login, String ownerUserId, String actor) {
		if (!login.complete() || ownerUserId == null) {
			throw new KarthiException(BaseError.CREDENTIALS_INCOMPLETE);
		}
		List<Holding> fetched;
		BigDecimal cash;
		try {
			AngelOneClient.Portfolio portfolio = angelOne.portfolio(baseUrl, login);
			fetched = portfolio.holdings();
			cash = portfolio.cash();
		} catch (IllegalStateException e) {
			LOGGER.warn("Angel One fetch failed: " + e.getMessage());
			throw new KarthiException(BaseError.BROKER_FETCH_FAILED, e);
		}
		String accountId = demat(ownerUserId, actor);
		Timestamp now = new Timestamp(System.currentTimeMillis());
		List<WealthHoldingEntity> holdings = new ArrayList<>();
		for (Holding item : fetched) {
			if (item.quantity().signum() > 0) {
				holdings.add(holding(item, now));
			}
		}
		int[] result = investmentDao.saveBrokerHoldings(actor, accountId, WealthServiceConstants.BROKER_PRICE_SOURCE, holdings);
		saveCash(ownerUserId, accountId, cash, now, actor);
		captureTrades(baseUrl, login, ownerUserId, actor);
		if (WealthServiceConstants.ACTOR_CRON.equals(actor)) {
			track(ownerUserId, signature(fetched));
		}
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_INVESTMENTS, ownerUserId);
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_ACCOUNTS, ownerUserId);
		return result[0] + (result[0] == 1 ? " holding" : " holdings") + ", " + result[1] + " closed" + (cash == null ? WealthServiceConstants.BROKER_CASH_NOT_READ : "");
	}

	// Saves today's Angel One trades (the trade book has no older ones) and never fails the fetch. At most one ask per user every TRADES_EVERY_MINUTES.
	private void captureTrades(String baseUrl, Credentials login, String ownerUserId, String actor) {
		long now = clock.millis();
		Long last = tradesAsked.get(ownerUserId);
		if (last != null && now - last < TRADES_EVERY_MINUTES * 60_000L) {
			return;
		}
		tradesAsked.put(ownerUserId, now);
		try {
			LocalDate today = LocalDate.now(clock);
			List<WealthBrokerTradeEntity> rows = new ArrayList<>();
			for (AngelOneClient.Trade t : angelOne.trades(baseUrl, login)) {
				WealthBrokerTradeEntity row = new WealthBrokerTradeEntity();
				row.setTradeId(t.orderId() + ":" + (t.fillId().isEmpty() ? t.price().toPlainString() + ":" + t.quantity().toPlainString() : t.fillId()));
				row.setSymbol(shareSymbol(t.symbol()));
				row.setExchange(t.exchange());
				row.setSide(t.side().toLowerCase(java.util.Locale.ROOT));
				row.setQuantity(t.quantity());
				row.setPrice(t.price());
				row.setTradeDate(today);
				rows.add(row);
			}
			if (!rows.isEmpty()) {
				investmentDao.saveBrokerTrades(actor, ownerUserId, WealthServiceConstants.BROKER_ANGEL_ONE, rows);
			}
		} catch (RuntimeException e) {
			LOGGER.warn("Angel One trade book not saved: " + e.getMessage());
		}
	}

	// The cash in the trading account is kept as a reported balance of the demat account (an estimate: Angel One's figure may include margin). It is not the account's value
	// and not part of net worth; a failure here never fails the fetch. A new row is written only when the cash changed since the latest one, so a fetch every few minutes does not pile up rows.
	private void saveCash(String ownerUserId, String accountId, BigDecimal cash, Timestamp now, String actor) {
		if (cash == null) {
			return;
		}
		try {
			PaginationDto lookup = new PaginationDto();
			lookup.setUserId(ownerUserId);
			if (balanceDao.findLatestByUser(lookup).stream().anyMatch(b -> accountId.equals(b.getAccountId()) && b.getBalance() != null && b.getBalance().compareTo(cash) == 0)) {
				return;
			}
			WealthAccountBalanceEntity entity = new WealthAccountBalanceEntity();
			entity.setActor(actor);
			entity.setUserId(ownerUserId);
			entity.setAccountId(accountId);
			entity.setAsOf(now);
			entity.setBalance(cash);
			entity.setStatus(WealthServiceConstants.BALANCE_REPORTED);
			entity.setNote(WealthServiceConstants.BROKER_CASH_NOTE);
			entity.setEnteredBy(WealthServiceConstants.BROKER_PRICE_SOURCE);
			balanceDao.insert(entity);
		} catch (RuntimeException e) {
			LOGGER.warn("The Angel One cash was not saved (" + e.getClass().getSimpleName() + ")");
		}
	}

	private static final String KEY_API = "apiKey";
	private static final String KEY_AUTO = "autoFetch";
	private static final String KEY_NOTE = "fetchNote";
	private static final String KEY_AT = "fetchAt";

	private WealthConnectionEntity providerRow() {
		return connectionDao.findAll().stream().filter(r -> WealthServiceConstants.BROKER_ANGEL_ONE.equals(r.getProvider())).findFirst().orElse(null);
	}

	private String currentUser() {
		String userId = RequestHeaderUtil.getUserId();
		if (userId == null || userId.isBlank()) {
			throw new KarthiException(BaseError.PROVIDER_INVALID);
		}
		return userId;
	}

	// A login saved as the shared one is moved once to its owner's own connection (apiKey and the other values in one encrypted block), then the shared copy is emptied. Never fails the caller.
	private void adoptShared(String userId) {
		try {
			WealthConnectionEntity shared = providerRow();
			if (shared == null || !userId.equals(shared.getOwnerUserId()) || shared.getCredentialEnc() == null || userDao.find(userId, WealthServiceConstants.BROKER_ANGEL_ONE) != null) {
				return;
			}
			Map<String, String> values = new LinkedHashMap<>(angelOne.readExtra(cipher.decrypt(shared.getCredentialExtraEnc())));
			String apiKey = cipher.decrypt(shared.getCredentialEnc());
			values.put(KEY_API, apiKey == null ? "" : apiKey);
			values.put(KEY_AUTO, String.valueOf(shared.isAutoFetch()));
			if (shared.getLastFetchNote() != null) {
				values.put(KEY_NOTE, shared.getLastFetchNote());
			}
			if (shared.getLastFetchAt() != null) {
				values.put(KEY_AT, String.valueOf(shared.getLastFetchAt().getTime()));
			}
			WealthUserConnectionEntity own = new WealthUserConnectionEntity();
			own.setUserId(userId);
			own.setProvider(WealthServiceConstants.BROKER_ANGEL_ONE);
			own.setCredentialEnc(cipher.encrypt(angelOne.writeExtra(values)));
			own.setKeyHint(shared.getKeyHint());
			own.setEnabled(true);
			if (userDao.upsert(own) != null) {
				connectionDao.clearCredential(WealthServiceConstants.BROKER_ANGEL_ONE);
			}
		} catch (RuntimeException e) {
			LOGGER.warn("The shared Angel One login could not be moved (" + e.getClass().getSimpleName() + ")");
		}
	}

	private Map<String, String> userValues(String userId) {
		adoptShared(userId);
		WealthUserConnectionEntity row = userDao.find(userId, WealthServiceConstants.BROKER_ANGEL_ONE);
		return row == null ? new LinkedHashMap<>() : new LinkedHashMap<>(angelOne.readExtra(cipher.decrypt(row.getCredentialEnc())));
	}

	private void writeValues(String userId, Map<String, String> values) {
		WealthUserConnectionEntity own = new WealthUserConnectionEntity();
		own.setUserId(userId);
		own.setProvider(WealthServiceConstants.BROKER_ANGEL_ONE);
		own.setCredentialEnc(cipher.encrypt(angelOne.writeExtra(values)));
		String key = values.getOrDefault(KEY_API, "");
		own.setKeyHint(key.length() > 4 ? key.substring(key.length() - 4) : null);
		own.setEnabled(true);
		userDao.upsert(own);
	}

	// The last fetch note and time, kept in the same encrypted block; a failure here never fails the fetch.
	private void saveNote(String userId, String note) {
		try {
			WealthUserConnectionEntity row = userDao.find(userId, WealthServiceConstants.BROKER_ANGEL_ONE);
			if (row == null) {
				return;
			}
			Map<String, String> values = new LinkedHashMap<>(angelOne.readExtra(cipher.decrypt(row.getCredentialEnc())));
			values.put(KEY_NOTE, note.length() > WealthServiceConstants.FETCH_NOTE_MAX_LENGTH ? note.substring(0, WealthServiceConstants.FETCH_NOTE_MAX_LENGTH) : note);
			values.put(KEY_AT, String.valueOf(clock.millis()));
			userDao.saveCredential(userId, WealthServiceConstants.BROKER_ANGEL_ONE, cipher.encrypt(angelOne.writeExtra(values)));
		} catch (RuntimeException e) {
			LOGGER.warn("The Angel One fetch note was not kept (" + e.getClass().getSimpleName() + ")");
		}
	}

	private static boolean filled(String value) {
		return value != null && !value.isBlank();
	}

	@Override
	public BrokerUserStatusDto userStatus() {
		String userId = currentUser();
		Map<String, String> values = userValues(userId);
		WealthConnectionEntity provider = providerRow();
		WealthUserConnectionEntity row = userDao.find(userId, WealthServiceConstants.BROKER_ANGEL_ONE);
		BrokerUserStatusDto dto = new BrokerUserStatusDto();
		dto.setProviderOn(provider != null && provider.isEnabled() && filled(provider.getBaseUrl()));
		dto.setApiKeySet(filled(values.get(KEY_API)));
		dto.setClientCodeSet(filled(values.get("clientCode")));
		dto.setPinSet(filled(values.get("pin")));
		dto.setTotpSet(filled(values.get("totpSecret")));
		dto.setMacSet(filled(values.get("macAddress")));
		dto.setSaved(angelOne.credentials(values.get(KEY_API), values).complete());
		dto.setAutoFetch(dto.isSaved());
		dto.setIntervalMinutes(jobs.current().defaultMinutes());
		dto.setIntervalOptions(jobs.current().minutes());
		dto.setJobOn(jobs.current().enabled());
		dto.setStatus(row == null ? null : row.getLastStatus());
		dto.setCheckedAt(row == null ? null : row.getLastCheckedAt());
		dto.setFetchNote(values.get(KEY_NOTE));
		try {
			dto.setFetchAt(filled(values.get(KEY_AT)) ? new Timestamp(Long.parseLong(values.get(KEY_AT))) : null);
		} catch (NumberFormatException e) {
			dto.setFetchAt(null);
		}
		return dto;
	}

	@Override
	public BrokerUserStatusDto userSave(BrokerUserSaveRequestDto request) {
		String userId = currentUser();
		if (request == null || providerRow() == null) {
			throw new KarthiException(request == null ? BaseError.PROVIDER_INVALID : BaseError.PROVIDER_NOT_FOUND);
		}
		Map<String, String> values = userValues(userId);
		Map<String, String> entered = new LinkedHashMap<>();
		entered.put(KEY_API, request.getApiKey());
		entered.put("clientCode", request.getClientCode());
		entered.put("pin", request.getPin());
		entered.put("totpSecret", request.getTotpSecret());
		entered.put("macAddress", request.getMacAddress());
		for (Map.Entry<String, String> item : entered.entrySet()) {
			String value = item.getValue() == null ? "" : item.getValue().trim();
			if (value.length() > WealthServiceConstants.BROKER_VALUE_MAX || value.chars().anyMatch(c -> c < ' ' || c == 127)) {
				throw new KarthiException(BaseError.PROVIDER_INVALID);
			}
			if (!value.isEmpty()) {
				values.put(item.getKey(), value);
			}
		}
		writeValues(userId, values);
		return userStatus();
	}

	@Override
	public BrokerUserStatusDto userTest() {
		String userId = currentUser();
		Map<String, String> values = userValues(userId);
		Credentials login = angelOne.credentials(values.get(KEY_API), values);
		WealthConnectionEntity provider = providerRow();
		if (provider == null || !login.complete()) {
			throw new KarthiException(provider == null ? BaseError.PROVIDER_NOT_FOUND : BaseError.CREDENTIALS_INCOMPLETE);
		}
		boolean worked;
		try {
			angelOne.login(provider.getBaseUrl(), login);
			worked = true;
		} catch (IllegalStateException e) {
			LOGGER.warn("Angel One sign-in test failed: " + e.getMessage());
			worked = false;
		}
		userDao.saveCheck(userId, WealthServiceConstants.BROKER_ANGEL_ONE, worked ? "ok" : "failed");
		return userStatus();
	}

	@Override
	public String brokerProvider() {
		return WealthServiceConstants.BROKER_ANGEL_ONE;
	}

	@Override
	public boolean brokerConnected() {
		BrokerUserStatusDto status = userStatus();
		return status.isProviderOn() && status.isSaved();
	}

	@Override
	public void fetchHoldings() {
		userFetch();
	}

	@Override
	public String brokerNote() {
		return userStatus().getFetchNote();
	}

	@Override
	public BrokerUserStatusDto userFetch() {
		String userId = currentUser();
		Map<String, String> values = userValues(userId);
		WealthConnectionEntity provider = providerRow();
		if (provider == null || !provider.isEnabled() || !filled(provider.getBaseUrl())) {
			throw new KarthiException(BaseError.PROVIDER_NOT_FOUND);
		}
		try {
			saveNote(userId, syncWith(provider.getBaseUrl(), angelOne.credentials(values.get(KEY_API), values), userId, WealthServiceConstants.ACTOR_OWNER));
		} catch (KarthiException e) {
			if (BaseError.BROKER_FETCH_FAILED.equals(e.getMessage())) {
				saveNote(userId, "Failed: " + failureReason(e));
			}
			throw e;
		}
		return userStatus();
	}

	@Override
	public BrokerHistoryResultDto priceHistoryStart(String fromDate) {
		requestContextService.requireAdmin();
		return startHistory(currentUser(), chosenFrom(fromDate));
	}

	// The first day the admin chose, or null for the automatic window. Within the last BROKER_HISTORY_DAYS days and before today; anything else (or text that is not a date) is HISTORY_FROM_INVALID.
	private LocalDate chosenFrom(String fromDate) {
		if (fromDate == null || fromDate.isBlank()) {
			return null;
		}
		LocalDate today = LocalDate.now(clock);
		try {
			LocalDate from = LocalDate.parse(fromDate.trim());
			if (!from.isBefore(today) || from.isBefore(today.minusDays(WealthServiceConstants.BROKER_HISTORY_DAYS))) {
				throw new KarthiException(BaseError.HISTORY_FROM_INVALID);
			}
			return from;
		} catch (java.time.format.DateTimeParseException e) {
			throw new KarthiException(BaseError.HISTORY_FROM_INVALID);
		}
	}

	@Override
	public BrokerHistoryResultDto priceHistoryStartAs(String userId) {
		return startHistory(userId, null);
	}

	@Override
	public BrokerHistoryResultDto priceHistoryProgress() {
		BrokerHistoryResultDto known = historyProgress.get(HISTORY_KEY);
		if (known != null) {
			return known;
		}
		BrokerHistoryResultDto idle = new BrokerHistoryResultDto();
		fillSummary(idle);
		return idle;
	}

	private BrokerHistoryResultDto startHistory(String userId, LocalDate from) {
		Map<String, String> values = userValues(userId);
		WealthConnectionEntity provider = providerRow();
		if (provider == null || !provider.isEnabled() || !filled(provider.getBaseUrl())) {
			throw new KarthiException(BaseError.PROVIDER_NOT_FOUND);
		}
		Credentials login = angelOne.credentials(values.get(KEY_API), values);
		if (!login.complete()) {
			throw new KarthiException(BaseError.CREDENTIALS_INCOMPLETE);
		}
		String baseUrl = provider.getBaseUrl();
		// One fetch for everyone: a second press while it runs only shows the one that runs.
		boolean[] begun = { false };
		historyProgress.compute(HISTORY_KEY, (key, old) -> {
			if (old != null && old.isRunning()) {
				return old;
			}
			begun[0] = true;
			BrokerHistoryResultDto starting = new BrokerHistoryResultDto();
			starting.setRunning(true);
			return starting;
		});
		if (begun[0]) {
			historyWorker.execute(() -> runHistory(baseUrl, login, userId, from));
		}
		return historyProgress.get(HISTORY_KEY);
	}

	@Override
	public BrokerHistoryResultDto priceHistoryStatus() {
		requestContextService.requireAdmin();
		BrokerHistoryResultDto known = historyProgress.get(HISTORY_KEY);
		if (known != null) {
			return known;
		}
		BrokerHistoryResultDto idle = new BrokerHistoryResultDto();
		fillSummary(idle);
		return idle;
	}

	// The work of one price history fetch on the worker thread, as the admin who pressed. The progress is replaced after each stock; the end result (or why it stopped) stays until the next fetch.
	private void runHistory(String baseUrl, Credentials login, String userId, LocalDate chosenFrom) {
		String previous = RequestHeaderUtil.getUserId();
		RequestHeaderUtil.setUserId(userId);
		try {
			BrokerHistoryResultDto done = fetchHistory(baseUrl, login, chosenFrom);
			done.setRunning(false);
			historyProgress.put(HISTORY_KEY, done);
		} catch (KarthiException e) {
			historyProgress.put(HISTORY_KEY, stopped("Failed: " + failureReason(e)));
		} catch (RuntimeException e) {
			LOGGER.warn("Angel One price history stopped (" + e.getClass().getSimpleName() + ")");
			historyProgress.put(HISTORY_KEY, stopped("The fetch could not finish. Try again."));
		} finally {
			// the Yahoo-only prices do not need the broker: they are refreshed whether its sign-in worked or not
			refreshManualAssetPrices(WealthServiceConstants.ACTOR_OWNER);
			RequestHeaderUtil.setUserId(previous);
		}
	}

	private BrokerHistoryResultDto stopped(String note) {
		BrokerHistoryResultDto result = new BrokerHistoryResultDto();
		result.setNote(note);
		fillSummary(result);
		return result;
	}

	// What is stored for every held stock: the most days any one has and the newest close.
	private void fillSummary(BrokerHistoryResultDto result) {
		for (WealthPriceHistoryRowEntity row : investmentDao.findPriceHistoryAll(WealthServiceConstants.BROKER_PRICE_SOURCE_EOD)) {
			result.setDays(Math.max(result.getDays(), row.getDays()));
			if (row.getLastAsOf() != null && (result.getLast() == null || row.getLastAsOf().after(result.getLast()))) {
				result.setLast(row.getLastAsOf());
			}
		}
	}

	private static BrokerHistoryResultDto copyOf(BrokerHistoryResultDto from, boolean running) {
		BrokerHistoryResultDto copy = new BrokerHistoryResultDto();
		copy.setRunning(running);
		copy.setStocks(from.getStocks());
		copy.setProcessed(from.getProcessed());
		copy.setFetched(from.getFetched());
		copy.setSkipped(from.getSkipped());
		copy.setFailed(from.getFailed());
		copy.setStored(from.getStored());
		copy.setDays(from.getDays());
		copy.setLast(from.getLast());
		copy.setNote(from.getNote());
		return copy;
	}

	// One sign-in (the admin's own login), then one candle call per stock that anyone holds. A close dated today is kept only after the market's final minutes, so a half-finished day is never
	// stored. Each stock is on its own: a failure is counted and the next one goes on. Nothing from Angel One's answer is logged beyond a count.
	private BrokerHistoryResultDto fetchHistory(String baseUrl, Credentials login, LocalDate chosenFrom) {
		String token = null;
		Map<String, Holding> own = new HashMap<>();
		try {
			token = angelOne.login(baseUrl, login);
			for (Holding item : angelOne.holdingsWith(baseUrl, login, token)) {
				own.put(shareSymbol(item.symbol()), item);
			}
		} catch (IllegalStateException e) {
			// "too fast" says nothing about the sign-in details: with Yahoo to turn to the prices still come (from Yahoo alone when the sign-in itself was refused)
			if (!AngelOneClient.slowedDown(e) || yahooRow() == null) {
				LOGGER.warn("Angel One price history could not start: " + e.getMessage());
				throw new KarthiException(BaseError.BROKER_FETCH_FAILED, e);
			}
			LOGGER.warn("Angel One asked to slow down, the price history goes on " + (token == null ? "with Yahoo alone" : "without the holdings list"));
		}
		ZonedDateTime now = ZonedDateTime.now(clock);
		LocalDate today = now.toLocalDate();
		boolean todayIsFinal = !now.toLocalTime().isBefore(LocalTime.of(WealthServiceConstants.MARKET_FINAL_HOUR, WealthServiceConstants.MARKET_FINAL_MINUTE));
		LocalDate from = chosenFrom != null ? chosenFrom : today.minusDays(WealthServiceConstants.BROKER_HISTORY_DAYS);
		if (chosenFrom != null) {
			// a chosen date is a fresh ask: a stock that had nothing older before is asked again
			noOlderHistory.clear();
		}
		List<WealthInstrumentEntity> todo = new ArrayList<>(investmentDao.findHeldInstruments());
		if (todo.size() > WealthServiceConstants.BROKER_HISTORY_MAX_STOCKS) {
			todo = new ArrayList<>(todo.subList(0, WealthServiceConstants.BROKER_HISTORY_MAX_STOCKS));
		}
		BrokerHistoryResultDto result = new BrokerHistoryResultDto();
		result.setStocks(todo.size());
		historyProgress.put(HISTORY_KEY, copyOf(result, true));
		List<String> failedNames = new ArrayList<>();
		for (WealthInstrumentEntity instrument : todo) {
			int stored = storeCloses(baseUrl, login, token, instrument, own.get(instrument.getSymbol()), from, today, todayIsFinal);
			if (stored == STORE_FAILED) {
				result.setFailed(result.getFailed() + 1);
				failedNames.add(instrument.getSymbol());
			} else if (stored == STORE_SKIPPED) {
				result.setSkipped(result.getSkipped() + 1);
			} else {
				result.setFetched(result.getFetched() + 1);
				result.setStored(result.getStored() + stored);
			}
			result.setProcessed(result.getProcessed() + 1);
			historyProgress.put(HISTORY_KEY, copyOf(result, true));
			// no call was made for a stock that is up to date, so there is nothing to space out
			if (stored != STORE_SKIPPED && !pause(historyPauseMillis)) {
				break;
			}
		}
		fillSummary(result);
		result.setNote(result.getStocks() + (result.getStocks() == 1 ? " stock: " : " stocks: ") + result.getStored() + " daily closes stored"
				+ (result.getSkipped() > 0 ? ", " + result.getSkipped() + " already up to date" : "")
				+ (failedNames.isEmpty() ? "" : "; no history for " + String.join(", ", failedNames.subList(0, Math.min(5, failedNames.size()))) + (failedNames.size() > 5 ? " and more" : "") + ". Fetch again to try them again"));
		LOGGER.info("Angel One price history: " + result.getNote());
		return result;
	}

	// Prices every held US share, US ETF, gold and silver from Yahoo, since none of them come from a broker. Never fails its caller: a problem here is only logged. A US share is stored at its
	// close in its own currency with that day's USD/INR rate beside it, so its value can be converted. Gold and silver follow the price the owner last entered (see followedMetalPrice).
	private void refreshManualAssetPrices(String actor) {
		try {
			List<WealthInstrumentEntity> instruments = investmentDao.findManualPriceInstruments();
			WealthConnectionEntity row = instruments.isEmpty() ? null : yahooRow();
			if (row == null) {
				return;
			}
			String baseUrl = row.getBaseUrl();
			ZonedDateTime now = ZonedDateTime.now(clock);
			// only a finished day is stored (it is never corrected afterwards): yesterday's bar from 06:00, the day before's until then
			LocalDate lastFinal = now.toLocalDate().minusDays(now.getHour() < OTHER_PRICES_FINAL_HOUR ? 2 : 1);
			LocalDate from = lastFinal.minusDays(WealthServiceConstants.BROKER_HISTORY_BACKFILL_GAP_DAYS);
			BigDecimal[] usdToInr = { null };
			int stored = 0;
			int failed = 0;
			int kept = 0;
			for (WealthInstrumentEntity instrument : instruments) {
				try {
					if (WealthServiceConstants.INSTRUMENT_CLASS_PRECIOUS_METAL.equals(instrument.getAssetClass())) {
						Candle followed = followedMetalPrice(baseUrl, instrument, lastFinal);
						if (followed == null) {
							kept++;
						} else {
							stored += investmentDao.saveInstrumentPricesWithFx(actor, instrument.getId(), WealthServiceConstants.PRICE_SOURCE_YAHOO, List.of(closeStamp(followed.day())),
									List.of(followed.close()), java.util.Collections.singletonList(null));
						}
						continue;
					}
					Candle close = latestCandle(yahoo.dailyCloses(baseUrl, instrument.getSymbol(), from, lastFinal), lastFinal);
					BigDecimal fx = close == null || WealthServiceConstants.CURRENCY_INR.equals(instrument.getCurrency()) ? null : usdToInr(baseUrl, from, lastFinal, usdToInr);
					if (close == null || (fx == null && !WealthServiceConstants.CURRENCY_INR.equals(instrument.getCurrency()))) {
						failed++;
						continue;
					}
					Timestamp closedAt = Timestamp.from(close.day().atTime(US_MARKET_CLOSE_HOUR, 0).atZone(US_MARKET_ZONE).toInstant());
					stored += investmentDao.saveInstrumentPricesWithFx(actor, instrument.getId(), WealthServiceConstants.PRICE_SOURCE_YAHOO, List.of(closedAt), List.of(close.close()),
							java.util.Collections.singletonList(fx));
				} catch (IllegalStateException e) {
					LOGGER.warn("Yahoo price failed for one instrument: " + e.getMessage());
					failed++;
				}
			}
			LOGGER.info("Other-market prices: " + instruments.size() + (instruments.size() == 1 ? " instrument: " : " instruments: ") + stored + " stored" + (failed > 0 ? ", " + failed + " failed" : "")
					+ (kept > 0 ? ", " + kept + " kept as entered (nothing newer to follow)" : ""));
		} catch (RuntimeException e) {
			LOGGER.warn("Other-market prices could not be refreshed (" + e.getClass().getSimpleName() + ")");
		}
	}

	// Gold or silver per gram: the price the owner last entered, moved by as much as India's gold (or silver) ETF has moved since the day it was entered. That keeps the provider's own
	// level (import duty and its margin are already in the entered price, which a futures price is 15-20% under) and needs no weight or duty figure. A new entry is the new starting point.
	// null when there is nothing to follow yet: no entered price, a metal that is neither, or no finished ETF day after the entry. The day of the returned candle is the ETF's day.
	private Candle followedMetalPrice(String baseUrl, WealthInstrumentEntity instrument, LocalDate lastFinal) {
		String text = (instrument.getSymbol() + " " + (instrument.getName() == null ? "" : instrument.getName())).toUpperCase(Locale.ROOT);
		String etf = text.contains("GOLD") ? METAL_ETF_GOLD : text.contains("SILVER") ? METAL_ETF_SILVER : null;
		List<WealthDailyCloseEntity> entries = etf == null ? List.of() : investmentDao.findDailyCloses(instrument.getId(), WealthServiceConstants.PRICE_SOURCE_MANUAL);
		if (entries.isEmpty()) {
			return null;
		}
		WealthDailyCloseEntity entered = entries.get(entries.size() - 1);
		LocalDate enteredDay = entered.getAsOf().toInstant().atZone(clock.getZone()).toLocalDate();
		if (!enteredDay.isBefore(lastFinal)) {
			return null;
		}
		List<Candle> candles = yahoo.dailyCloses(baseUrl, etf, enteredDay.minusDays(WealthServiceConstants.BROKER_HISTORY_BACKFILL_GAP_DAYS), lastFinal);
		Candle then = closeOnOrBefore(baseUrl, etf, candles, enteredDay);
		Candle latest = then == null ? null : closeOnOrBefore(baseUrl, etf, candles, lastFinal);
		if (then == null || latest == null || !latest.day().isAfter(then.day())) {
			return null;
		}
		return new Candle(latest.day(), entered.getPrice().multiply(latest.close()).divide(then.close(), 4, java.math.RoundingMode.HALF_UP));
	}

	// The ETF's close on that day, else on the nearest day before it. Yahoo's daily bars sometimes leave out a day the market was open, while its hourly bars still have it: a day with no
	// daily bar is asked for by the hour before an older close stands in for it, or the move of that missing day would be counted twice. A refusal fails the instrument (nothing is stored).
	private Candle closeOnOrBefore(String baseUrl, String etf, List<Candle> candles, LocalDate day) {
		Candle daily = latestCandle(candles, day);
		if ((daily != null && daily.day().equals(day)) || day.isBefore(LocalDate.now(clock).minusDays(YAHOO_HOURLY_REACH_DAYS))) {
			return daily;
		}
		BigDecimal traded = yahoo.lastTradeOfDay(baseUrl, etf, day);
		return traded == null ? daily : new Candle(day, traded);
	}

	// The newest finished USD/INR close, asked for once per run and kept in cached[0] for every instrument after the first that needs it.
	private BigDecimal usdToInr(String baseUrl, LocalDate from, LocalDate lastFinal, BigDecimal[] cached) {
		if (cached[0] == null) {
			Candle rate = latestCandle(yahoo.dailyCloses(baseUrl, WealthServiceConstants.YAHOO_SYMBOL_USD_INR, from, lastFinal), lastFinal);
			cached[0] = rate == null ? null : rate.close();
		}
		return cached[0];
	}

	private Timestamp closeStamp(LocalDate day) {
		return Timestamp.from(day.atTime(WealthServiceConstants.MARKET_CLOSE_STAMP_HOUR, WealthServiceConstants.MARKET_CLOSE_STAMP_MINUTE).atZone(clock.getZone()).toInstant());
	}

	// The newest candle of a finished day (none after lastFinal: Yahoo adds the day that is still trading), or null when there is none.
	private static Candle latestCandle(List<Candle> candles, LocalDate lastFinal) {
		Candle best = null;
		for (Candle candle : candles) {
			if (!candle.day().isAfter(lastFinal) && (best == null || candle.day().isAfter(best.day()))) {
				best = candle;
			}
		}
		return best;
	}

	// The enabled Yahoo connection with an address, or null: without one nothing is ever asked of Yahoo.
	private WealthConnectionEntity yahooRow() {
		return connectionDao.findAll().stream().filter(r -> WealthServiceConstants.PRICE_SOURCE_YAHOO.equals(r.getProvider()) && r.isEnabled() && r.getBaseUrl() != null && !r.getBaseUrl().isBlank())
				.findFirst().orElse(null);
	}

	// The closes of one share saved, only the days not stored yet: how many were new, STORE_SKIPPED when it is already up to date (no call to Angel One), or STORE_FAILED when Angel One has no token
	// for it, it has no history at all or Angel One refused. A stock with enough days stored gets the days after its newest close, and the older days before its first stored close when its history does not
	// reach back to the start of the window yet (asked once: a stock that has nothing older, such as a recent listing, is not asked again). One with few (or none) gets the full range. The token comes
	// from the signed-in login's own holdings (own) when the stock is there, else from Angel One's search.
	private int storeCloses(String baseUrl, Credentials login, String token, WealthInstrumentEntity instrument, Holding own, LocalDate from, LocalDate today, boolean todayIsFinal) {
		String instrumentId = instrument.getId();
		WealthPriceHistorySummaryEntity have = investmentDao.findPriceHistoryByInstrument(instrumentId, WealthServiceConstants.BROKER_PRICE_SOURCE_EOD);
		boolean enough = have != null && have.getLastAsOf() != null && have.getDays() >= WealthServiceConstants.BROKER_HISTORY_MIN_DAYS;
		LocalDate first = have == null || have.getFirstAsOf() == null ? null : have.getFirstAsOf().toInstant().atZone(clock.getZone()).toLocalDate();
		boolean older = enough && first != null && first.isAfter(from.plusDays(WealthServiceConstants.BROKER_HISTORY_BACKFILL_GAP_DAYS)) && !noOlderHistory.contains(instrumentId);
		LocalDate start = from;
		boolean upToDate = false;
		if (enough) {
			LocalDate last = have.getLastAsOf().toInstant().atZone(clock.getZone()).toLocalDate();
			if (!last.isBefore(latestTradingDay(today, todayIsFinal))) {
				upToDate = true;
			} else {
				start = last.plusDays(1);
			}
		}
		List<WealthDailyCloseEntity> closes = enough && (!upToDate || !stepsChecked.contains(instrumentId))
				? investmentDao.findDailyCloses(instrumentId, WealthServiceConstants.BROKER_PRICE_SOURCE_EOD) : List.of();
		if (enough && !stepsChecked.contains(instrumentId)) {
			if (ShareChanges.steps(closes.stream().mapToDouble(close -> close.getPrice().doubleValue()).toArray(), 1, WealthServiceConstants.BROKER_HISTORY_STEP_TIMES)) {
				// old and new prices of a share that was split may have been joined: the history is read again once, and a real fall comes back the same
				int again = readAgain(baseUrl, login, token, instrument, own, closes, from, today, todayIsFinal);
				if (again != STORE_FAILED) {
					stepsChecked.add(instrumentId);
				}
				return again;
			}
			stepsChecked.add(instrumentId);
		}
		if (upToDate && !older) {
			return STORE_SKIPPED;
		}
		int stored = 0;
		if (!upToDate) {
			if (enough && !closes.isEmpty()) {
				List<Candle> fresh = readRange(baseUrl, login, token, instrument, own, start.minusDays(WealthServiceConstants.BROKER_HISTORY_OVERLAP_DAYS), today, true);
				if (fresh == null) {
					return STORE_FAILED;
				}
				if (repriced(closes, fresh)) {
					LOGGER.info("The price history was re-priced by its source (a split or bonus), all of it is read again | symbol=" + instrument.getSymbol());
					return readAgain(baseUrl, login, token, instrument, own, closes, from, today, todayIsFinal);
				}
				LocalDate firstNew = start;
				stored = save(instrumentId, fresh.stream().filter(candle -> !candle.day().isBefore(firstNew)).toList(), today, todayIsFinal, true, false);
			} else {
				stored = storeRange(baseUrl, login, token, instrument, own, start, today, today, todayIsFinal, enough);
			}
			if (stored == STORE_FAILED) {
				return STORE_FAILED;
			}
		}
		if (older) {
			// the days before the first stored close; a failure here does not fail the stock, it is asked again next time
			int added = storeRange(baseUrl, login, token, instrument, own, from, first.minusDays(1), today, todayIsFinal, true);
			if (added == 0) {
				noOlderHistory.add(instrumentId);
			} else if (added > 0) {
				stored += added;
			}
		}
		return stored;
	}

	// The whole history again, in place of the stored one. Nothing is written when the source gives less than half of the days stored: a part of a history must not push out a whole one.
	private int readAgain(String baseUrl, Credentials login, String token, WealthInstrumentEntity instrument, Holding own, List<WealthDailyCloseEntity> closes, LocalDate from, LocalDate today,
			boolean todayIsFinal) {
		LocalDate first = closes.get(0).getAsOf().toInstant().atZone(clock.getZone()).toLocalDate();
		LocalDate askFrom = first.isBefore(from) ? first : from;
		List<Candle> all = readRange(baseUrl, login, token, instrument, own, askFrom, today, false);
		if (all == null || all.size() < closes.size() / 2) {
			LOGGER.warn("The price history could not be read again in full | symbol=" + instrument.getSymbol() + " days=" + (all == null ? 0 : all.size()));
			return STORE_FAILED;
		}
		return save(instrument.getId(), all, today, todayIsFinal, false, true);
	}

	// True when a stored day read again has another close: the source then re-priced its whole history.
	static boolean repriced(List<WealthDailyCloseEntity> stored, List<Candle> fresh) {
		Map<LocalDate, Double> known = new HashMap<>();
		for (WealthDailyCloseEntity close : stored.subList(Math.max(0, stored.size() - 2 * WealthServiceConstants.BROKER_HISTORY_OVERLAP_DAYS), stored.size())) {
			known.put(close.getAsOf().toInstant().atZone(ZoneId.of(WealthServiceConstants.BROKER_ZONE)).toLocalDate(), close.getPrice().doubleValue());
		}
		for (Candle candle : fresh) {
			Double before = known.get(candle.day());
			if (before != null && Math.abs(candle.close().doubleValue() / before - 1) > WealthServiceConstants.BROKER_HISTORY_REPRICED) {
				return true;
			}
		}
		return false;
	}

	// One range of daily closes asked for and saved: how many were stored, 0 when there were none (when emptyIsFine), or STORE_FAILED. today and todayIsFinal keep a half-finished day out.
	private int storeRange(String baseUrl, Credentials login, String token, WealthInstrumentEntity instrument, Holding own, LocalDate askFrom, LocalDate askTo, LocalDate today, boolean todayIsFinal,
			boolean emptyIsFine) {
		List<Candle> candles = readRange(baseUrl, login, token, instrument, own, askFrom, askTo, emptyIsFine);
		return candles == null ? STORE_FAILED : save(instrument.getId(), candles, today, todayIsFinal, emptyIsFine, false);
	}

	// The daily closes of one range from Angel One, or from Yahoo when Angel One does not give them; null when neither did.
	private List<Candle> readRange(String baseUrl, Credentials login, String token, WealthInstrumentEntity instrument, Holding own, LocalDate askFrom, LocalDate askTo, boolean emptyIsFine) {
		String symbol = instrument.getSymbol();
		String exchange = own != null && own.exchange() != null && !own.exchange().isBlank() ? own.exchange()
				: instrument.getExchange() == null || instrument.getExchange().isBlank() ? WealthServiceConstants.EXCHANGE_NSE : instrument.getExchange();
		String symbolToken = own != null && own.token() != null && !own.token().isBlank() ? own.token() : null;
		WealthConnectionEntity yahooRow = yahooRow();
		List<Candle> candles = null;
		try {
			// no token: the sign-in was refused as too fast, so Angel One is not asked at all
			if (token != null && symbolToken == null) {
				symbolToken = angelOne.shareToken(baseUrl, login, token, exchange, symbol);
			}
			if (token != null && symbolToken != null) {
				String useToken = symbolToken;
				Supplier<List<Candle>> ask = () -> angelOne.dailyCloses(baseUrl, login, token, exchange, useToken, askFrom, askTo);
				// with Yahoo to turn to, a refusal is not waited out: a throttled Angel One stays shut for hours, and the waits only hold up whoever is waiting for the prices
				candles = yahooRow == null ? withRetries(ask, symbol) : ask.get();
			}
		} catch (IllegalStateException e) {
			LOGGER.warn("Angel One candles failed for one stock: " + e.getMessage());
		}
		// no token, a refusal, or no history at all where there should be some: Yahoo is asked for the same days
		if ((candles == null || (candles.isEmpty() && !emptyIsFine)) && yahooRow != null) {
			candles = yahooCloses(yahooRow, symbol, exchange, askFrom, askTo);
			if (candles.isEmpty()) {
				return null;
			}
		}
		return candles;
	}

	// Saves the finished days among the candles; replace = in place of every stored day.
	private int save(String instrumentId, List<Candle> candles, LocalDate today, boolean todayIsFinal, boolean emptyIsFine, boolean replace) {
		List<Timestamp> asOf = new ArrayList<>();
		List<BigDecimal> prices = new ArrayList<>();
		for (Candle candle : candles) {
			if (candle.day().isAfter(today) || (candle.day().equals(today) && !todayIsFinal)) {
				continue;
			}
			asOf.add(Timestamp.from(candle.day().atTime(WealthServiceConstants.MARKET_CLOSE_STAMP_HOUR, WealthServiceConstants.MARKET_CLOSE_STAMP_MINUTE).atZone(clock.getZone()).toInstant()));
			prices.add(candle.close());
		}
		if (asOf.isEmpty()) {
			// a stock that has its history and got nothing new simply had no trading day since (a holiday); one with no history at all has none to give
			return emptyIsFine ? 0 : STORE_FAILED;
		}
		return replace ? investmentDao.replaceInstrumentPrices(WealthServiceConstants.ACTOR_OWNER, instrumentId, WealthServiceConstants.BROKER_PRICE_SOURCE_EOD, asOf, prices)
				: investmentDao.saveInstrumentPrices(WealthServiceConstants.ACTOR_OWNER, instrumentId, WealthServiceConstants.BROKER_PRICE_SOURCE_EOD, asOf, prices);
	}

	// Yahoo's daily closes for the same range, used only when Angel One did not give the stock's; an empty list (never a thrown error) when Yahoo has none for the range or refuses,
	// so a failure here never changes the caller's own STORE_FAILED reason.
	private List<Candle> yahooCloses(WealthConnectionEntity row, String symbol, String exchange, LocalDate askFrom, LocalDate askTo) {
		String yahooSymbol = symbol + (WealthServiceConstants.EXCHANGE_BSE.equalsIgnoreCase(exchange) ? WealthServiceConstants.YAHOO_SUFFIX_BSE : WealthServiceConstants.YAHOO_SUFFIX_NSE);
		try {
			return yahoo.dailyCloses(row.getBaseUrl(), yahooSymbol, askFrom, askTo);
		} catch (IllegalStateException e) {
			LOGGER.warn("Yahoo candles failed for one stock: " + e.getMessage());
			return List.of();
		}
	}

	// The newest day a close can exist for: today once the market's final minutes have passed on a weekday, else the weekday before. Holidays are not known here: the one call a
	// holiday costs just comes back empty.
	private static LocalDate latestTradingDay(LocalDate today, boolean todayIsFinal) {
		LocalDate day = todayIsFinal ? today : today.minusDays(1);
		while (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) {
			day = day.minusDays(1);
		}
		return day;
	}

	// A rate limit ("too many requests", "exceeding access rate") is tried again after each pause; any other refusal is final at once.
	private <T> T withRetries(Supplier<T> call, String symbol) {
		for (int attempt = 0;; attempt++) {
			try {
				return call.get();
			} catch (IllegalStateException e) {
				String reason = e.getMessage() == null ? "" : e.getMessage().toLowerCase(Locale.ROOT);
				boolean limited = reason.contains("rate") || reason.contains("too many") || reason.contains("exceed") || reason.contains("slow down");
				if (!limited || attempt >= historyRetryPausesMillis.length || !pause(historyRetryPausesMillis[attempt])) {
					throw e;
				}
				LOGGER.warn("Angel One asked to slow down at " + symbol + "; trying again (" + (attempt + 1) + ")");
			}
		}
	}

	// false when the thread was interrupted (the fetch then stops).
	private static boolean pause(long millis) {
		if (millis <= 0) {
			return true;
		}
		try {
			Thread.sleep(millis);
			return true;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	// NSE and BSE symbols come as RELIANCE-EQ; the share is stored as RELIANCE.
	private static String shareSymbol(String tradingSymbol) {
		String symbol = tradingSymbol.toUpperCase(Locale.ROOT);
		return symbol.endsWith(WealthServiceConstants.BROKER_EQUITY_SUFFIX) ? symbol.substring(0, symbol.length() - WealthServiceConstants.BROKER_EQUITY_SUFFIX.length()) : symbol;
	}

	@Override
	public BrokerUserSaveRequestDto userValuesShown() {
		Map<String, String> values = userValues(currentUser());
		BrokerUserSaveRequestDto dto = new BrokerUserSaveRequestDto();
		dto.setApiKey(values.get(KEY_API));
		dto.setClientCode(values.get("clientCode"));
		dto.setPin(values.get("pin"));
		dto.setTotpSecret(values.get("totpSecret"));
		dto.setMacAddress(values.get("macAddress"));
		return dto;
	}

	@Override
	public boolean userRemove() {
		return userDao.delete(currentUser(), WealthServiceConstants.BROKER_ANGEL_ONE);
	}

	// The owner's Angel One demat account, created on the first fetch.
	private String demat(String ownerUserId, String actor) {
		PaginationDto lookup = new PaginationDto();
		lookup.setUserId(ownerUserId);
		return accountDao.findByUser(lookup).stream().filter(a -> WealthServiceConstants.BROKER_ACCOUNT_KEY.equals(a.getAccountKey())).findFirst()
				.map(WealthAccountEntity::getId).orElseGet(() -> {
					WealthAccountEntity entity = new WealthAccountEntity();
					entity.setActor(actor);
					entity.setUserId(ownerUserId);
					entity.setAccountKey(WealthServiceConstants.BROKER_ACCOUNT_KEY);
					entity.setBankName(WealthServiceConstants.BROKER_BANK_NAME);
					entity.setAccountName(WealthServiceConstants.BROKER_ACCOUNT_NAME);
					entity.setSubtypeCode(WealthServiceConstants.BROKER_SUBTYPE);
					entity.setCurrency(WealthServiceConstants.CURRENCY_INR);
					WealthAccountEntity created = accountDao.insert(entity);
					return created == null ? accountDao.findByUser(lookup).stream().filter(a -> WealthServiceConstants.BROKER_ACCOUNT_KEY.equals(a.getAccountKey()))
							.findFirst().orElseThrow(() -> new KarthiException(BaseError.WEALTH_ACCOUNT_NOT_FOUND)).getId() : created.getId();
				});
	}

	// NSE and BSE symbols carry the old-app Yahoo form (LT.NS, LT.BO) so the price job can pick them up; an existing instrument is never changed.
	private WealthHoldingEntity holding(Holding item, Timestamp now) {
		String symbol = shareSymbol(item.symbol());
		WealthInstrumentEntity share = new WealthInstrumentEntity();
		share.setAssetClass(WealthServiceConstants.INSTRUMENT_CLASS_INDIAN_EQUITY);
		share.setSymbol(symbol);
		share.setName(symbol);
		share.setCurrency(WealthServiceConstants.CURRENCY_INR);
		share.setUnit(WealthServiceConstants.INSTRUMENT_UNIT_SHARE);
		share.setPriceSource(WealthServiceConstants.PRICE_SOURCE_YAHOO);
		share.setPriceSourceSymbol(symbol + (WealthServiceConstants.EXCHANGE_BSE.equalsIgnoreCase(item.exchange()) ? WealthServiceConstants.YAHOO_SUFFIX_BSE : WealthServiceConstants.YAHOO_SUFFIX_NSE));
		share.setIsin(blankToNull(item.isin()));
		share.setExchange(blankToNull(item.exchange()));
		WealthHoldingEntity holding = new WealthHoldingEntity();
		holding.setInstrument(share);
		holding.setQuantity(item.quantity());
		holding.setInvestedValue(item.quantity().multiply(item.averagePrice()).max(BigDecimal.ZERO));
		holding.setAsOf(now);
		holding.setLastPrice(item.lastPrice());
		holding.setProduct(blankToNull(item.product()));
		holding.setT1Quantity(nonNegative(item.t1Quantity()));
		holding.setCollateralQuantity(nonNegative(item.collateralQuantity()));
		holding.setHaircut(item.haircut());
		holding.setBrokerClose(nonNegative(item.close()));
		holding.setBrokerPnl(item.profitAndLoss());
		holding.setBrokerPnlPercent(item.pnlPercent());
		return holding;
	}

	private static String blankToNull(String text) {
		return text == null || text.isBlank() ? null : text.trim();
	}

	// The table refuses a negative quantity or close, so a negative value from the broker is left empty.
	private static BigDecimal nonNegative(BigDecimal value) {
		return value == null || value.signum() < 0 ? null : value;
	}

	private WealthConnectionEntity noted(WealthConnectionEntity row, String note, String actor) {
		WealthConnectionEntity result = new WealthConnectionEntity();
		result.setActor(actor);
		result.setProvider(row.getProvider());
		result.setLastFetchNote(note.length() > WealthServiceConstants.FETCH_NOTE_MAX_LENGTH ? note.substring(0, WealthServiceConstants.FETCH_NOTE_MAX_LENGTH) : note);
		WealthConnectionEntity saved = connectionDao.saveFetchResult(result);
		return saved == null ? row : saved;
	}

	// The broker's own short reason when there is one (it never holds a secret); otherwise a fixed text for the error code.
	private static String failureReason(KarthiException e) {
		if (e.getCause() != null && e.getCause().getMessage() != null) {
			return e.getCause().getMessage();
		}
		return BaseError.CREDENTIALS_INCOMPLETE.equals(e.getMessage()) ? "the login details are incomplete" : "the fetch could not be done";
	}
}
