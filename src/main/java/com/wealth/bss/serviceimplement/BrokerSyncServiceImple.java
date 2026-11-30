package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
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
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthAccountBalanceDao;
import com.wealth.bss.common.model.dao.IfWealthAccountDao;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthInvestmentDao;
import com.wealth.bss.common.model.dao.IfWealthUserConnectionDao;
import com.wealth.bss.common.model.entity.WealthUserConnectionEntity;
import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthAccountBalanceEntity;
import com.wealth.bss.common.model.entity.WealthAccountEntity;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.common.model.entity.WealthHoldingEntity;
import com.wealth.bss.common.model.entity.WealthInstrumentEntity;
import com.wealth.bss.common.model.entity.WealthPriceHistoryRowEntity;
import com.wealth.bss.common.model.entity.WealthPriceHistorySummaryEntity;
import com.wealth.bss.config.AngelOneClient;
import com.wealth.bss.config.AngelOneClient.Candle;
import com.wealth.bss.config.AngelOneClient.Credentials;
import com.wealth.bss.config.AngelOneClient.Holding;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfApiUsageService;
import com.wealth.bss.nexus.service.IfNexusCacheService;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfBrokerSyncService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.bss.serviceinterface.IfThirdPartyService;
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
	private static final String HISTORY_KEY = "all";
	private static final int STORE_FAILED = -1;
	private static final int STORE_SKIPPED = -2;

	@Autowired
	public BrokerSyncServiceImple(IfRequestContextService requestContextService, IfWealthConnectionDao connectionDao, IfWealthAccountDao accountDao,
			IfWealthInvestmentDao investmentDao, SettingsCipher cipher, AngelOneClient angelOne, IfThirdPartyService thirdPartyService,
			IfNexusCacheService nexusCache, IfApiUsageService usage, IfNexusReadService nexusReadService, IfWealthAccountBalanceDao balanceDao, IfWealthUserConnectionDao userDao) {
		this(requestContextService, connectionDao, accountDao, investmentDao, cipher, angelOne, thirdPartyService, nexusCache, usage, nexusReadService, balanceDao, userDao,
				Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)), WealthServiceConstants.BROKER_HISTORY_PAUSE_MILLIS, WealthServiceConstants.BROKER_HISTORY_RETRY_PAUSES_MILLIS,
				Executors.newSingleThreadExecutor(runnable -> {
					Thread thread = new Thread(runnable, "angel-one-history");
					thread.setDaemon(true);
					return thread;
				}));
	}

	BrokerSyncServiceImple(IfRequestContextService requestContextService, IfWealthConnectionDao connectionDao, IfWealthAccountDao accountDao,
			IfWealthInvestmentDao investmentDao, SettingsCipher cipher, AngelOneClient angelOne, IfThirdPartyService thirdPartyService,
			IfNexusCacheService nexusCache, IfApiUsageService usage, IfNexusReadService nexusReadService, IfWealthAccountBalanceDao balanceDao, IfWealthUserConnectionDao userDao,
			Clock clock, long historyPauseMillis, long[] historyRetryPausesMillis, Executor historyWorker) {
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

	// 18:30 IST on weekdays. A Redis lock keeps a second instance from running it as well (the internal lock when Redis is off or down; the run is safe to repeat).
	@Override
	@Scheduled(cron = WealthServiceConstants.BROKER_FETCH_CRON, zone = WealthServiceConstants.BROKER_ZONE)
	public void runDaily() {
		usage.runJob(WealthServiceConstants.USAGE_JOB_BROKER_FETCH, this::dailyRun);
	}

	// The daily fetch itself, counted as one run of the job "broker-fetch". True when it worked: every row was fetched, or another instance had the lock.
	private boolean dailyRun() {
		String methodName = "runDaily";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		if (!lock()) {
			LOGGER.info("Daily broker fetch skipped: another instance has it");
			return true;
		}
		WealthConnectionEntity shared = providerRow();
		if (shared != null && shared.getOwnerUserId() != null) {
			adoptShared(shared.getOwnerUserId());
		}
		boolean allWorked = dailyUsers();
		List<WealthConnectionEntity> rows = new ArrayList<>(connectionDao.findAll().stream().filter(r -> WealthServiceConstants.BROKER_ANGEL_ONE.equals(r.getProvider())
				&& r.isEnabled() && r.isAutoFetch() && r.getOwnerUserId() != null && r.getCredentialEnc() != null && userDao.find(r.getOwnerUserId(), WealthServiceConstants.BROKER_ANGEL_ONE) == null).toList());
		for (WealthConnectionEntity row : rows) {
			String note;
			try {
				note = sync(row, row.getOwnerUserId(), WealthServiceConstants.ACTOR_CRON);
			} catch (KarthiException e) {
				note = "Failed: " + failureReason(e);
			} catch (RuntimeException e) {
				LOGGER.warn("Daily broker fetch failed: " + e.getClass().getSimpleName());
				note = "Failed: the fetch could not be saved";
			}
			allWorked = allWorked && !note.startsWith("Failed");
			noted(row, note, WealthServiceConstants.ACTOR_CRON);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rows=" + rows.size());
		return allWorked;
	}

	// Every user's own login with the daily fetch on, one at a time: a failure is noted on that user's connection only. True when all worked.
	private boolean dailyUsers() {
		WealthConnectionEntity provider = providerRow();
		if (provider == null || !provider.isEnabled() || provider.getBaseUrl() == null || provider.getBaseUrl().isBlank()) {
			return true;
		}
		boolean allWorked = true;
		for (WealthUserConnectionEntity row : userDao.findByProvider(WealthServiceConstants.BROKER_ANGEL_ONE)) {
			Map<String, String> values = angelOne.readExtra(cipher.decrypt(row.getCredentialEnc()));
			if (!"true".equals(values.get(KEY_AUTO))) {
				continue;
			}
			String note;
			try {
				note = syncWith(provider.getBaseUrl(), angelOne.credentials(values.get(KEY_API), values), row.getUserId(), WealthServiceConstants.ACTOR_CRON);
			} catch (KarthiException e) {
				note = "Failed: " + failureReason(e);
			} catch (RuntimeException e) {
				LOGGER.warn("Daily broker fetch failed for a user: " + e.getClass().getSimpleName());
				note = "Failed: the fetch could not be saved";
			}
			allWorked = allWorked && !note.startsWith("Failed");
			saveNote(row.getUserId(), note);
		}
		return allWorked;
	}

	// The nexus lock is in Redis while it answers, otherwise internal (rules 10a); either way a second run in the same window is refused.
	private boolean lock() {
		return nexusCache.tryLock(WealthServiceConstants.BROKER_LOCK, Duration.ofMinutes(WealthServiceConstants.BROKER_LOCK_MINUTES));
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
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_INVESTMENTS, ownerUserId);
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_ACCOUNTS, ownerUserId);
		return result[0] + (result[0] == 1 ? " holding" : " holdings") + ", " + result[1] + " closed";
	}

	// The cash in the trading account is kept as a reported balance of the demat account (an estimate: Angel One's figure may include margin). It is not the account's value
	// and not part of net worth; a failure here never fails the fetch.
	private void saveCash(String ownerUserId, String accountId, BigDecimal cash, Timestamp now, String actor) {
		if (cash == null) {
			return;
		}
		try {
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
			values.put(KEY_AT, String.valueOf(System.currentTimeMillis()));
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
		dto.setAutoFetch("true".equals(values.get(KEY_AUTO)));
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
		values.put(KEY_AUTO, String.valueOf(request.isAutoFetch()));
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
	public BrokerHistoryResultDto priceHistoryStart() {
		requestContextService.requireAdmin();
		String userId = currentUser();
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
			historyWorker.execute(() -> runHistory(baseUrl, login, userId));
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
	private void runHistory(String baseUrl, Credentials login, String userId) {
		String previous = RequestHeaderUtil.getUserId();
		RequestHeaderUtil.setUserId(userId);
		try {
			BrokerHistoryResultDto done = fetchHistory(baseUrl, login);
			done.setRunning(false);
			historyProgress.put(HISTORY_KEY, done);
		} catch (KarthiException e) {
			historyProgress.put(HISTORY_KEY, stopped("Failed: " + failureReason(e)));
		} catch (RuntimeException e) {
			LOGGER.warn("Angel One price history stopped (" + e.getClass().getSimpleName() + ")");
			historyProgress.put(HISTORY_KEY, stopped("The fetch could not finish. Try again."));
		} finally {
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
	private BrokerHistoryResultDto fetchHistory(String baseUrl, Credentials login) {
		String token;
		Map<String, Holding> own = new HashMap<>();
		try {
			token = angelOne.login(baseUrl, login);
			for (Holding item : angelOne.holdingsWith(baseUrl, login, token)) {
				own.put(shareSymbol(item.symbol()), item);
			}
		} catch (IllegalStateException e) {
			LOGGER.warn("Angel One price history could not start: " + e.getMessage());
			throw new KarthiException(BaseError.BROKER_FETCH_FAILED, e);
		}
		ZonedDateTime now = ZonedDateTime.now(clock);
		LocalDate today = now.toLocalDate();
		boolean todayIsFinal = !now.toLocalTime().isBefore(LocalTime.of(WealthServiceConstants.MARKET_FINAL_HOUR, WealthServiceConstants.MARKET_FINAL_MINUTE));
		LocalDate from = today.minusDays(WealthServiceConstants.BROKER_HISTORY_DAYS);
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

	// The closes of one share saved, only the days not stored yet: how many were new, STORE_SKIPPED when it is already up to date (no call to Angel One), or STORE_FAILED when Angel One has no token
	// for it, it has no history at all or Angel One refused. A stock with enough days stored gets only the days after its newest close; one with few (or none) gets the full range. The token comes
	// from the signed-in login's own holdings (own) when the stock is there, else from Angel One's search.
	private int storeCloses(String baseUrl, Credentials login, String token, WealthInstrumentEntity instrument, Holding own, LocalDate from, LocalDate today, boolean todayIsFinal) {
		String instrumentId = instrument.getId();
		String symbol = instrument.getSymbol();
		WealthPriceHistorySummaryEntity have = investmentDao.findPriceHistoryByInstrument(instrumentId, WealthServiceConstants.BROKER_PRICE_SOURCE_EOD);
		boolean enough = have != null && have.getLastAsOf() != null && have.getDays() >= WealthServiceConstants.BROKER_HISTORY_MIN_DAYS;
		LocalDate start = from;
		if (enough) {
			LocalDate last = have.getLastAsOf().toInstant().atZone(clock.getZone()).toLocalDate();
			if (!last.isBefore(latestTradingDay(today, todayIsFinal))) {
				return STORE_SKIPPED;
			}
			start = last.plusDays(1);
		}
		LocalDate askFrom = start;
		String exchange = own != null && own.exchange() != null && !own.exchange().isBlank() ? own.exchange()
				: instrument.getExchange() == null || instrument.getExchange().isBlank() ? WealthServiceConstants.EXCHANGE_NSE : instrument.getExchange();
		String symbolToken = own != null && own.token() != null && !own.token().isBlank() ? own.token() : null;
		List<Candle> candles;
		try {
			if (symbolToken == null) {
				symbolToken = angelOne.shareToken(baseUrl, login, token, exchange, symbol);
				if (symbolToken == null) {
					return STORE_FAILED;
				}
			}
			String useToken = symbolToken;
			candles = withRetries(() -> angelOne.dailyCloses(baseUrl, login, token, exchange, useToken, askFrom, today), symbol);
		} catch (IllegalStateException e) {
			LOGGER.warn("Angel One candles failed for one stock: " + e.getMessage());
			return STORE_FAILED;
		}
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
			return enough ? 0 : STORE_FAILED;
		}
		return investmentDao.saveInstrumentPrices(WealthServiceConstants.ACTOR_OWNER, instrumentId, WealthServiceConstants.BROKER_PRICE_SOURCE_EOD, asOf, prices);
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
