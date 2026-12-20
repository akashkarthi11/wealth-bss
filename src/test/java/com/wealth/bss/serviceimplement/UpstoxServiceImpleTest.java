package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.wealth.bss.common.model.dao.IfWealthAccountBalanceDao;
import com.wealth.bss.common.model.dao.IfWealthAccountDao;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthInvestmentDao;
import com.wealth.bss.common.model.dao.IfWealthUserConnectionDao;
import com.wealth.bss.common.model.entity.WealthAccountEntity;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.common.model.entity.WealthHoldingEntity;
import com.wealth.bss.common.model.entity.WealthUserConnectionEntity;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.UpstoxClient;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.admin.UpstoxSaveRequestDto;
import com.wealth.common.model.dto.admin.UpstoxSessionRequestDto;
import com.wealth.common.model.dto.admin.UpstoxStatusDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// The user's own Upstox connection, against a local server that answers like Upstox. The clock is 1 December 2026, 10:30 India time.
class UpstoxServiceImpleTest {

	private static final String KEY = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());
	private static final String USER = "11111111-1111-1111-1111-111111111111";
	private static final String ACCOUNT = "22222222-2222-2222-2222-222222222222";
	private static final String REDIRECT = "https://wealthapp-pro.vercel.app/my-connections";
	private static final Instant NOW = Instant.parse("2026-12-01T05:00:00Z");

	private HttpServer server;
	private IfWealthConnectionDao connections;
	private IfWealthUserConnectionDao users;
	private IfWealthAccountDao accounts;
	private IfWealthInvestmentDao investments;
	private IfWealthAccountBalanceDao balances;
	private IfNexusReadService read;
	private WealthConnectionEntity provider;
	private final Map<String, WealthUserConnectionEntity> store = new HashMap<>();
	private final AtomicReference<String> sessionBody = new AtomicReference<>();
	private final AtomicReference<String> holdingsAuth = new AtomicReference<>();
	private final AtomicReference<String> totpBody = new AtomicReference<>();
	private final AtomicReference<String> totpApiKey = new AtomicReference<>();
	private final java.util.concurrent.atomic.AtomicInteger totpCalls = new java.util.concurrent.atomic.AtomicInteger();
	private volatile int totpStatus = 200;
	private volatile int sessionCode = 200;
	private volatile int holdingsCode = 200;
	private volatile String holdingsAnswer = "{\"status\":\"success\",\"data\":[]}";
	private volatile String tradesAnswer = "{\"status\":\"success\",\"data\":[],\"meta_data\":{\"page\":{\"page_number\":1,\"total_pages\":1}}}";
	private volatile int tradesCode = 200;
	private final java.util.List<String> tradeQueries = new java.util.concurrent.CopyOnWriteArrayList<>();

	@BeforeEach
	void setUp() throws IOException {
		RequestHeaderUtil.setUserId(USER);
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/v2/login/authorization/token", exchange -> {
			sessionBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			reply(exchange, sessionCode, sessionCode == 200 ? "{\"email\":\"a@b.c\",\"user_id\":\"U1\",\"access_token\":\"the-access\",\"extended_token\":null}"
					: "{\"status\":\"error\",\"errors\":[{\"errorCode\":\"UDAPI100016\",\"message\":\"Invalid Auth code\"}]}");
		});
		server.createContext("/v2/totp-login/authorization/token", exchange -> {
			totpCalls.incrementAndGet();
			totpBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			totpApiKey.set(exchange.getRequestHeaders().getFirst("x-api-key"));
			reply(exchange, totpStatus, totpStatus == 200 ? "{\"status\":\"success\",\"data\":{\"access_token\":\"the-auto-access\"}}" : "{\"status\":\"error\"}");
		});
		server.createContext("/v2/portfolio/long-term-holdings", exchange -> {
			holdingsAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
			reply(exchange, holdingsCode, holdingsCode == 200 ? holdingsAnswer : "{\"status\":\"error\"}");
		});
		server.createContext("/v2/user/get-funds-and-margin", exchange -> reply(exchange, 200, "{\"status\":\"success\",\"data\":{\"equity\":{\"used_margin\":0.8,\"available_margin\":1250.75}}}"));
		server.createContext("/v2/charges/historical-trades", exchange -> {
			tradeQueries.add(exchange.getRequestURI().getQuery());
			reply(exchange, tradesCode, tradesCode == 200 ? tradesAnswer : "{\"status\":\"error\"}");
		});
		server.start();
		connections = mock(IfWealthConnectionDao.class);
		users = mock(IfWealthUserConnectionDao.class);
		accounts = mock(IfWealthAccountDao.class);
		investments = mock(IfWealthInvestmentDao.class);
		balances = mock(IfWealthAccountBalanceDao.class);
		read = mock(IfNexusReadService.class);
		provider = new WealthConnectionEntity();
		provider.setProvider("upstox");
		provider.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
		provider.setEnabled(true);
		when(connections.findAll()).thenAnswer(i -> List.of(provider));
		store.clear();
		when(users.find(any(), any())).thenAnswer(i -> store.get(i.getArgument(0) + "|" + i.getArgument(1)));
		when(users.upsert(any())).thenAnswer(i -> {
			WealthUserConnectionEntity e = i.getArgument(0);
			WealthUserConnectionEntity old = store.get(e.getUserId() + "|" + e.getProvider());
			if (old != null) {
				e.setLastStatus(old.getLastStatus());
				e.setLastCheckedAt(old.getLastCheckedAt());
			}
			store.put(e.getUserId() + "|" + e.getProvider(), e);
			return e;
		});
		when(users.saveCheck(any(), any(), any())).thenAnswer(i -> {
			WealthUserConnectionEntity e = store.get(i.getArgument(0) + "|" + i.getArgument(1));
			if (e != null) {
				e.setLastStatus(i.getArgument(2));
				e.setLastCheckedAt(new Timestamp(1_000L));
			}
			return e;
		});
		when(users.findByProvider(any())).thenAnswer(i -> new java.util.ArrayList<>(store.values()));
		when(users.delete(any(), any())).thenAnswer(i -> store.remove(i.getArgument(0) + "|" + i.getArgument(1)) != null);
		WealthAccountEntity demat = new WealthAccountEntity();
		demat.setId(ACCOUNT);
		demat.setAccountKey("upstox-demat");
		when(accounts.findByUser(any())).thenReturn(List.of(demat));
		when(investments.saveBrokerHoldings(any(), any(), any(), any())).thenReturn(new int[] { 2, 0 });
		when(balances.findLatestByUser(any())).thenReturn(List.of());
	}

	@AfterEach
	void tearDown() {
		server.stop(0);
		RequestHeaderUtil.clear();
	}

	private static void reply(HttpExchange exchange, int code, String body) throws IOException {
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", "application/json");
		exchange.sendResponseHeaders(code, bytes.length);
		exchange.getResponseBody().write(bytes);
		exchange.close();
	}

	private UpstoxServiceImple service(Instant at) {
		return new UpstoxServiceImple(connections, users, accounts, investments, balances, new SettingsCipher(KEY), new UpstoxClient(), read, Clock.fixed(at, ZoneId.of("Asia/Kolkata")));
	}

	private static UpstoxSaveRequestDto keys(String key, String secret, String redirect) {
		UpstoxSaveRequestDto request = new UpstoxSaveRequestDto();
		request.setApiKey(key);
		request.setApiSecret(secret);
		request.setRedirectUri(redirect);
		return request;
	}

	private static UpstoxSessionRequestDto token(String value) {
		UpstoxSessionRequestDto request = new UpstoxSessionRequestDto();
		request.setCode(value);
		return request;
	}

	private static String code(Runnable call) {
		return assertThrows(KarthiException.class, call::run).getMessage();
	}

	private void signedInToday() {
		service(NOW).save(keys("mykey123", "mysecret456", REDIRECT));
		service(NOW).session(token("abc123"));
	}

	@Test
	void theKeysAreSavedEncryptedAndTheStatusNeverCarriesThemButGivesTheSignInAddress() {
		UpstoxStatusDto before = service(NOW).status();
		assertFalse(before.isApiKeySet() || before.isSecretSet() || before.isSignedIn());
		assertNull(before.getLoginUrl());

		UpstoxStatusDto saved = service(NOW).save(keys(" mykey123 ", "mysecret456", REDIRECT));

		assertTrue(saved.isProviderOn() && saved.isApiKeySet() && saved.isSecretSet());
		assertFalse(saved.isSignedIn());
		assertEquals(REDIRECT, saved.getRedirectUri());
		assertEquals("https://api.upstox.com/v2/login/authorization/dialog?response_type=code&client_id=mykey123&redirect_uri=https%3A%2F%2Fwealthapp-pro.vercel.app%2Fmy-connections&state=upstox", saved.getLoginUrl());
		WealthUserConnectionEntity row = store.get(USER + "|upstox");
		assertFalse(row.getCredentialEnc().contains("mysecret456"), "stored encrypted");
		assertEquals("y123", row.getKeyHint());
	}

	@Test
	void theSignInAddressWaitsForTheRedirectAddress() {
		assertNull(service(NOW).save(keys("mykey123", "mysecret456", "")).getLoginUrl());
		assertEquals(BaseError.CREDENTIALS_INCOMPLETE, code(() -> service(NOW).session(token("abc123"))));
	}

	@Test
	void aBadValueOrNoProviderIsRefused() {
		assertEquals(BaseError.PROVIDER_INVALID, code(() -> service(NOW).save(null)));
		assertEquals(BaseError.PROVIDER_INVALID, code(() -> service(NOW).save(keys("has space", "x", REDIRECT))));
		assertEquals(BaseError.PROVIDER_INVALID, code(() -> service(NOW).save(keys("k".repeat(201), "x", REDIRECT))));
		assertEquals(BaseError.PROVIDER_INVALID, code(() -> service(NOW).save(keys("mykey123", "x", "ftp://x.example/back"))));
		assertEquals(BaseError.PROVIDER_INVALID, code(() -> service(NOW).save(keys("mykey123", "x", "http://example.com/back"))));
		assertEquals(BaseError.PROVIDER_INVALID, code(() -> service(NOW).save(keys("mykey123", "x", "https://" + "a".repeat(300)))));
		when(connections.findAll()).thenReturn(List.of());
		assertEquals(BaseError.PROVIDER_NOT_FOUND, code(() -> service(NOW).save(keys("mykey123", "mysecret456", REDIRECT))));
		assertEquals(BaseError.PROVIDER_NOT_FOUND, code(() -> service(NOW).session(token("abc123"))));
		assertEquals(BaseError.PROVIDER_NOT_FOUND, code(() -> service(NOW).fetch()));
	}

	@Test
	void theSignInCodeIsExchangedWithTheRegisteredAddressAndLastsUntilHalfPastThreeTheNextMorning() {
		service(NOW).save(keys("mykey123", "mysecret456", REDIRECT));

		UpstoxStatusDto status = service(NOW).session(token(REDIRECT + "?code=abc123&state=x"));

		assertTrue(status.isSignedIn());
		assertEquals("ok", status.getStatus());
		assertEquals("code=abc123&client_id=mykey123&client_secret=mysecret456&redirect_uri=https%3A%2F%2Fwealthapp-pro.vercel.app%2Fmy-connections&grant_type=authorization_code", sessionBody.get());
		assertTrue(service(Instant.parse("2026-12-01T21:59:00Z")).status().isSignedIn(), "03:29 the next morning");
		assertFalse(service(Instant.parse("2026-12-01T22:01:00Z")).status().isSignedIn(), "03:31 the next morning");
	}

	@Test
	void aSignInNeedsTheKeysAndARealCodeAndARefusalIsRecorded() {
		assertEquals(BaseError.CREDENTIALS_INCOMPLETE, code(() -> service(NOW).session(token("abc123"))));
		service(NOW).save(keys("mykey123", "mysecret456", REDIRECT));
		for (String bad : new String[] { null, "", "has space", "https://x.example/?other=1", "a".repeat(201) }) {
			assertEquals(BaseError.PROVIDER_INVALID, code(() -> service(NOW).session(token(bad))), String.valueOf(bad));
		}
		sessionCode = 401;
		assertEquals(BaseError.BROKER_FETCH_FAILED, code(() -> service(NOW).session(token("abc123"))));
		assertEquals("failed", service(NOW).status().getStatus());
		assertFalse(service(NOW).status().isSignedIn());
	}

	@Test
	void theTradeHistoryOfFourFinancialYearsIsSavedAndATradeFailureNeverFailsTheFetch() {
		signedInToday();
		tradesAnswer = "{\"status\":\"success\",\"data\":[{\"exchange\":\"NSE\",\"segment\":\"EQ\",\"quantity\":4,\"trade_id\":\"75217259\",\"trade_date\":\"2025-03-28\",\"transaction_type\":\"BUY\","
				+ "\"scrip_name\":\"RELIANCE INDS\",\"price\":2252.35,\"isin\":\"INE002A01018\",\"symbol\":\"RELIANCE\"},"
				+ "{\"exchange\":\"NSE\",\"quantity\":0,\"trade_id\":\"1\",\"trade_date\":\"2025-03-28\",\"transaction_type\":\"BUY\",\"symbol\":\"ZERO\",\"price\":1},"
				+ "{\"exchange\":\"NSE\",\"quantity\":1,\"trade_id\":\"2\",\"trade_date\":\"bad\",\"transaction_type\":\"SELL\",\"symbol\":\"NODATE\",\"price\":1}],"
				+ "\"meta_data\":{\"page\":{\"page_number\":1,\"total_pages\":1}}}";

		assertEquals("ok", service(NOW).fetch().getStatus());

		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<com.wealth.bss.common.model.entity.WealthBrokerTradeEntity>> saved = ArgumentCaptor.forClass(List.class);
		verify(investments).saveBrokerTrades(eq("owner"), eq(USER), eq("upstox"), saved.capture());
		assertEquals(4, saved.getValue().size(), "one good row for each of the four financial-year asks; zero quantity and a bad date are left out");
		assertEquals(4, tradeQueries.size());
		assertTrue(tradeQueries.get(0).contains("segment=EQ") && tradeQueries.get(0).contains("start_date=2026-04-01") && tradeQueries.get(0).contains("end_date=2026-12-01"), tradeQueries.get(0));
		assertTrue(tradeQueries.get(3).contains("start_date=2023-04-01") && tradeQueries.get(3).contains("end_date=2024-03-31"), tradeQueries.get(3));
		var row = saved.getValue().get(0);
		assertEquals("RELIANCE", row.getSymbol());
		assertEquals("INE002A01018", row.getIsin());
		assertEquals("buy", row.getSide());
		assertEquals(java.time.LocalDate.parse("2025-03-28"), row.getTradeDate());

		tradesCode = 400;
		org.mockito.Mockito.clearInvocations(investments);
		assertEquals("ok", service(Instant.parse("2026-12-01T12:00:00Z")).fetch().getStatus(), "a refused trade history does not fail the holdings fetch");
		verify(investments, org.mockito.Mockito.never()).saveBrokerTrades(any(), any(), any(), any());
	}

	@Test
	void theHoldingsGoToTheUsersUpstoxDematAccountWithTheCash() {
		signedInToday();
		holdingsAnswer = "{\"status\":\"success\",\"data\":["
				+ "{\"trading_symbol\":\"INFY\",\"exchange\":\"NSE\",\"isin\":\"INE009A01021\",\"quantity\":10,\"t1_quantity\":0,\"average_price\":1400.5,\"last_price\":1500,\"close_price\":1490,\"pnl\":995,\"product\":\"D\"},"
				+ "{\"tradingsymbol\":\"BAJAJ-AUTO\",\"exchange\":\"BSE\",\"isin\":\"INE917I01010\",\"quantity\":5,\"t1_quantity\":3,\"average_price\":9000,\"last_price\":9100,\"product\":\"D\"},"
				+ "{\"trading_symbol\":\"SOLD\",\"exchange\":\"NSE\",\"quantity\":0,\"t1_quantity\":0,\"average_price\":10,\"last_price\":11}]}";

		UpstoxStatusDto status = service(NOW).fetch();

		assertEquals("Bearer the-access", holdingsAuth.get());
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<WealthHoldingEntity>> saved = ArgumentCaptor.forClass(List.class);
		verify(investments).saveBrokerHoldings(eq("owner"), eq(ACCOUNT), eq("upstox"), saved.capture());
		assertEquals(2, saved.getValue().size(), "a holding of zero is left out");
		WealthHoldingEntity infy = saved.getValue().get(0);
		assertEquals("INFY", infy.getInstrument().getSymbol());
		assertEquals("INFY.NS", infy.getInstrument().getPriceSourceSymbol());
		assertEquals(0, new BigDecimal("14005").compareTo(infy.getInvestedValue()));
		WealthHoldingEntity bajaj = saved.getValue().get(1);
		assertEquals("BAJAJ-AUTO", bajaj.getInstrument().getSymbol(), "a dash inside the symbol is kept, and the older field name is read too");
		assertEquals("BAJAJ-AUTO.BO", bajaj.getInstrument().getPriceSourceSymbol());
		assertEquals(0, new BigDecimal("5").compareTo(bajaj.getQuantity()), "the quantity as Upstox states it");
		verify(balances).insert(org.mockito.ArgumentMatchers.argThat(b -> ACCOUNT.equals(b.getAccountId()) && new BigDecimal("1250.75").compareTo(b.getBalance()) == 0 && "reported".equals(b.getStatus())));
		verify(read).evict("investments", USER);
		assertEquals("2 holdings, 0 closed", status.getFetchNote());
		assertEquals("ok", status.getStatus());
	}

	@Test
	void aFetchWithoutTodaysSignInAsksForItAndARefusedAccessIsDropped() {
		service(NOW).save(keys("mykey123", "mysecret456", REDIRECT));
		assertEquals(BaseError.BROKER_SIGN_IN_NEEDED, code(() -> service(NOW).fetch()));
		service(NOW).session(token("abc123"));
		assertEquals(BaseError.BROKER_SIGN_IN_NEEDED, code(() -> service(Instant.parse("2026-12-02T03:00:00Z")).fetch()), "the next day");

		holdingsCode = 401;
		assertEquals(BaseError.BROKER_SIGN_IN_NEEDED, code(() -> service(NOW).fetch()));
		UpstoxStatusDto status = service(NOW).status();
		assertFalse(status.isSignedIn());
		assertEquals("failed", status.getStatus());
		assertEquals("Failed: Upstox asks you to sign in again", status.getFetchNote());
		verify(investments, never()).saveBrokerHoldings(any(), any(), any(), any());
	}

	@Test
	void aServerErrorKeepsTheSignInAndSaysTheFetchFailed() {
		signedInToday();
		holdingsCode = 500;
		assertEquals(BaseError.BROKER_FETCH_FAILED, code(() -> service(NOW).fetch()));
		assertTrue(service(NOW).status().isSignedIn());
		assertEquals("Failed: Upstox answered HTTP 500", service(NOW).status().getFetchNote());
	}

	@Test
	void theTimedFetchTakesOnlyUsersSignedInTodayWhoseLastFetchIsOlderThanTheInterval() {
		service(NOW).save(keys("mykey123", "mysecret456", REDIRECT));
		assertEquals(0, service(NOW).dueTasks(15).size(), "no sign-in today");
		service(NOW).session(token("abc123"));
		List<java.util.function.BooleanSupplier> due = service(NOW).dueTasks(15);
		assertEquals(1, due.size());
		assertTrue(due.get(0).getAsBoolean());
		verify(investments).saveBrokerHoldings(eq("cron"), eq(ACCOUNT), eq("upstox"), any());
		verify(read).evict("investments", USER);
		assertEquals(0, service(NOW.plusSeconds(600)).dueTasks(15).size(), "fetched ten minutes ago");
		assertEquals(1, service(NOW.plusSeconds(900)).dueTasks(15).size(), "the interval has passed");
	}

	@Test
	void aTimedFetchThatUpstoxRefusesFailsOnThatUserAndDropsTheSignIn() {
		signedInToday();
		holdingsCode = 401;
		assertFalse(service(NOW).dueTasks(15).get(0).getAsBoolean());
		assertFalse(service(NOW).status().isSignedIn());
		assertEquals(0, service(NOW.plusSeconds(3600)).dueTasks(15).size(), "no sign-in, so it is not tried again");
		provider.setEnabled(false);
		assertEquals(0, service(NOW).dueTasks(15).size());
	}

	private static UpstoxSaveRequestDto auto(String key, String pin, String secret) {
		UpstoxSaveRequestDto request = new UpstoxSaveRequestDto();
		request.setApiKey(key);
		request.setPin(pin);
		request.setTotpSecret(secret);
		return request;
	}

	private static final String SECRET = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";

	@Test
	void savingTheKeyPinAndTotpSecretSignsInAtOnceWithACodeMadeFromTheSecretAndNeverReturnsThem() throws Exception {
		UpstoxStatusDto status = service(NOW).save(auto("mykey123", "123456", "gezd gnbv-gy3t qojq gezd gnbv gy3t qojq"));
		assertEquals(1, totpCalls.get());
		assertEquals("mykey123", totpApiKey.get());
		assertEquals("123456", new com.fasterxml.jackson.databind.ObjectMapper().readTree(totpBody.get()).path("pin").asText());
		assertEquals(UpstoxClient.totpCode(SECRET, NOW.toEpochMilli()), new com.fasterxml.jackson.databind.ObjectMapper().readTree(totpBody.get()).path("totp").asText());
		assertTrue(status.isSignedIn() && status.isAutoSignIn() && status.isPinSet() && status.isTotpSet());
		assertEquals("Signed in automatically", status.getFetchNote());
		String stored = new SettingsCipher(KEY).decrypt(store.get(USER + "|upstox").getCredentialEnc());
		assertTrue(stored.contains("\"totpSecret\":\"" + SECRET + "\""), "kept normalised, inside the encrypted block");
		assertFalse(status.toString().contains("123456"));
		service(NOW).fetch();
		assertEquals("Bearer the-auto-access", holdingsAuth.get());
	}

	@Test
	void aPressedFetchSignsInFirstWithTheSavedDetailsEvenAfterARefusalAndLeavesAFailureInTheNote() {
		totpStatus = 400;
		service(NOW).save(auto("mykey123", "123456", SECRET));
		assertEquals(1, totpCalls.get());
		UpstoxStatusDto failed = service(NOW).fetch();
		assertEquals(2, totpCalls.get(), "tried again because the user pressed it");
		assertEquals("failed", failed.getStatus());
		assertTrue(failed.getFetchNote().startsWith("Failed: Upstox refused the automatic sign-in"));
		totpStatus = 200;
		UpstoxStatusDto worked = service(NOW).fetch();
		assertTrue(worked.isSignedIn());
		assertEquals(3, totpCalls.get());
	}

	@Test
	void aWrongShapePinOrSecretIsRefusedBeforeAnythingIsSaved() {
		assertEquals(BaseError.PROVIDER_INVALID, code(() -> service(NOW).save(auto("mykey123", "12ab", SECRET))));
		assertEquals(BaseError.PROVIDER_INVALID, code(() -> service(NOW).save(auto("mykey123", "123456", "not base32 !!"))));
		assertEquals(BaseError.PROVIDER_INVALID, code(() -> service(NOW).save(auto("mykey123", "123456", "ABC"))));
		assertEquals(0, totpCalls.get());
	}

	@Test
	void upstoxRefusingTheAutomaticSignInStopsFurtherTriesUntilNewDetailsAreSaved() {
		totpStatus = 400;
		UpstoxStatusDto status = service(NOW).save(auto("mykey123", "123456", SECRET));
		assertFalse(status.isSignedIn() || status.isAutoSignIn());
		assertEquals("failed", status.getStatus());
		assertTrue(status.getFetchNote().startsWith("Failed: Upstox refused the automatic sign-in"));
		assertEquals(0, service(NOW.plusSeconds(7200)).dueTasks(15).size(), "refused: never tried again by itself");
		assertEquals(1, totpCalls.get());
		totpStatus = 200;
		assertTrue(service(NOW).save(auto("", "654321", "")).isSignedIn(), "a new PIN lifts the stop and signs in");
		assertEquals(2, totpCalls.get());
	}

	@Test
	void aCallThatDidNotGetThroughIsTriedAgainByTheTimedTaskAfterThirtyMinutesAndTheDayStartsWithTheAutomaticSignIn() {
		totpStatus = 500;
		assertFalse(service(NOW).save(auto("mykey123", "123456", SECRET)).isSignedIn());
		assertEquals(0, service(NOW.plusSeconds(1700)).dueTasks(15).size(), "less than thirty minutes");
		totpStatus = 200;
		List<java.util.function.BooleanSupplier> due = service(NOW.plusSeconds(1800)).dueTasks(15);
		assertEquals(1, due.size());
		assertTrue(due.get(0).getAsBoolean());
		verify(investments).saveBrokerHoldings(eq("cron"), eq(ACCOUNT), eq("upstox"), any());
		assertTrue(service(NOW.plusSeconds(1800)).status().isSignedIn());
		// next morning after 3:30 the day's access has ended and the automatic sign-in is due again
		Instant nextDay = NOW.plusSeconds(24 * 3600);
		totpCalls.set(0);
		assertEquals(1, service(nextDay).dueTasks(15).size());
		assertTrue(service(nextDay).dueTasks(15).get(0).getAsBoolean());
		assertEquals(1, totpCalls.get());
	}

	@Test
	void changingTheKeyOrTheRedirectAddressEndsTheSignInAndRemoveDeletesEverything() {
		signedInToday();
		assertTrue(service(NOW).save(keys("", "", "")).isSignedIn(), "blank values keep everything");
		assertFalse(service(NOW).save(keys("otherkey9", "", "")).isSignedIn());
		service(NOW).save(keys("mykey123", "mysecret456", REDIRECT));
		service(NOW).session(token("abc123"));
		assertFalse(service(NOW).save(keys("", "", "https://other.example/back")).isSignedIn(), "the redirect address belongs to the sign-in too");
		assertTrue(service(NOW).remove());
		assertFalse(service(NOW).remove());
		assertFalse(service(NOW).status().isApiKeySet());
	}
}
