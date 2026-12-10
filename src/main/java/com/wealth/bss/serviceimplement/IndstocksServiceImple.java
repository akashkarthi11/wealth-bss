package com.wealth.bss.serviceimplement;

import java.io.IOException;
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
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthUserConnectionDao;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.common.model.entity.WealthUserConnectionEntity;
import com.wealth.bss.config.IndstocksClient;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.UpstoxClient;
import com.wealth.bss.constants.WealthServiceConstants;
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
	private static final Pattern CLIENT_ID = Pattern.compile("^[A-Za-z0-9._-]{4,200}$");
	private static final Pattern MPIN = Pattern.compile("^[0-9]{4,8}$");
	private static final Pattern TOTP_SECRET = Pattern.compile("^[A-Z2-7]{16,128}$");

	private final IfWealthConnectionDao connectionDao;
	private final IfWealthUserConnectionDao userDao;
	private final SettingsCipher cipher;
	private final IndstocksClient client;
	private final Clock clock;

	@Autowired
	public IndstocksServiceImple(IfWealthConnectionDao connectionDao, IfWealthUserConnectionDao userDao, SettingsCipher cipher, IndstocksClient client) {
		this(connectionDao, userDao, cipher, client, Clock.system(INDIA));
	}

	public IndstocksServiceImple(IfWealthConnectionDao connectionDao, IfWealthUserConnectionDao userDao, SettingsCipher cipher, IndstocksClient client, Clock clock) {
		this.connectionDao = connectionDao;
		this.userDao = userDao;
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
		int code = probe(provider, values.get(KEY_TOKEN));
		if ((code == 401 || code == 403) && autoReady(values) && !filled(values.get(KEY_AUTO_OFF)) && signIn(userId, provider, values)) {
			code = probe(provider, valuesOf(userDao.find(userId, WealthServiceConstants.INDSTOCKS)).get(KEY_TOKEN));
		}
		if (code >= 200 && code < 300) {
			userDao.saveCheck(userId, WealthServiceConstants.INDSTOCKS, "ok");
		} else if (code == 401 || code == 403) {
			userDao.saveCheck(userId, WealthServiceConstants.INDSTOCKS, "failed");
		} else {
			throw new KarthiException(BaseError.BROKER_FETCH_FAILED);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return status();
	}

	// One task per user with the automatic sign-in saved and no token made since the last 7 in the morning. The tick calls this in the market window.
	// A refusal stops the tries until the details are saved again (a wrong MPIN or code tried over and over locks the account); a call that did not get through is tried again after 30 minutes.
	@Override
	public List<BooleanSupplier> dueTasks() {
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
						return signIn(userId, provider, valuesOf(userDao.find(userId, WealthServiceConstants.INDSTOCKS)));
					} catch (RuntimeException e) {
						LOGGER.warn("INDstocks automatic sign-in failed for a user: " + e.getClass().getSimpleName());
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
		} catch (UpstoxClient.Failure e) {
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

	private int probe(WealthConnectionEntity provider, String token) {
		try {
			return client.probe(provider.getBaseUrl(), token);
		} catch (IllegalStateException e) {
			LOGGER.warn("INDstocks test could not run: " + e.getMessage());
			throw new KarthiException(BaseError.BROKER_FETCH_FAILED);
		}
	}

	// A token made after the last 7 in the morning (India time) is still good.
	private boolean freshToken(Map<String, String> values) {
		long madeAt = millis(values.get(KEY_TOKEN_AT));
		if (!filled(values.get(KEY_TOKEN)) || madeAt <= 0) {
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
