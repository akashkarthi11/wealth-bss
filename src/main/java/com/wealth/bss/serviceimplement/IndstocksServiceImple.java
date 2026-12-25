package com.wealth.bss.serviceimplement;

import java.io.IOException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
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
import com.wealth.bss.common.model.entity.WealthBrokerTradeEntity;
import com.wealth.bss.common.model.entity.WealthHoldingEntity;
import com.wealth.bss.common.model.entity.WealthInstrumentEntity;
import com.wealth.bss.common.model.entity.WealthUserConnectionEntity;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.IndstocksClient;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfIndstocksService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.admin.IndstocksSaveRequestDto;
import com.wealth.common.model.dto.admin.IndstocksStatusDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// The user's own INDstocks details: kept encrypted in wealth_user_connections (provider indstocks), never returned or logged. Either a token pasted by hand, or the Client ID, MPIN and TOTP secret with which
// the server makes the day's token itself. A row saved before as the bare token is still read. Common (wealth_connections) holds only the address and the on/off switch.
@Service
public class IndstocksServiceImple implements IfIndstocksService {

	private static final KarthiLogger LOGGER = new KarthiLogger(IndstocksServiceImple.class);
	private static final ObjectMapper JSON = new ObjectMapper();
	private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
	private static final String BEARER = "bearer ";
	private static final String KEY_TOKEN = "token";
	private static final String KEY_TOKEN_AT = "tokenAt";
	private static final String KEY_CLIENT = "clientId";
	private static final String KEY_MPIN = "mpin";
	private static final String KEY_TOTP = "totpSecret";
	private static final String KEY_AUTO_AT = "autoAt";
	private static final String KEY_AUTO_OFF = "autoOff";
	private static final String KEY_FETCH_AT = "fetchAt";
	private static final String KEY_NOTE = "note";
	private static final Pattern CLIENT_ID = Pattern.compile("^[A-Za-z0-9._-]{4,200}$");
	private static final Pattern MPIN = Pattern.compile("^[0-9]{4,8}$");
	private static final Pattern TOTP_SECRET = Pattern.compile("^[A-Z2-7]{16,128}$");

	private final IfWealthConnectionDao connectionDao;
	private final IfWealthUserConnectionDao userDao;
	private final IfWealthAccountDao accountDao;
	private final IfWealthInvestmentDao investmentDao;
	private final IfNexusReadService nexusReadService;
	private final SettingsCipher cipher;
	private final IndstocksClient client;
	private static final int TRADES_EVERY_MINUTES = 30;
	private static final int TRADE_SYMBOL_MAX = 60;
	private final Map<String, Long> tradesAsked = new java.util.concurrent.ConcurrentHashMap<>();
	private final Clock clock;

	@Autowired
	public IndstocksServiceImple(IfWealthConnectionDao connectionDao, IfWealthUserConnectionDao userDao, IfWealthAccountDao accountDao, IfWealthInvestmentDao investmentDao, SettingsCipher cipher,
			IndstocksClient client, IfNexusReadService nexusReadService) {
		this(connectionDao, userDao, accountDao, investmentDao, cipher, client, nexusReadService, Clock.system(INDIA));
	}

	IndstocksServiceImple(IfWealthConnectionDao connectionDao, IfWealthUserConnectionDao userDao, IfWealthAccountDao accountDao, IfWealthInvestmentDao investmentDao, SettingsCipher cipher,
			IndstocksClient client, IfNexusReadService nexusReadService, Clock clock) {
		this.connectionDao = connectionDao;
		this.userDao = userDao;
		this.accountDao = accountDao;
		this.investmentDao = investmentDao;
		this.nexusReadService = nexusReadService;
		this.cipher = cipher;
		this.client = client;
		this.clock = clock;
	}

	@Override
	public IndstocksStatusDto status() {
		String userId = currentUser();
		WealthConnectionEntity provider = providerRow();
		WealthUserConnectionEntity row = userDao.find(userId, WealthServiceConstants.INDSTOCKS);
		Map<String, String> values = valuesOf(row);
		IndstocksStatusDto dto = new IndstocksStatusDto();
		dto.setProviderOn(usable(provider));
		dto.setTokenSet(filled(values.get(KEY_TOKEN)));
		dto.setClientIdSet(filled(values.get(KEY_CLIENT)));
		dto.setMpinSet(filled(values.get(KEY_MPIN)));
		dto.setTotpSet(filled(values.get(KEY_TOTP)));
		dto.setAutoSignIn(autoReady(values));
		dto.setStatus(row == null ? null : row.getLastStatus());
		dto.setCheckedAt(row == null ? null : row.getLastCheckedAt());
		dto.setFetchAt(millis(values.get(KEY_FETCH_AT)) > 0 ? new Timestamp(millis(values.get(KEY_FETCH_AT))) : null);
		dto.setFetchNote(values.get(KEY_NOTE));
		return dto;
	}

	@Override
	public IndstocksStatusDto save(IndstocksSaveRequestDto request) {
		String methodName = "save";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = currentUser();
		WealthConnectionEntity provider = providerRow();
		if (request == null || provider == null) {
			throw new KarthiException(request == null ? BaseError.PROVIDER_INVALID : BaseError.PROVIDER_NOT_FOUND);
		}
		Map<String, String> values = valuesOf(userDao.find(userId, WealthServiceConstants.INDSTOCKS));
		boolean changed = false;
		String token = request.getToken() == null ? "" : request.getToken().trim();
		if (token.toLowerCase(Locale.ROOT).startsWith(BEARER)) {
			token = token.substring(BEARER.length()).trim();
		}
		if (!token.isEmpty()) {
			if (token.length() > WealthServiceConstants.INDSTOCKS_TOKEN_MAX || token.chars().anyMatch(c -> c <= ' ' || c == 127)) {
				throw new KarthiException(BaseError.PROVIDER_INVALID);
			}
			values.put(KEY_TOKEN, token);
			values.put(KEY_TOKEN_AT, String.valueOf(clock.millis()));
			changed = true;
		}
		changed |= put(values, KEY_CLIENT, request.getClientId() == null ? "" : request.getClientId().trim(), CLIENT_ID);
		changed |= put(values, KEY_MPIN, request.getMpin() == null ? "" : request.getMpin().trim(), MPIN);
		changed |= put(values, KEY_TOTP, request.getTotpSecret() == null ? "" : request.getTotpSecret().replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT), TOTP_SECRET);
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

	// A 2xx marks the token working, 401 or 403 marks it refused; a network failure, 429 or a server error says nothing about the token, so the saved result is kept and the call is reported as failed.
	// With the automatic sign-in saved and no token for today, a new token is made first.
	@Override
	public IndstocksStatusDto test() {
		String methodName = "test";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = currentUser();
		WealthConnectionEntity provider = providerRow();
		if (!usable(provider)) {
			throw new KarthiException(BaseError.PROVIDER_NOT_FOUND);
		}
		Map<String, String> values = valuesOf(userDao.find(userId, WealthServiceConstants.INDSTOCKS));
		if (!filled(values.get(KEY_TOKEN)) && autoReady(values)) {
			signIn(userId, provider, values);
			values = valuesOf(userDao.find(userId, WealthServiceConstants.INDSTOCKS));
		}
		if (!filled(values.get(KEY_TOKEN))) {
			throw new KarthiException(BaseError.CREDENTIALS_INCOMPLETE);
		}
		boolean worked = fetchFor(userId, provider, values, WealthServiceConstants.ACTOR_OWNER);
		if (!worked && autoReady(values) && signIn(userId, provider, values)) {
			worked = fetchFor(userId, provider, valuesOf(userDao.find(userId, WealthServiceConstants.INDSTOCKS)), WealthServiceConstants.ACTOR_OWNER);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return status();
	}

	// One task per user with the automatic sign-in saved and no token made since the last 7 in the morning. The tick calls this in the market window.
	// A refusal stops the tries until the details are saved again (a wrong MPIN or code tried over and over locks the account); a call that did not get through is tried again after 30 minutes.
	@Override
	public List<BooleanSupplier> dueTasks(int intervalMinutes) {
		List<BooleanSupplier> tasks = new ArrayList<>();
		WealthConnectionEntity provider = providerRow();
		if (!usable(provider)) {
			return tasks;
		}
		long now = clock.millis();
		for (WealthUserConnectionEntity row : userDao.findByProvider(WealthServiceConstants.INDSTOCKS)) {
			Map<String, String> values = valuesOf(row);
			if (autoReady(values) && !freshToken(values) && !filled(values.get(KEY_AUTO_OFF)) && now - millis(values.get(KEY_AUTO_AT)) >= WealthServiceConstants.INDSTOCKS_AUTO_RETRY_MILLIS) {
				String userId = row.getUserId();
				tasks.add(() -> {
					try {
						if (!signIn(userId, provider, valuesOf(userDao.find(userId, WealthServiceConstants.INDSTOCKS)))) {
							return false;
						}
						return fetchFor(userId, provider, valuesOf(userDao.find(userId, WealthServiceConstants.INDSTOCKS)), WealthServiceConstants.ACTOR_CRON);
					} catch (RuntimeException e) {
						LOGGER.warn("INDstocks automatic sign-in failed for a user: " + e.getClass().getSimpleName());
						return false;
					}
				});
				continue;
			}
			if (freshToken(values) && now - millis(values.get(KEY_FETCH_AT)) >= intervalMinutes * 60_000L - WealthServiceConstants.BROKER_DUE_TOLERANCE_MILLIS) {
				String userId = row.getUserId();
				tasks.add(() -> {
					try {
						return fetchFor(userId, provider, valuesOf(userDao.find(userId, WealthServiceConstants.INDSTOCKS)), WealthServiceConstants.ACTOR_CRON);
					} catch (KarthiException e) {
						return false;
					} catch (RuntimeException e) {
						LOGGER.warn("INDstocks timed fetch failed for a user: " + e.getClass().getSimpleName());
						return false;
					}
				});
			}
		}
		return tasks;
	}

	@Override
	public boolean remove() {
		return userDao.delete(currentUser(), WealthServiceConstants.INDSTOCKS);
	}

	@Override
	public String brokerProvider() {
		return WealthServiceConstants.INDSTOCKS;
	}

	@Override
	public boolean brokerConnected() {
		IndstocksStatusDto status = status();
		return status.isProviderOn() && (status.isTokenSet() || status.isAutoSignIn());
	}

	@Override
	public void fetchHoldings() {
		test();
	}

	@Override
	public String brokerNote() {
		return status().getFetchNote();
	}

	private boolean signIn(String userId, WealthConnectionEntity provider, Map<String, String> values) {
		values.put(KEY_AUTO_AT, String.valueOf(clock.millis()));
		try {
			String token = client.generateToken(provider.getBaseUrl(), values.get(KEY_CLIENT), values.get(KEY_MPIN), values.get(KEY_TOTP), clock.millis());
			values.put(KEY_TOKEN, token);
			values.put(KEY_TOKEN_AT, String.valueOf(clock.millis()));
			values.remove(KEY_AUTO_OFF);
			write(userId, values);
			userDao.saveCheck(userId, WealthServiceConstants.INDSTOCKS, "ok");
			return true;
		} catch (ExternalApiException e) {
			LOGGER.warn("INDstocks automatic sign-in was not completed: " + e.getMessage());
			if (e.refused()) {
				values.put(KEY_AUTO_OFF, "1");
			}
			write(userId, values);
			if (e.refused()) {
				userDao.saveCheck(userId, WealthServiceConstants.INDSTOCKS, "failed");
			}
			return false;
		}
	}

	// Reads the holdings with the saved token and keeps them as the INDstocks demat account. Returns false when INDstocks refused the token (marked failed, with a note); a call that did not get through
	// says nothing about the token and is reported as failed without changing the saved result.
	private boolean fetchFor(String userId, WealthConnectionEntity provider, Map<String, String> values, String actor) {
		List<IndstocksClient.Holding> fetched;
		try {
			fetched = client.holdings(provider.getBaseUrl(), values.get(KEY_TOKEN));
		} catch (ExternalApiException e) {
			LOGGER.warn("INDstocks fetch failed: " + e.getMessage());
			if (e.refused()) {
				values.remove(KEY_TOKEN);
				values.remove(KEY_TOKEN_AT);
				note(values, "Failed: INDstocks refused the token. Save a new token or the details for the automatic sign-in");
				write(userId, values);
				userDao.saveCheck(userId, WealthServiceConstants.INDSTOCKS, "failed");
				return false;
			}
			throw new KarthiException(BaseError.BROKER_FETCH_FAILED);
		} catch (IllegalStateException e) {
			LOGGER.warn("INDstocks fetch could not run: " + e.getMessage());
			throw new KarthiException(BaseError.BROKER_FETCH_FAILED);
		}
		String accountId = demat(userId, WealthServiceConstants.INDSTOCKS_ACCOUNT_KEY, WealthServiceConstants.BROKER_ACCOUNT_NAME, WealthServiceConstants.BROKER_SUBTYPE, WealthServiceConstants.CURRENCY_INR);
		Timestamp now = new Timestamp(clock.millis());
		List<WealthHoldingEntity> holdings = new ArrayList<>();
		for (IndstocksClient.Holding item : fetched) {
			if (item.quantity().signum() > 0) {
				holdings.add(holding(item, now));
			}
		}
		int[] result = investmentDao.saveBrokerHoldings(actor, accountId, WealthServiceConstants.INDSTOCKS, holdings);
		String usNote = saveUs(userId, provider, values.get(KEY_TOKEN), actor, now);
		captureTrades(provider.getBaseUrl(), values.get(KEY_TOKEN), userId, actor);
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_INVESTMENTS, userId);
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_ACCOUNTS, userId);
		values.put(KEY_FETCH_AT, String.valueOf(clock.millis()));
		note(values, result[0] + (result[0] == 1 ? " holding" : " holdings") + ", " + result[1] + " closed" + usNote);
		write(userId, values);
		userDao.saveCheck(userId, WealthServiceConstants.INDSTOCKS, "ok");
		LOGGER.info("INDstocks fetch done | holdings=" + result[0]);
		return true;
	}

	// Saves today's equity orders that traded (INDstocks keeps no older ones); matched to a holding by ISIN. Never fails the fetch; asked at most once every TRADES_EVERY_MINUTES per user.
	private void captureTrades(String baseUrl, String token, String userId, String actor) {
		long now = clock.millis();
		Long last = tradesAsked.get(userId);
		if (last != null && now - last < TRADES_EVERY_MINUTES * 60_000L) {
			return;
		}
		tradesAsked.put(userId, now);
		try {
			List<WealthBrokerTradeEntity> rows = new ArrayList<>();
			for (IndstocksClient.Trade t : client.trades(baseUrl, token)) {
				String symbol = (t.name().isEmpty() ? t.isin() : t.name()).toUpperCase(java.util.Locale.ROOT);
				if (symbol.isEmpty()) {
					continue;
				}
				WealthBrokerTradeEntity row = new WealthBrokerTradeEntity();
				row.setTradeId(t.id());
				row.setSymbol(symbol.length() > TRADE_SYMBOL_MAX ? symbol.substring(0, TRADE_SYMBOL_MAX) : symbol);
				row.setIsin(t.isin().isEmpty() ? null : t.isin());
				row.setSide(t.side().toLowerCase(java.util.Locale.ROOT));
				row.setQuantity(t.quantity());
				row.setPrice(t.price());
				row.setTradeDate(t.day());
				rows.add(row);
			}
			if (!rows.isEmpty()) {
				investmentDao.saveBrokerTrades(actor, userId, WealthServiceConstants.INDSTOCKS, rows);
			}
		} catch (RuntimeException e) {
			LOGGER.warn("INDstocks trades not saved: " + e.getMessage());
		}
	}

	// The US stocks of the same account, in their own USD account. Never fails the fetch: a US stocks account that cannot be read is only said in the note. Returns the text added to the note.
	private String saveUs(String userId, WealthConnectionEntity provider, String token, String actor, Timestamp now) {
		try {
			List<IndstocksClient.Holding> us = client.usHoldings(provider.getBaseUrl(), token);
			List<WealthHoldingEntity> holdings = new ArrayList<>();
			for (IndstocksClient.Holding item : us) {
				if (item.quantity().signum() > 0) {
					holdings.add(usHolding(item, now));
				}
			}
			PaginationDto lookup = new PaginationDto();
			lookup.setUserId(userId);
			if (holdings.isEmpty() && accountDao.findByUser(lookup).stream().noneMatch(a -> WealthServiceConstants.INDSTOCKS_US_ACCOUNT_KEY.equals(a.getAccountKey()))) {
				return "";
			}
			String accountId = demat(userId, WealthServiceConstants.INDSTOCKS_US_ACCOUNT_KEY, WealthServiceConstants.INDSTOCKS_US_ACCOUNT_NAME, WealthServiceConstants.SUBTYPE_US_BROKERAGE, WealthServiceConstants.CURRENCY_USD);
			int[] result = investmentDao.saveBrokerHoldings(actor, accountId, WealthServiceConstants.INDSTOCKS, holdings);
			return "; " + result[0] + " US " + (result[0] == 1 ? "stock" : "stocks") + ", " + result[1] + " closed";
		} catch (RuntimeException e) {
			LOGGER.warn("INDstocks US stocks were not read (" + e.getClass().getSimpleName() + ")");
			return "; US stocks not read";
		}
	}

	// A US share: priced in USD from Yahoo under its own ticker; an existing instrument is never changed.
	private static WealthHoldingEntity usHolding(IndstocksClient.Holding item, Timestamp now) {
		String symbol = item.symbol().toUpperCase(Locale.ROOT);
		WealthInstrumentEntity share = new WealthInstrumentEntity();
		share.setAssetClass(WealthServiceConstants.INSTRUMENT_CLASS_US_EQUITY);
		share.setSymbol(symbol);
		share.setName(symbol);
		share.setCurrency(WealthServiceConstants.CURRENCY_USD);
		share.setUnit(WealthServiceConstants.INSTRUMENT_UNIT_SHARE);
		share.setPriceSource(WealthServiceConstants.PRICE_SOURCE_YAHOO);
		share.setPriceSourceSymbol(symbol);
		WealthHoldingEntity holding = new WealthHoldingEntity();
		holding.setInstrument(share);
		holding.setQuantity(item.quantity());
		holding.setInvestedValue(item.quantity().multiply(item.averagePrice()).max(BigDecimal.ZERO));
		holding.setAsOf(now);
		return holding;
	}

	private void note(Map<String, String> values, String text) {
		values.put(KEY_NOTE, text.length() > WealthServiceConstants.FETCH_NOTE_MAX_LENGTH ? text.substring(0, WealthServiceConstants.FETCH_NOTE_MAX_LENGTH) : text);
	}

	// The owner's INDstocks demat account, created on the first fetch.
	private String demat(String userId, String key, String name, String subtype, String currency) {
		PaginationDto lookup = new PaginationDto();
		lookup.setUserId(userId);
		return accountDao.findByUser(lookup).stream().filter(a -> key.equals(a.getAccountKey())).findFirst().map(WealthAccountEntity::getId)
				.orElseGet(() -> {
					WealthAccountEntity entity = new WealthAccountEntity();
					entity.setActor(WealthServiceConstants.ACTOR_OWNER);
					entity.setUserId(userId);
					entity.setAccountKey(key);
					entity.setBankName(WealthServiceConstants.INDSTOCKS_BANK_NAME);
					entity.setAccountName(name);
					entity.setSubtypeCode(subtype);
					entity.setCurrency(currency);
					WealthAccountEntity created = accountDao.insert(entity);
					return created == null ? accountDao.findByUser(lookup).stream().filter(a -> key.equals(a.getAccountKey())).findFirst()
							.orElseThrow(() -> new KarthiException(BaseError.WEALTH_ACCOUNT_NOT_FOUND)).getId() : created.getId();
				});
	}

	// NSE symbols carry the Yahoo form (LT.NS) so the price job can pick them up, as for the other brokers; INDstocks does not say the exchange, so NSE is used. An existing instrument is never changed.
	private static WealthHoldingEntity holding(IndstocksClient.Holding item, Timestamp now) {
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

	// A token made after the last 7 in the morning (India time) is still good.
	private boolean freshToken(Map<String, String> values) {
		long madeAt = millis(values.get(KEY_TOKEN_AT));
		if (filled(values.get(KEY_TOKEN)) && madeAt <= 0) {
			return true;
		}
		if (!filled(values.get(KEY_TOKEN))) {
			return false;
		}
		ZonedDateTime now = ZonedDateTime.now(clock.withZone(INDIA));
		ZonedDateTime lastEnd = now.withHour(WealthServiceConstants.INDSTOCKS_TOKEN_END_HOUR).withMinute(0).withSecond(0).withNano(0);
		if (lastEnd.isAfter(now)) {
			lastEnd = lastEnd.minusDays(1);
		}
		return madeAt >= lastEnd.toInstant().toEpochMilli();
	}

	private static boolean autoReady(Map<String, String> values) {
		return filled(values.get(KEY_CLIENT)) && filled(values.get(KEY_MPIN)) && filled(values.get(KEY_TOTP));
	}

	// A blank value keeps what is saved; a filled one must fit its pattern and replaces it. Returns whether the saved value changed.
	private static boolean put(Map<String, String> values, String key, String value, Pattern pattern) {
		if (value.isEmpty()) {
			return false;
		}
		if (!pattern.matcher(value).matches()) {
			throw new KarthiException(BaseError.PROVIDER_INVALID);
		}
		return !value.equals(values.put(key, value));
	}

	private Map<String, String> valuesOf(WealthUserConnectionEntity row) {
		String stored = row == null ? null : cipher.decrypt(row.getCredentialEnc());
		Map<String, String> values = new LinkedHashMap<>();
		if (!filled(stored)) {
			return values;
		}
		if (!stored.trim().startsWith("{")) {
			values.put(KEY_TOKEN, stored.trim());
			return values;
		}
		try {
			values.putAll(JSON.readValue(stored, new TypeReference<Map<String, String>>() {
			}));
		} catch (IOException e) {
			LOGGER.warn("The saved INDstocks values could not be read");
		}
		return values;
	}

	private void write(String userId, Map<String, String> values) {
		String json;
		try {
			json = JSON.writeValueAsString(values);
		} catch (IOException e) {
			throw new IllegalStateException("The INDstocks values could not be written", e);
		}
		WealthUserConnectionEntity own = new WealthUserConnectionEntity();
		own.setUserId(userId);
		own.setProvider(WealthServiceConstants.INDSTOCKS);
		own.setCredentialEnc(cipher.encrypt(json));
		String hint = values.getOrDefault(KEY_CLIENT, values.getOrDefault(KEY_TOKEN, ""));
		own.setKeyHint(hint.length() > WealthServiceConstants.KEY_HINT_LENGTH ? hint.substring(hint.length() - WealthServiceConstants.KEY_HINT_LENGTH) : null);
		own.setEnabled(true);
		userDao.upsert(own);
	}

	private WealthConnectionEntity providerRow() {
		return connectionDao.findAll().stream().filter(r -> WealthServiceConstants.INDSTOCKS.equals(r.getProvider())).findFirst().orElse(null);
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
