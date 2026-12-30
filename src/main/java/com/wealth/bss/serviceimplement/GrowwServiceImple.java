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
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthAccountDao;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthInvestmentDao;
import com.wealth.bss.common.model.dao.IfWealthUserConnectionDao;
import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthAccountEntity;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.common.model.entity.WealthHoldingEntity;
import com.wealth.bss.common.model.entity.WealthInstrumentEntity;
import com.wealth.bss.common.model.entity.WealthUserConnectionEntity;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.GrowwClient;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.UpstoxClient;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfGrowwService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.admin.GrowwSaveRequestDto;
import com.wealth.common.model.dto.admin.GrowwStatusDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// The user's own Groww details: kept encrypted in wealth_user_connections (provider groww), never returned or logged. Either an access token pasted by hand (good until 6 in the morning), or the API key (TOTP token
// from Groww Cloud) and the TOTP secret, with which the server makes the day's token itself. Holdings are kept as the Groww demat account. Common (wealth_connections) holds only the address and the on/off switch.
@Service
public class GrowwServiceImple implements IfGrowwService {

	private static final KarthiLogger LOGGER = new KarthiLogger(GrowwServiceImple.class);
	private static final ObjectMapper JSON = new ObjectMapper();
	private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
	private static final String BEARER = "bearer ";
	private static final String KEY_TOKEN = "token";
	private static final String KEY_TOKEN_AT = "tokenAt";
	private static final String KEY_API = "apiKey";
	private static final String KEY_TOTP = "totpSecret";
	private static final String KEY_AUTO_AT = "autoAt";
	private static final String KEY_AUTO_OFF = "autoOff";
	private static final String KEY_FETCH_AT = "fetchAt";
	private static final String KEY_NOTE = "note";
	private static final Pattern TOTP_SECRET = Pattern.compile("^[A-Z2-7]{16,128}$");

	private final IfWealthConnectionDao connectionDao;
	private final IfWealthUserConnectionDao userDao;
	private final IfWealthAccountDao accountDao;
	private final IfWealthInvestmentDao investmentDao;
	private final SettingsCipher cipher;
	private final GrowwClient client;
	private final IfNexusReadService nexusReadService;
	private final Clock clock;

	@Autowired
	public GrowwServiceImple(IfWealthConnectionDao connectionDao, IfWealthUserConnectionDao userDao, IfWealthAccountDao accountDao, IfWealthInvestmentDao investmentDao, SettingsCipher cipher,
			GrowwClient client, IfNexusReadService nexusReadService) {
		this(connectionDao, userDao, accountDao, investmentDao, cipher, client, nexusReadService, Clock.system(INDIA));
	}

	GrowwServiceImple(IfWealthConnectionDao connectionDao, IfWealthUserConnectionDao userDao, IfWealthAccountDao accountDao, IfWealthInvestmentDao investmentDao, SettingsCipher cipher,
			GrowwClient client, IfNexusReadService nexusReadService, Clock clock) {
		this.connectionDao = connectionDao;
		this.userDao = userDao;
		this.accountDao = accountDao;
		this.investmentDao = investmentDao;
		this.cipher = cipher;
		this.client = client;
		this.nexusReadService = nexusReadService;
		this.clock = clock;
	}

	@Override
	public GrowwStatusDto status() {
		String userId = currentUser();
		WealthUserConnectionEntity row = userDao.find(userId, WealthServiceConstants.GROWW);
		Map<String, String> values = valuesOf(row);
		GrowwStatusDto dto = new GrowwStatusDto();
		dto.setProviderOn(usable(providerRow()));
		dto.setTokenSet(filled(values.get(KEY_TOKEN)));
		dto.setApiKeySet(filled(values.get(KEY_API)));
		dto.setTotpSet(filled(values.get(KEY_TOTP)));
		dto.setAutoSignIn(autoReady(values));
		dto.setStatus(row == null ? null : row.getLastStatus());
		dto.setCheckedAt(row == null ? null : row.getLastCheckedAt());
		dto.setFetchAt(millis(values.get(KEY_FETCH_AT)) > 0 ? new Timestamp(millis(values.get(KEY_FETCH_AT))) : null);
		dto.setFetchNote(values.get(KEY_NOTE));
		return dto;
	}

	@Override
	public GrowwStatusDto save(GrowwSaveRequestDto request) {
		String methodName = "save";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = currentUser();
		WealthConnectionEntity provider = providerRow();
		if (request == null || provider == null) {
			throw new KarthiException(request == null ? BaseError.PROVIDER_INVALID : BaseError.PROVIDER_NOT_FOUND);
		}
		Map<String, String> values = valuesOf(userDao.find(userId, WealthServiceConstants.GROWW));
		boolean changed = false;
		String token = clean(request.getToken());
		if (token.toLowerCase(Locale.ROOT).startsWith(BEARER)) {
			token = token.substring(BEARER.length()).trim();
		}
		if (!token.isEmpty()) {
			if (!plain(token)) {
				throw new KarthiException(BaseError.PROVIDER_INVALID);
			}
			values.put(KEY_TOKEN, token);
			values.put(KEY_TOKEN_AT, String.valueOf(clock.millis()));
			changed = true;
		}
		String apiKey = clean(request.getApiKey());
		if (apiKey.toLowerCase(Locale.ROOT).startsWith(BEARER)) {
			apiKey = apiKey.substring(BEARER.length()).trim();
		}
		changed |= put(values, KEY_API, apiKey, null);
		changed |= put(values, KEY_TOTP, clean(request.getTotpSecret()).replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT), TOTP_SECRET);
		if (!changed && values.isEmpty()) {
			throw new KarthiException(BaseError.PROVIDER_INVALID);
		}
		if (changed) {
			values.remove(KEY_AUTO_OFF);
			values.remove(KEY_AUTO_AT);
		}
		write(userId, values);
		if (autoReady(values) && token.isEmpty() && usable(provider)) {
			signIn(userId, provider, values);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return status();
	}

	// Test and fetch: with the automatic sign-in saved and no token for today, a new token is made first; then the holdings are read and kept. A refused token is dropped and marked failed;
	// a call that did not get through says nothing about the token, so the saved result is kept and the call is reported as failed.
	@Override
	public GrowwStatusDto test() {
		String methodName = "test";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = currentUser();
		WealthConnectionEntity provider = providerRow();
		if (!usable(provider)) {
			throw new KarthiException(BaseError.PROVIDER_NOT_FOUND);
		}
		Map<String, String> values = valuesOf(userDao.find(userId, WealthServiceConstants.GROWW));
		if (!filled(values.get(KEY_TOKEN)) && autoReady(values)) {
			values.remove(KEY_AUTO_OFF);
			if (!signIn(userId, provider, values)) {
				return status();
			}
			values = valuesOf(userDao.find(userId, WealthServiceConstants.GROWW));
		}
		if (!filled(values.get(KEY_TOKEN))) {
			throw new KarthiException(BaseError.CREDENTIALS_INCOMPLETE);
		}
		boolean worked = fetchFor(userId, provider, values, WealthServiceConstants.ACTOR_OWNER);
		if (!worked && autoReady(values)) {
			Map<String, String> again = valuesOf(userDao.find(userId, WealthServiceConstants.GROWW));
			again.remove(KEY_AUTO_OFF);
			if (signIn(userId, provider, again)) {
				fetchFor(userId, provider, valuesOf(userDao.find(userId, WealthServiceConstants.GROWW)), WealthServiceConstants.ACTOR_OWNER);
			}
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return status();
	}

	// One task per user: sign in again when the token is from before the last 6 in the morning (API key and TOTP secret saved; a refusal stops the tries until new details are saved, a call that did not get through
	// is tried again after 30 minutes), or fetch the holdings when the last fetch is older than the interval. The tick calls this in the market window.
	@Override
	public List<BooleanSupplier> dueTasks(int intervalMinutes) {
		List<BooleanSupplier> tasks = new ArrayList<>();
		WealthConnectionEntity provider = providerRow();
		if (!usable(provider)) {
			return tasks;
		}
		long now = clock.millis();
		for (WealthUserConnectionEntity row : userDao.findByProvider(WealthServiceConstants.GROWW)) {
			Map<String, String> values = valuesOf(row);
			String userId = row.getUserId();
			if (autoReady(values) && !freshToken(values) && !filled(values.get(KEY_AUTO_OFF)) && now - millis(values.get(KEY_AUTO_AT)) >= WealthServiceConstants.GROWW_AUTO_RETRY_MILLIS) {
				tasks.add(() -> {
					try {
						if (!signIn(userId, provider, valuesOf(userDao.find(userId, WealthServiceConstants.GROWW)))) {
							return false;
						}
						return fetchFor(userId, provider, valuesOf(userDao.find(userId, WealthServiceConstants.GROWW)), WealthServiceConstants.ACTOR_CRON);
					} catch (RuntimeException e) {
						LOGGER.warn("Groww automatic sign-in failed for a user: " + e.getClass().getSimpleName());
						return false;
					}
				});
				continue;
			}
			if (freshToken(values) && now - millis(values.get(KEY_FETCH_AT)) >= intervalMinutes * 60_000L - WealthServiceConstants.BROKER_DUE_TOLERANCE_MILLIS) {
				tasks.add(() -> {
					try {
						return fetchFor(userId, provider, valuesOf(userDao.find(userId, WealthServiceConstants.GROWW)), WealthServiceConstants.ACTOR_CRON);
					} catch (KarthiException e) {
						return false;
					} catch (RuntimeException e) {
						LOGGER.warn("Groww timed fetch failed for a user: " + e.getClass().getSimpleName());
						return false;
					}
				});
			}
		}
		return tasks;
	}

	@Override
	public boolean remove() {
		return userDao.delete(currentUser(), WealthServiceConstants.GROWW);
	}

	private boolean signIn(String userId, WealthConnectionEntity provider, Map<String, String> values) {
		values.put(KEY_AUTO_AT, String.valueOf(clock.millis()));
		try {
			String token = client.generateToken(provider.getBaseUrl(), values.get(KEY_API), values.get(KEY_TOTP), clock.millis());
			values.put(KEY_TOKEN, token);
			values.put(KEY_TOKEN_AT, String.valueOf(clock.millis()));
			values.remove(KEY_AUTO_OFF);
			write(userId, values);
			userDao.saveCheck(userId, WealthServiceConstants.GROWW, "ok");
			return true;
		} catch (ExternalApiException e) {
			LOGGER.warn("Groww automatic sign-in was not completed: " + e.getMessage());
			if (e.refused()) {
				values.put(KEY_AUTO_OFF, "1");
				note(values, "Failed: Groww refused the automatic sign-in. Check the API key and TOTP secret, and the daily approval on Groww Cloud, then save them again");
			} else {
				note(values, "Failed: Groww could not be reached for the automatic sign-in; it tries again");
			}
			write(userId, values);
			if (e.refused()) {
				userDao.saveCheck(userId, WealthServiceConstants.GROWW, "failed");
			}
			return false;
		} catch (IllegalStateException e) {
			LOGGER.warn("Groww automatic sign-in could not run: " + e.getMessage());
			return false;
		}
	}

	// Reads the holdings with the saved token and keeps them as the Groww demat account. Returns false when Groww refused the token (dropped, marked failed, with a note).
	private boolean fetchFor(String userId, WealthConnectionEntity provider, Map<String, String> values, String actor) {
		List<GrowwClient.Holding> fetched;
		try {
			fetched = client.holdings(provider.getBaseUrl(), values.get(KEY_TOKEN));
		} catch (ExternalApiException e) {
			LOGGER.warn("Groww fetch failed: " + e.getMessage());
			if (e.refused()) {
				values.remove(KEY_TOKEN);
				values.remove(KEY_TOKEN_AT);
				note(values, "Failed: Groww refused the token. Save a new token, or the API key and TOTP secret for the automatic sign-in");
				write(userId, values);
				userDao.saveCheck(userId, WealthServiceConstants.GROWW, "failed");
				return false;
			}
			throw new KarthiException(BaseError.BROKER_FETCH_FAILED);
		} catch (IllegalStateException e) {
			LOGGER.warn("Groww fetch could not run: " + e.getMessage());
			throw new KarthiException(BaseError.BROKER_FETCH_FAILED);
		}
		String accountId = demat(userId);
		Timestamp now = new Timestamp(clock.millis());
		List<WealthHoldingEntity> holdings = new ArrayList<>();
		for (GrowwClient.Holding item : fetched) {
			if (item.quantity().signum() > 0) {
				holdings.add(holding(item, now));
			}
		}
		int[] result = investmentDao.saveBrokerHoldings(actor, accountId, WealthServiceConstants.GROWW, holdings);
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_INVESTMENTS, userId);
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_ACCOUNTS, userId);
		values.put(KEY_FETCH_AT, String.valueOf(clock.millis()));
		note(values, result[0] + (result[0] == 1 ? " holding" : " holdings") + ", " + result[1] + " closed");
		write(userId, values);
		userDao.saveCheck(userId, WealthServiceConstants.GROWW, "ok");
		LOGGER.info("Groww fetch done | holdings=" + result[0]);
		return true;
	}

	// The owner's Groww demat account, created on the first fetch.
	private String demat(String userId) {
		PaginationDto lookup = new PaginationDto();
		lookup.setUserId(userId);
		return accountDao.findByUser(lookup).stream().filter(a -> WealthServiceConstants.GROWW_ACCOUNT_KEY.equals(a.getAccountKey())).findFirst().map(WealthAccountEntity::getId).orElseGet(() -> {
			WealthAccountEntity entity = new WealthAccountEntity();
			entity.setActor(WealthServiceConstants.ACTOR_OWNER);
			entity.setUserId(userId);
			entity.setAccountKey(WealthServiceConstants.GROWW_ACCOUNT_KEY);
			entity.setBankName(WealthServiceConstants.GROWW_BANK_NAME);
			entity.setAccountName(WealthServiceConstants.BROKER_ACCOUNT_NAME);
			entity.setSubtypeCode(WealthServiceConstants.BROKER_SUBTYPE);
			entity.setCurrency(WealthServiceConstants.CURRENCY_INR);
			WealthAccountEntity created = accountDao.insert(entity);
			return created == null ? accountDao.findByUser(lookup).stream().filter(a -> WealthServiceConstants.GROWW_ACCOUNT_KEY.equals(a.getAccountKey())).findFirst()
					.orElseThrow(() -> new KarthiException(BaseError.WEALTH_ACCOUNT_NOT_FOUND)).getId() : created.getId();
		});
	}

	// NSE symbols carry the Yahoo form (LT.NS) so the price job can pick them up, as for the other brokers; Groww does not say the exchange here, so NSE is used. An existing instrument is never changed.
	private static WealthHoldingEntity holding(GrowwClient.Holding item, Timestamp now) {
		String upper = item.symbol().toUpperCase(Locale.ROOT);
		String symbol = upper.endsWith(WealthServiceConstants.BROKER_EQUITY_SUFFIX) ? upper.substring(0, upper.length() - WealthServiceConstants.BROKER_EQUITY_SUFFIX.length()) : upper;
		WealthInstrumentEntity share = new WealthInstrumentEntity();
		share.setAssetClass(WealthServiceConstants.INSTRUMENT_CLASS_INDIAN_EQUITY);
		share.setSymbol(symbol);
		share.setName(symbol);
		share.setCurrency(WealthServiceConstants.CURRENCY_INR);
		share.setUnit(WealthServiceConstants.INSTRUMENT_UNIT_SHARE);
		share.setPriceSource(WealthServiceConstants.PRICE_SOURCE_YAHOO);
		share.setPriceSourceSymbol(symbol + WealthServiceConstants.YAHOO_SUFFIX_NSE);
		share.setIsin(item.isin().isEmpty() ? null : item.isin());
		WealthHoldingEntity holding = new WealthHoldingEntity();
		holding.setInstrument(share);
		holding.setQuantity(item.quantity());
		holding.setInvestedValue(item.quantity().multiply(item.averagePrice()).max(BigDecimal.ZERO));
		holding.setAsOf(now);
		holding.setT1Quantity(item.t1Quantity().signum() < 0 ? BigDecimal.ZERO : item.t1Quantity());
		return holding;
	}

	// A token made after the last 6 in the morning (India time) is still good; a token saved before the time was kept counts as good until Groww refuses it.
	private boolean freshToken(Map<String, String> values) {
		if (!filled(values.get(KEY_TOKEN))) {
			return false;
		}
		long madeAt = millis(values.get(KEY_TOKEN_AT));
		if (madeAt <= 0) {
			return true;
		}
		ZonedDateTime now = ZonedDateTime.now(clock.withZone(INDIA));
		ZonedDateTime lastEnd = now.withHour(WealthServiceConstants.GROWW_TOKEN_END_HOUR).withMinute(0).withSecond(0).withNano(0);
		if (lastEnd.isAfter(now)) {
			lastEnd = lastEnd.minusDays(1);
		}
		return madeAt >= lastEnd.toInstant().toEpochMilli();
	}

	private static boolean autoReady(Map<String, String> values) {
		return filled(values.get(KEY_API)) && filled(values.get(KEY_TOTP));
	}

	// A blank value keeps what is saved; a filled one must fit its pattern (or at least be one word without control characters) and replaces it. Returns whether the saved value changed.
	private static boolean put(Map<String, String> values, String key, String value, Pattern pattern) {
		if (value.isEmpty()) {
			return false;
		}
		if (pattern == null ? !plain(value) : !pattern.matcher(value).matches()) {
			throw new KarthiException(BaseError.PROVIDER_INVALID);
		}
		return !value.equals(values.put(key, value));
	}

	private static boolean plain(String value) {
		return value.length() <= WealthServiceConstants.GROWW_TOKEN_MAX && value.chars().noneMatch(c -> c <= ' ' || c == 127);
	}

	private static String clean(String value) {
		return value == null ? "" : value.trim();
	}

	private void note(Map<String, String> values, String text) {
		values.put(KEY_NOTE, text.length() > WealthServiceConstants.FETCH_NOTE_MAX_LENGTH ? text.substring(0, WealthServiceConstants.FETCH_NOTE_MAX_LENGTH) : text);
	}

	private Map<String, String> valuesOf(WealthUserConnectionEntity row) {
		String stored = row == null ? null : cipher.decrypt(row.getCredentialEnc());
		Map<String, String> values = new LinkedHashMap<>();
		if (!filled(stored)) {
			return values;
		}
		try {
			values.putAll(JSON.readValue(stored, new TypeReference<Map<String, String>>() {
			}));
		} catch (IOException e) {
			LOGGER.warn("The saved Groww values could not be read");
		}
		return values;
	}

	private void write(String userId, Map<String, String> values) {
		String json;
		try {
			json = JSON.writeValueAsString(values);
		} catch (IOException e) {
			throw new IllegalStateException("The Groww values could not be written", e);
		}
		WealthUserConnectionEntity own = new WealthUserConnectionEntity();
		own.setUserId(userId);
		own.setProvider(WealthServiceConstants.GROWW);
		own.setCredentialEnc(cipher.encrypt(json));
		String hint = values.getOrDefault(KEY_API, values.getOrDefault(KEY_TOKEN, ""));
		own.setKeyHint(hint.length() > WealthServiceConstants.KEY_HINT_LENGTH ? hint.substring(hint.length() - WealthServiceConstants.KEY_HINT_LENGTH) : null);
		own.setEnabled(true);
		userDao.upsert(own);
	}

	private WealthConnectionEntity providerRow() {
		return connectionDao.findAll().stream().filter(r -> WealthServiceConstants.GROWW.equals(r.getProvider())).findFirst().orElse(null);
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

	private static boolean filled(String value) {
		return value != null && !value.isBlank();
	}
}
