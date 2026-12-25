package com.wealth.bss.serviceimplement;

import java.io.IOException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthAccountBalanceDao;
import com.wealth.bss.common.model.dao.IfWealthAccountDao;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthInvestmentDao;
import com.wealth.bss.common.model.dao.IfWealthUserConnectionDao;
import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthAccountBalanceEntity;
import com.wealth.bss.common.model.entity.WealthAccountEntity;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.common.model.entity.WealthHoldingEntity;
import com.wealth.bss.common.model.entity.WealthInstrumentEntity;
import com.wealth.bss.common.model.entity.WealthUserConnectionEntity;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.ZerodhaClient;
import com.wealth.bss.config.ZerodhaClient.Holding;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfZerodhaService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.admin.ZerodhaSaveRequestDto;
import com.wealth.common.model.dto.admin.ZerodhaSessionRequestDto;
import com.wealth.common.model.dto.admin.ZerodhaStatusDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// The user's own Zerodha keys and the day's access token: one encrypted block in wealth_user_connections (provider zerodha), never returned or logged. Common (wealth_connections) holds only
// the address and the on/off switch. The holdings go to the user's own Zerodha demat account, the same way the Angel One ones go to theirs.
@Service
public class ZerodhaServiceImple implements IfZerodhaService {

	private static final KarthiLogger LOGGER = new KarthiLogger(ZerodhaServiceImple.class);
	private static final ObjectMapper JSON = new ObjectMapper();
	private static final Pattern TOKEN = Pattern.compile("^[A-Za-z0-9]{6,100}$");
	private static final Pattern TOKEN_IN_ADDRESS = Pattern.compile("[?&]request_token=([A-Za-z0-9]{6,100})(?:&|#|$)");
	private static final String KEY_API = "apiKey";
	private static final String KEY_SECRET = "apiSecret";
	private static final String KEY_ACCESS = "accessToken";
	private static final String KEY_ACCESS_AT = "accessAt";
	private static final String KEY_NOTE = "fetchNote";
	private static final String KEY_AT = "fetchAt";

	private final IfWealthConnectionDao connectionDao;
	private final IfWealthUserConnectionDao userDao;
	private final IfWealthAccountDao accountDao;
	private final IfWealthInvestmentDao investmentDao;
	private final IfWealthAccountBalanceDao balanceDao;
	private final SettingsCipher cipher;
	private final ZerodhaClient client;
	private final IfNexusReadService nexusReadService;
	private final Clock clock;

	@Autowired
	public ZerodhaServiceImple(IfWealthConnectionDao connectionDao, IfWealthUserConnectionDao userDao, IfWealthAccountDao accountDao, IfWealthInvestmentDao investmentDao,
			IfWealthAccountBalanceDao balanceDao, SettingsCipher cipher, ZerodhaClient client, IfNexusReadService nexusReadService) {
		this(connectionDao, userDao, accountDao, investmentDao, balanceDao, cipher, client, nexusReadService, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)));
	}

	ZerodhaServiceImple(IfWealthConnectionDao connectionDao, IfWealthUserConnectionDao userDao, IfWealthAccountDao accountDao, IfWealthInvestmentDao investmentDao,
			IfWealthAccountBalanceDao balanceDao, SettingsCipher cipher, ZerodhaClient client, IfNexusReadService nexusReadService, Clock clock) {
		this.connectionDao = connectionDao;
		this.userDao = userDao;
		this.accountDao = accountDao;
		this.investmentDao = investmentDao;
		this.balanceDao = balanceDao;
		this.cipher = cipher;
		this.client = client;
		this.nexusReadService = nexusReadService;
		this.clock = clock;
	}

	@Override
	public ZerodhaStatusDto status() {
		String userId = currentUser();
		WealthConnectionEntity provider = providerRow();
		WealthUserConnectionEntity row = userDao.find(userId, WealthServiceConstants.ZERODHA);
		Map<String, String> values = valuesOf(row);
		ZerodhaStatusDto dto = new ZerodhaStatusDto();
		dto.setProviderOn(usable(provider));
		dto.setApiKeySet(filled(values.get(KEY_API)));
		dto.setSecretSet(filled(values.get(KEY_SECRET)));
		dto.setSignedIn(signedIn(values));
		dto.setLoginUrl(filled(values.get(KEY_API)) ? WealthServiceConstants.ZERODHA_LOGIN_URL + values.get(KEY_API) : null);
		dto.setStatus(row == null ? null : row.getLastStatus());
		dto.setCheckedAt(row == null ? null : row.getLastCheckedAt());
		dto.setFetchNote(values.get(KEY_NOTE));
		dto.setFetchAt(millis(values.get(KEY_AT)) > 0 ? new Timestamp(millis(values.get(KEY_AT))) : null);
		return dto;
	}

	@Override
	public ZerodhaStatusDto save(ZerodhaSaveRequestDto request) {
		String methodName = "save";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = currentUser();
		if (request == null || providerRow() == null) {
			throw new KarthiException(request == null ? BaseError.PROVIDER_INVALID : BaseError.PROVIDER_NOT_FOUND);
		}
		Map<String, String> values = valuesOf(userDao.find(userId, WealthServiceConstants.ZERODHA));
		String before = values.get(KEY_API) + "|" + values.get(KEY_SECRET);
		Map<String, String> entered = new LinkedHashMap<>();
		entered.put(KEY_API, request.getApiKey());
		entered.put(KEY_SECRET, request.getApiSecret());
		for (Map.Entry<String, String> item : entered.entrySet()) {
			String value = item.getValue() == null ? "" : item.getValue().trim();
			if (value.length() > WealthServiceConstants.BROKER_VALUE_MAX || value.chars().anyMatch(c -> c <= ' ' || c == 127)) {
				throw new KarthiException(BaseError.PROVIDER_INVALID);
			}
			if (!value.isEmpty()) {
				values.put(item.getKey(), value);
			}
		}
		// the day's access belongs to the key and secret it was made with
		if (!before.equals(values.get(KEY_API) + "|" + values.get(KEY_SECRET))) {
			values.remove(KEY_ACCESS);
			values.remove(KEY_ACCESS_AT);
		}
		write(userId, values);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return status();
	}

	@Override
	public ZerodhaStatusDto session(ZerodhaSessionRequestDto request) {
		String methodName = "session";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = currentUser();
		WealthConnectionEntity provider = providerRow();
		if (!usable(provider)) {
			throw new KarthiException(BaseError.PROVIDER_NOT_FOUND);
		}
		String requestToken = tokenOf(request == null ? null : request.getRequestToken());
		if (requestToken == null) {
			throw new KarthiException(BaseError.PROVIDER_INVALID);
		}
		Map<String, String> values = valuesOf(userDao.find(userId, WealthServiceConstants.ZERODHA));
		if (!filled(values.get(KEY_API)) || !filled(values.get(KEY_SECRET))) {
			throw new KarthiException(BaseError.CREDENTIALS_INCOMPLETE);
		}
		String access;
		try {
			access = client.session(provider.getBaseUrl(), values.get(KEY_API), values.get(KEY_SECRET), requestToken);
		} catch (ExternalApiException e) {
			LOGGER.warn("Zerodha sign-in was not completed: " + e.getMessage());
			if (e.refused()) {
				userDao.saveCheck(userId, WealthServiceConstants.ZERODHA, "failed");
			}
			throw new KarthiException(BaseError.BROKER_FETCH_FAILED);
		}
		values.put(KEY_ACCESS, access);
		values.put(KEY_ACCESS_AT, String.valueOf(clock.millis()));
		write(userId, values);
		userDao.saveCheck(userId, WealthServiceConstants.ZERODHA, "ok");
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return status();
	}

	@Override
	public ZerodhaStatusDto fetch() {
		String methodName = "fetch";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		fetchFor(currentUser(), WealthServiceConstants.ACTOR_OWNER);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return status();
	}

	// One task per user with a valid day sign-in whose last fetch is older than the interval; the tick calls this in the market window. A failure is noted on that user's connection and never stops the next.
	@Override
	public List<BooleanSupplier> dueTasks(int intervalMinutes) {
		List<BooleanSupplier> tasks = new ArrayList<>();
		if (!usable(providerRow())) {
			return tasks;
		}
		long now = clock.millis();
		for (WealthUserConnectionEntity row : userDao.findByProvider(WealthServiceConstants.ZERODHA)) {
			Map<String, String> values = valuesOf(row);
			if (signedIn(values) && now - millis(values.get(KEY_AT)) >= intervalMinutes * 60_000L - WealthServiceConstants.BROKER_DUE_TOLERANCE_MILLIS) {
				String userId = row.getUserId();
				tasks.add(() -> {
					try {
						fetchFor(userId, WealthServiceConstants.ACTOR_CRON);
						return true;
					} catch (KarthiException e) {
						return false;
					} catch (RuntimeException e) {
						LOGGER.warn("Zerodha timed fetch failed for a user: " + e.getClass().getSimpleName());
						return false;
					}
				});
			}
		}
		return tasks;
	}

	@Override
	public String brokerProvider() {
		return WealthServiceConstants.ZERODHA;
	}

	@Override
	public boolean brokerConnected() {
		ZerodhaStatusDto status = status();
		return status.isProviderOn() && status.isApiKeySet() && status.isSecretSet();
	}

	@Override
	public void fetchHoldings() {
		fetch();
	}

	@Override
	public String brokerNote() {
		return status().getFetchNote();
	}

	private void fetchFor(String userId, String actor) {
		WealthConnectionEntity provider = providerRow();
		if (!usable(provider)) {
			throw new KarthiException(BaseError.PROVIDER_NOT_FOUND);
		}
		Map<String, String> values = valuesOf(userDao.find(userId, WealthServiceConstants.ZERODHA));
		if (!signedIn(values)) {
			throw new KarthiException(BaseError.BROKER_SIGN_IN_NEEDED);
		}
		List<Holding> fetched;
		try {
			fetched = client.holdings(provider.getBaseUrl(), values.get(KEY_API), values.get(KEY_ACCESS));
		} catch (ExternalApiException e) {
			LOGGER.warn("Zerodha fetch failed: " + e.getMessage());
			if (e.refused()) {
				// the access no longer works: it is dropped so the screen asks for a new sign-in
				values.remove(KEY_ACCESS);
				values.remove(KEY_ACCESS_AT);
				note(values, "Failed: Zerodha asks you to sign in again");
				write(userId, values);
				userDao.saveCheck(userId, WealthServiceConstants.ZERODHA, "failed");
				throw new KarthiException(BaseError.BROKER_SIGN_IN_NEEDED);
			}
			note(values, "Failed: " + e.getMessage());
			write(userId, values);
			throw new KarthiException(BaseError.BROKER_FETCH_FAILED);
		}
		BigDecimal cash = client.cash(provider.getBaseUrl(), values.get(KEY_API), values.get(KEY_ACCESS));
		String accountId = demat(userId);
		Timestamp now = new Timestamp(clock.millis());
		List<WealthHoldingEntity> holdings = new ArrayList<>();
		for (Holding item : fetched) {
			if (item.quantity().signum() > 0) {
				holdings.add(holding(item, now));
			}
		}
		int[] result = investmentDao.saveBrokerHoldings(actor, accountId, WealthServiceConstants.ZERODHA, holdings);
		saveCash(userId, accountId, cash, now);
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_INVESTMENTS, userId);
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_ACCOUNTS, userId);
		note(values, result[0] + (result[0] == 1 ? " holding" : " holdings") + ", " + result[1] + " closed" + (cash == null ? WealthServiceConstants.BROKER_CASH_NOT_READ : ""));
		write(userId, values);
		userDao.saveCheck(userId, WealthServiceConstants.ZERODHA, "ok");
		LOGGER.info("Zerodha fetch done | holdings=" + result[0]);
	}

	@Override
	public boolean remove() {
		return userDao.delete(currentUser(), WealthServiceConstants.ZERODHA);
	}

	// The token as it is, or taken out of the address Zerodha sent the user back to; null when there is none.
	static String tokenOf(String entered) {
		String text = entered == null ? "" : entered.trim();
		if (TOKEN.matcher(text).matches()) {
			return text;
		}
		Matcher inAddress = TOKEN_IN_ADDRESS.matcher(text);
		return text.length() <= 2000 && inAddress.find() ? inAddress.group(1) : null;
	}

	// Today's access is good from the moment it was made until Zerodha's next 6 in the morning.
	private boolean signedIn(Map<String, String> values) {
		long madeAt = millis(values.get(KEY_ACCESS_AT));
		if (!filled(values.get(KEY_API)) || !filled(values.get(KEY_ACCESS)) || madeAt <= 0) {
			return false;
		}
		ZonedDateTime now = ZonedDateTime.now(clock);
		ZonedDateTime lastEnd = now.withHour(WealthServiceConstants.ZERODHA_SESSION_END_HOUR).withMinute(0).withSecond(0).withNano(0);
		if (lastEnd.isAfter(now)) {
			lastEnd = lastEnd.minusDays(1);
		}
		return madeAt >= lastEnd.toInstant().toEpochMilli();
	}

	private void note(Map<String, String> values, String note) {
		values.put(KEY_NOTE, note.length() > WealthServiceConstants.FETCH_NOTE_MAX_LENGTH ? note.substring(0, WealthServiceConstants.FETCH_NOTE_MAX_LENGTH) : note);
		values.put(KEY_AT, String.valueOf(clock.millis()));
	}

	private Map<String, String> valuesOf(WealthUserConnectionEntity row) {
		String json = row == null ? null : cipher.decrypt(row.getCredentialEnc());
		if (!filled(json)) {
			return new LinkedHashMap<>();
		}
		try {
			return new LinkedHashMap<>(JSON.readValue(json, new TypeReference<Map<String, String>>() {
			}));
		} catch (IOException e) {
			LOGGER.warn("The saved Zerodha values could not be read");
			return new LinkedHashMap<>();
		}
	}

	private void write(String userId, Map<String, String> values) {
		String json;
		try {
			json = JSON.writeValueAsString(values);
		} catch (IOException e) {
			throw new IllegalStateException("The Zerodha values could not be written", e);
		}
		WealthUserConnectionEntity own = new WealthUserConnectionEntity();
		own.setUserId(userId);
		own.setProvider(WealthServiceConstants.ZERODHA);
		own.setCredentialEnc(cipher.encrypt(json));
		String key = values.getOrDefault(KEY_API, "");
		own.setKeyHint(key.length() > WealthServiceConstants.KEY_HINT_LENGTH ? key.substring(key.length() - WealthServiceConstants.KEY_HINT_LENGTH) : null);
		own.setEnabled(true);
		userDao.upsert(own);
	}

	// The owner's Zerodha demat account, created on the first fetch.
	private String demat(String userId) {
		PaginationDto lookup = new PaginationDto();
		lookup.setUserId(userId);
		return accountDao.findByUser(lookup).stream().filter(a -> WealthServiceConstants.ZERODHA_ACCOUNT_KEY.equals(a.getAccountKey())).findFirst().map(WealthAccountEntity::getId)
				.orElseGet(() -> {
					WealthAccountEntity entity = new WealthAccountEntity();
					entity.setActor(WealthServiceConstants.ACTOR_OWNER);
					entity.setUserId(userId);
					entity.setAccountKey(WealthServiceConstants.ZERODHA_ACCOUNT_KEY);
					entity.setBankName(WealthServiceConstants.ZERODHA_BANK_NAME);
					entity.setAccountName(WealthServiceConstants.BROKER_ACCOUNT_NAME);
					entity.setSubtypeCode(WealthServiceConstants.BROKER_SUBTYPE);
					entity.setCurrency(WealthServiceConstants.CURRENCY_INR);
					WealthAccountEntity created = accountDao.insert(entity);
					return created == null ? accountDao.findByUser(lookup).stream().filter(a -> WealthServiceConstants.ZERODHA_ACCOUNT_KEY.equals(a.getAccountKey())).findFirst()
							.orElseThrow(() -> new KarthiException(BaseError.WEALTH_ACCOUNT_NOT_FOUND)).getId() : created.getId();
				});
	}

	// NSE and BSE symbols carry the Yahoo form (LT.NS, LT.BO) so the price job can pick them up, as for Angel One; an existing instrument is never changed.
	private static WealthHoldingEntity holding(Holding item, Timestamp now) {
		// Kite gives the plain share symbol (INFY, BAJAJ-AUTO); only a trailing -EQ is dropped, as for Angel One.
		String upper = item.symbol().toUpperCase(java.util.Locale.ROOT);
		String symbol = upper.endsWith(WealthServiceConstants.BROKER_EQUITY_SUFFIX) ? upper.substring(0, upper.length() - WealthServiceConstants.BROKER_EQUITY_SUFFIX.length()) : upper;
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
		holding.setBrokerClose(nonNegative(item.close()));
		holding.setBrokerPnl(item.profitAndLoss());
		return holding;
	}

	// The cash is kept as a reported balance of the demat account, only when it changed since the latest one. A failure here never fails the fetch.
	private void saveCash(String userId, String accountId, BigDecimal cash, Timestamp now) {
		if (cash == null) {
			return;
		}
		try {
			PaginationDto lookup = new PaginationDto();
			lookup.setUserId(userId);
			if (balanceDao.findLatestByUser(lookup).stream().anyMatch(b -> accountId.equals(b.getAccountId()) && b.getBalance() != null && b.getBalance().compareTo(cash) == 0)) {
				return;
			}
			WealthAccountBalanceEntity entity = new WealthAccountBalanceEntity();
			entity.setActor(WealthServiceConstants.ACTOR_OWNER);
			entity.setUserId(userId);
			entity.setAccountId(accountId);
			entity.setAsOf(now);
			entity.setBalance(cash);
			entity.setStatus(WealthServiceConstants.BALANCE_REPORTED);
			entity.setNote(WealthServiceConstants.ZERODHA_CASH_NOTE);
			entity.setEnteredBy(WealthServiceConstants.ZERODHA);
			balanceDao.insert(entity);
		} catch (RuntimeException e) {
			LOGGER.warn("The Zerodha cash was not saved (" + e.getClass().getSimpleName() + ")");
		}
	}

	private WealthConnectionEntity providerRow() {
		return connectionDao.findAll().stream().filter(r -> WealthServiceConstants.ZERODHA.equals(r.getProvider())).findFirst().orElse(null);
	}

	private static boolean usable(WealthConnectionEntity provider) {
		return provider != null && provider.isEnabled() && filled(provider.getBaseUrl());
	}

	private String currentUser() {
		String userId = RequestHeaderUtil.getUserId();
		if (userId == null || userId.isBlank()) {
			throw new KarthiException(BaseError.PROVIDER_INVALID);
		}
		return userId;
	}

	private static long millis(String value) {
		try {
			return value == null ? 0 : Long.parseLong(value);
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	private static String blankToNull(String text) {
		return text == null || text.isBlank() ? null : text.trim();
	}

	private static BigDecimal nonNegative(BigDecimal value) {
		return value == null || value.signum() < 0 ? null : value;
	}

	private static boolean filled(String value) {
		return value != null && !value.isBlank();
	}
}
