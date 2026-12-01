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
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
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
import com.wealth.bss.config.ZerodhaClient;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.admin.ZerodhaSaveRequestDto;
import com.wealth.common.model.dto.admin.ZerodhaSessionRequestDto;
import com.wealth.common.model.dto.admin.ZerodhaStatusDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// The user's own Zerodha connection, against a local server that answers like Kite Connect. The clock is 1 December 2026, 10:30 India time.
class ZerodhaServiceImpleTest {

	private static final String KEY = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());
	private static final String USER = "11111111-1111-1111-1111-111111111111";
	private static final String ACCOUNT = "22222222-2222-2222-2222-222222222222";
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
	private volatile int sessionCode = 200;
	private volatile int holdingsCode = 200;
	private volatile String holdingsAnswer = "{\"status\":\"success\",\"data\":[]}";

	@BeforeEach
	void setUp() throws IOException {
		RequestHeaderUtil.setUserId(USER);
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/session/token", exchange -> {
			sessionBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			reply(exchange, sessionCode, sessionCode == 200 ? "{\"status\":\"success\",\"data\":{\"access_token\":\"the-access\"}}" : "{\"status\":\"error\",\"message\":\"Token is invalid\"}");
		});
		server.createContext("/portfolio/holdings", exchange -> {
			holdingsAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
			reply(exchange, holdingsCode, holdingsCode == 200 ? holdingsAnswer : "{\"status\":\"error\"}");
		});
		server.createContext("/user/margins", exchange -> reply(exchange, 200, "{\"status\":\"success\",\"data\":{\"equity\":{\"net\":900.5,\"available\":{\"cash\":1250.75}}}}"));
		server.start();
		connections = mock(IfWealthConnectionDao.class);
		users = mock(IfWealthUserConnectionDao.class);
		accounts = mock(IfWealthAccountDao.class);
		investments = mock(IfWealthInvestmentDao.class);
		balances = mock(IfWealthAccountBalanceDao.class);
		read = mock(IfNexusReadService.class);
		provider = new WealthConnectionEntity();
		provider.setProvider("zerodha");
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
		demat.setAccountKey("zerodha-demat");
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

	private ZerodhaServiceImple service(Instant at) {
		return new ZerodhaServiceImple(connections, users, accounts, investments, balances, new SettingsCipher(KEY), new ZerodhaClient(), read, Clock.fixed(at, ZoneId.of("Asia/Kolkata")));
	}

	private static ZerodhaSaveRequestDto keys(String key, String secret) {
		ZerodhaSaveRequestDto request = new ZerodhaSaveRequestDto();
		request.setApiKey(key);
		request.setApiSecret(secret);
		return request;
	}

	private static ZerodhaSessionRequestDto token(String value) {
		ZerodhaSessionRequestDto request = new ZerodhaSessionRequestDto();
		request.setRequestToken(value);
		return request;
	}

	private static String code(Runnable call) {
		return assertThrows(KarthiException.class, call::run).getMessage();
	}

	@Test
	void theKeysAreSavedEncryptedAndTheStatusNeverCarriesThem() {
		ZerodhaStatusDto before = service(NOW).status();
		assertFalse(before.isApiKeySet() || before.isSecretSet() || before.isSignedIn());
		assertNull(before.getLoginUrl());

		ZerodhaStatusDto saved = service(NOW).save(keys(" mykey123 ", "mysecret456"));

		assertTrue(saved.isProviderOn() && saved.isApiKeySet() && saved.isSecretSet());
		assertFalse(saved.isSignedIn());
		assertEquals("https://kite.zerodha.com/connect/login?v=3&api_key=mykey123", saved.getLoginUrl());
		WealthUserConnectionEntity row = store.get(USER + "|zerodha");
		assertFalse(row.getCredentialEnc().contains("mysecret456"), "stored encrypted");
		assertEquals("y123", row.getKeyHint());
	}

	@Test
	void aBadValueOrNoProviderIsRefused() {
		assertEquals(BaseError.PROVIDER_INVALID, code(() -> service(NOW).save(null)));
		assertEquals(BaseError.PROVIDER_INVALID, code(() -> service(NOW).save(keys("has space", "x"))));
		assertEquals(BaseError.PROVIDER_INVALID, code(() -> service(NOW).save(keys("k".repeat(201), "x"))));
		when(connections.findAll()).thenReturn(List.of());
		assertEquals(BaseError.PROVIDER_NOT_FOUND, code(() -> service(NOW).save(keys("mykey123", "mysecret456"))));
		assertEquals(BaseError.PROVIDER_NOT_FOUND, code(() -> service(NOW).session(token("abcdef123456"))));
		assertEquals(BaseError.PROVIDER_NOT_FOUND, code(() -> service(NOW).fetch()));
	}

	@Test
	void theSignInIsExchangedWithTheChecksumKiteAsksForAndLastsUntilSixTheNextMorning() throws Exception {
		service(NOW).save(keys("mykey123", "mysecret456"));

		ZerodhaStatusDto status = service(NOW).session(token("https://wealthapp-pro.vercel.app/my-connections?action=login&status=success&request_token=reqtok789abc"));

		assertTrue(status.isSignedIn());
		assertEquals("ok", status.getStatus());
		String checksum = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest("mykey123reqtok789abcmysecret456".getBytes(StandardCharsets.UTF_8)));
		assertEquals("api_key=mykey123&request_token=reqtok789abc&checksum=" + checksum, sessionBody.get());
		assertTrue(service(Instant.parse("2026-12-02T00:29:00Z")).status().isSignedIn(), "05:59 the next morning");
		assertFalse(service(Instant.parse("2026-12-02T00:31:00Z")).status().isSignedIn(), "06:01 the next morning");
	}

	@Test
	void aSignInNeedsTheKeysAndARealTokenAndARefusalIsRecorded() {
		assertEquals(BaseError.CREDENTIALS_INCOMPLETE, code(() -> service(NOW).session(token("reqtok789abc"))));
		service(NOW).save(keys("mykey123", "mysecret456"));
		for (String bad : new String[] { null, "", "has space", "https://x.example/?other=1", "a".repeat(101) }) {
			assertEquals(BaseError.PROVIDER_INVALID, code(() -> service(NOW).session(token(bad))), String.valueOf(bad));
		}
		sessionCode = 403;
		assertEquals(BaseError.BROKER_FETCH_FAILED, code(() -> service(NOW).session(token("reqtok789abc"))));
		assertEquals("failed", service(NOW).status().getStatus());
		assertFalse(service(NOW).status().isSignedIn());
	}

	@Test
	void theHoldingsGoToTheUsersZerodhaDematAccountWithTheCash() {
		service(NOW).save(keys("mykey123", "mysecret456"));
		service(NOW).session(token("reqtok789abc"));
		holdingsAnswer = "{\"status\":\"success\",\"data\":["
				+ "{\"tradingsymbol\":\"INFY\",\"exchange\":\"NSE\",\"isin\":\"INE009A01021\",\"quantity\":10,\"t1_quantity\":0,\"realised_quantity\":10,\"average_price\":1400.5,\"last_price\":1500,\"close_price\":1490,\"pnl\":995,\"product\":\"CNC\",\"collateral_quantity\":0},"
				+ "{\"tradingsymbol\":\"BAJAJ-AUTO\",\"exchange\":\"BSE\",\"isin\":\"INE917I01010\",\"quantity\":0,\"t1_quantity\":3,\"realised_quantity\":2,\"average_price\":9000,\"last_price\":9100,\"product\":\"CNC\"},"
				+ "{\"tradingsymbol\":\"SOLD\",\"exchange\":\"NSE\",\"quantity\":0,\"t1_quantity\":0,\"average_price\":10,\"last_price\":11}]}";

		ZerodhaStatusDto status = service(NOW).fetch();

		assertEquals("token mykey123:the-access", holdingsAuth.get());
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<WealthHoldingEntity>> saved = ArgumentCaptor.forClass(List.class);
		verify(investments).saveBrokerHoldings(eq("owner"), eq(ACCOUNT), eq("zerodha"), saved.capture());
		assertEquals(2, saved.getValue().size(), "a holding of zero is left out");
		WealthHoldingEntity infy = saved.getValue().get(0);
		assertEquals("INFY", infy.getInstrument().getSymbol());
		assertEquals("INFY.NS", infy.getInstrument().getPriceSourceSymbol());
		assertEquals(0, new BigDecimal("14005").compareTo(infy.getInvestedValue()));
		WealthHoldingEntity bajaj = saved.getValue().get(1);
		assertEquals("BAJAJ-AUTO", bajaj.getInstrument().getSymbol(), "a dash inside the symbol is kept");
		assertEquals("BAJAJ-AUTO.BO", bajaj.getInstrument().getPriceSourceSymbol());
		assertEquals(0, new BigDecimal("5").compareTo(bajaj.getQuantity()), "delivered 2 plus 3 not yet delivered");
		verify(balances).insert(org.mockito.ArgumentMatchers.argThat(b -> ACCOUNT.equals(b.getAccountId()) && new BigDecimal("1250.75").compareTo(b.getBalance()) == 0 && "reported".equals(b.getStatus())));
		verify(read).evict("investments", USER);
		assertEquals("2 holdings, 0 closed", status.getFetchNote());
		assertEquals("ok", status.getStatus());
	}

	@Test
	void aFetchWithoutTodaysSignInAsksForItAndARefusedAccessIsDropped() {
		service(NOW).save(keys("mykey123", "mysecret456"));
		assertEquals(BaseError.BROKER_SIGN_IN_NEEDED, code(() -> service(NOW).fetch()));
		service(NOW).session(token("reqtok789abc"));
		assertEquals(BaseError.BROKER_SIGN_IN_NEEDED, code(() -> service(Instant.parse("2026-12-02T03:00:00Z")).fetch()), "the next day");

		holdingsCode = 403;
		assertEquals(BaseError.BROKER_SIGN_IN_NEEDED, code(() -> service(NOW).fetch()));
		ZerodhaStatusDto status = service(NOW).status();
		assertFalse(status.isSignedIn());
		assertEquals("failed", status.getStatus());
		assertEquals("Failed: Zerodha asks you to sign in again", status.getFetchNote());
		verify(investments, never()).saveBrokerHoldings(any(), any(), any(), any());
	}

	@Test
	void aServerErrorKeepsTheSignInAndSaysTheFetchFailed() {
		service(NOW).save(keys("mykey123", "mysecret456"));
		service(NOW).session(token("reqtok789abc"));
		holdingsCode = 500;
		assertEquals(BaseError.BROKER_FETCH_FAILED, code(() -> service(NOW).fetch()));
		assertTrue(service(NOW).status().isSignedIn());
		assertEquals("Failed: Zerodha answered HTTP 500", service(NOW).status().getFetchNote());
	}

	@Test
	void theTimedFetchTakesOnlyUsersSignedInTodayWhoseLastFetchIsOlderThanTheInterval() {
		service(NOW).save(keys("mykey123", "mysecret456"));
		assertEquals(0, service(NOW).dueTasks(15).size(), "no sign-in today");
		service(NOW).session(token("reqtok789abc"));
		List<java.util.function.BooleanSupplier> due = service(NOW).dueTasks(15);
		assertEquals(1, due.size());
		assertTrue(due.get(0).getAsBoolean());
		verify(investments).saveBrokerHoldings(eq("cron"), eq(ACCOUNT), eq("zerodha"), any());
		verify(read).evict("investments", USER);
		assertEquals(0, service(NOW.plusSeconds(600)).dueTasks(15).size(), "fetched ten minutes ago");
		assertEquals(1, service(NOW.plusSeconds(900)).dueTasks(15).size(), "the interval has passed");
	}

	@Test
	void aTimedFetchThatZerodhaRefusesFailsOnThatUserAndDropsTheSignIn() {
		service(NOW).save(keys("mykey123", "mysecret456"));
		service(NOW).session(token("reqtok789abc"));
		holdingsCode = 403;
		assertFalse(service(NOW).dueTasks(15).get(0).getAsBoolean());
		assertFalse(service(NOW).status().isSignedIn());
		assertEquals(0, service(NOW.plusSeconds(3600)).dueTasks(15).size(), "no sign-in, so it is not tried again");
		provider.setEnabled(false);
		assertEquals(0, service(NOW).dueTasks(15).size());
	}

	@Test
	void changingTheKeyEndsTheSignInAndRemoveDeletesEverything() {
		service(NOW).save(keys("mykey123", "mysecret456"));
		service(NOW).session(token("reqtok789abc"));
		assertTrue(service(NOW).save(keys("", "")).isSignedIn(), "blank values keep everything");
		assertFalse(service(NOW).save(keys("otherkey9", "")).isSignedIn());
		assertTrue(service(NOW).remove());
		assertFalse(service(NOW).remove());
		assertFalse(service(NOW).status().isApiKeySet());
	}
}
