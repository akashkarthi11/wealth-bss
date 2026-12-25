package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;
import com.wealth.bss.config.AngelOneClient.Credentials;
import com.wealth.bss.config.AngelOneClient.Holding;

// The sign-in code is checked against the RFC 6238 test values, and the two calls against a local server that answers like Angel One.
class AngelOneClientTest {

	// RFC 6238's secret "12345678901234567890" in base32.
	private static final String RFC_SECRET = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";

	private HttpServer server;
	private String base;
	private final AtomicReference<String> loginBody = new AtomicReference<>();
	private final AtomicReference<String> privateKey = new AtomicReference<>();
	private final AtomicReference<String> holdingsAuth = new AtomicReference<>();
	private volatile String loginAnswer = "{\"status\":true,\"data\":{\"jwtToken\":\"the-jwt\"}}";
	private volatile int loginCode = 200;
	private volatile String holdingsAnswer = "{\"status\":true,\"data\":{\"holdings\":[]}}";
	private volatile int holdingsCode = 200;
	private volatile String fundsAnswer = "{\"status\":true,\"data\":{\"net\":\"1300.00\",\"availablecash\":\"1250.75\"}}";
	private volatile int fundsCode = 200;
	private final java.util.concurrent.atomic.AtomicInteger logins = new java.util.concurrent.atomic.AtomicInteger();
	private final AtomicReference<String> fundsAuth = new AtomicReference<>();
	private final AtomicReference<String> candleBody = new AtomicReference<>();
	private final AtomicReference<String> searchBody = new AtomicReference<>();
	private volatile String searchAnswer = "{\"status\":true,\"data\":[]}";
	private final AtomicReference<String> candleAuth = new AtomicReference<>();
	private volatile String candleAnswer = "{\"status\":true,\"data\":[]}";
	private volatile int candleCode = 200;

	@BeforeEach
	void start() throws IOException {
		AngelOneClient.resetGate(0);
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/rest/auth/angelbroking/user/v1/loginByPassword", exchange -> {
			loginBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			privateKey.set(exchange.getRequestHeaders().getFirst("X-PrivateKey"));
			logins.incrementAndGet();
			reply(exchange, loginCode, loginAnswer);
		});
		server.createContext("/rest/secure/angelbroking/portfolio/v1/getAllHolding", exchange -> {
			holdingsAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
			reply(exchange, holdingsCode, holdingsAnswer);
		});
		server.createContext("/rest/secure/angelbroking/user/v1/getRMS", exchange -> {
			fundsAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
			reply(exchange, fundsCode, fundsAnswer);
		});
		server.createContext("/rest/secure/angelbroking/historical/v1/getCandleData", exchange -> {
			candleBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			candleAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
			reply(exchange, candleCode, candleAnswer);
		});
		server.createContext("/rest/secure/angelbroking/order/v1/searchScrip", exchange -> {
			searchBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			reply(exchange, 200, searchAnswer);
		});
		server.start();
		base = "http://127.0.0.1:" + server.getAddress().getPort();
	}

	private void reply(com.sun.net.httpserver.HttpExchange exchange, int code, String body) throws IOException {
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		exchange.sendResponseHeaders(code, bytes.length);
		exchange.getResponseBody().write(bytes);
		exchange.close();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private final AngelOneClient client = new AngelOneClient();
	private final Credentials credentials = new Credentials("api-key", "A123", "1234", RFC_SECRET, "00:11:22:33:44:55");

	@Test
	void theOneTimeCodeMatchesTheRfc6238TestValues() {
		assertEquals("287082", AngelOneClient.totp(RFC_SECRET, 59));
		assertEquals("081804", AngelOneClient.totp(RFC_SECRET, 1111111109));
		assertEquals("050471", AngelOneClient.totp(RFC_SECRET, 1111111111));
		assertEquals("005924", AngelOneClient.totp(RFC_SECRET, 1234567890));
		assertEquals("287082", AngelOneClient.totp("gezd gnbv gy3t qojq gezd gnbv gy3t qojq====", 59), "case, spaces and padding do not matter");
		assertThrows(IllegalStateException.class, () -> AngelOneClient.totp("not base32 !", 59));
	}

	@Test
	void signInSendsTheClientCodeThePinAndACodeWithTheKeyInTheHeader() {
		String token = client.login(base, credentials);

		assertEquals("the-jwt", token);
		assertEquals("api-key", privateKey.get());
		assertTrue(loginBody.get().contains("\"clientcode\":\"A123\"") && loginBody.get().contains("\"password\":\"1234\""));
		assertTrue(loginBody.get().matches(".*\"totp\":\"\\d{6}\".*"));
	}

	@Test
	void holdingsAreReadWithTheAccessTokenAndMappedWithNumbers() {
		holdingsAnswer = "{\"status\":true,\"data\":{\"holdings\":[{\"tradingsymbol\":\"RELIANCE-EQ\",\"exchange\":\"NSE\",\"isin\":\"INE002A01018\",\"symboltoken\":\"2885\","
				+ "\"quantity\":10,\"averageprice\":2450.55,\"ltp\":2512.3,\"product\":\"DELIVERY\",\"t1quantity\":2,\"collateralquantity\":0,\"haircut\":0.2,\"close\":2500,\"profitandloss\":-12.5,\"pnlpercentage\":\"-0.05\"},{\"tradingsymbol\":\"\",\"quantity\":1},{\"tradingsymbol\":\"TCS-EQ\",\"quantity\":\"3\","
				+ "\"averageprice\":\"3500\",\"ltp\":null}]}}";

		List<Holding> holdings = client.holdings(base, credentials);

		assertEquals("Bearer the-jwt", holdingsAuth.get());
		assertEquals(2, holdings.size(), "a row without a symbol is skipped");
		assertEquals("RELIANCE-EQ", holdings.get(0).symbol());
		assertEquals(0, new java.math.BigDecimal("10").compareTo(holdings.get(0).quantity()));
		assertEquals(0, new java.math.BigDecimal("2450.55").compareTo(holdings.get(0).averagePrice()));
		assertEquals("INE002A01018", holdings.get(0).isin());
		assertEquals("DELIVERY", holdings.get(0).product());
		assertEquals(0, new java.math.BigDecimal("2").compareTo(holdings.get(0).t1Quantity()));
		assertEquals(0, new java.math.BigDecimal("-12.5").compareTo(holdings.get(0).profitAndLoss()));
		assertEquals(0, new java.math.BigDecimal("-0.05").compareTo(holdings.get(0).pnlPercent()));
		assertNull(holdings.get(1).t1Quantity(), "a field Angel One leaves out stays empty");
		assertNull(holdings.get(1).profitAndLoss());
		assertEquals(0, java.math.BigDecimal.ZERO.compareTo(holdings.get(1).lastPrice()), "a missing price is zero");
	}

	@Test
	void anEmptyListIsFineButAMissingListOrARefusalIsAFailureWithAShortReason() {
		assertTrue(client.holdings(base, credentials).isEmpty());

		holdingsAnswer = "{\"status\":true,\"data\":{}}";
		assertEquals("Angel One did not return a holdings list", assertThrows(IllegalStateException.class, () -> client.holdings(base, credentials)).getMessage());

		loginAnswer = "{\"status\":false,\"message\":\"Invalid totp\",\"errorcode\":\"AB1050\"}";
		assertEquals("Invalid totp", assertThrows(IllegalStateException.class, () -> client.login(base, credentials)).getMessage());

		loginAnswer = "not json";
		loginCode = 500;
		assertTrue(assertThrows(IllegalStateException.class, () -> client.login(base, credentials)).getMessage().contains("HTTP 500"));

		loginCode = 200;
		loginAnswer = "{\"status\":true,\"data\":{}}";
		assertEquals("Angel One sign-in did not return an access token", assertThrows(IllegalStateException.class, () -> client.login(base, credentials)).getMessage());
	}

	@Test
	void aFailureNeverCarriesTheSecrets() {
		loginAnswer = "{\"status\":false,\"message\":\"Bad request\"}";
		String message = assertThrows(IllegalStateException.class, () -> client.login(base, credentials)).getMessage();
		for (String secret : new String[] { "api-key", "1234", RFC_SECRET, "A123" }) {
			assertFalse(message.contains(secret), secret);
		}
		assertThrows(IllegalStateException.class, () -> client.login("http://127.0.0.1:9", credentials));
	}

	@Test
	void incompleteCredentialsAreRecognised() {
		assertTrue(credentials.complete());
		assertFalse(new Credentials("k", "c", "", "s", "m").complete());
		assertFalse(new Credentials(null, "c", "p", "s", "m").complete());
		assertFalse(new Credentials("k", "c", "p", " ", "m").complete());
	}

	@Test
	void everyCallToAngelOneIsCountedOnceWithItsResult() {
		com.wealth.bss.nexus.service.IfApiUsageService usage = org.mockito.Mockito.mock(com.wealth.bss.nexus.service.IfApiUsageService.class);
		AngelOneClient counted = new AngelOneClient(new ExternalApiCaller(usage));

		counted.holdings(base, credentials);
		org.mockito.Mockito.verify(usage).recordExternal(org.mockito.ArgumentMatchers.eq("angel-one"), org.mockito.ArgumentMatchers.eq("login"),
				org.mockito.ArgumentMatchers.eq(true), org.mockito.ArgumentMatchers.anyLong());
		org.mockito.Mockito.verify(usage).recordExternal(org.mockito.ArgumentMatchers.eq("angel-one"), org.mockito.ArgumentMatchers.eq("holdings"),
				org.mockito.ArgumentMatchers.eq(true), org.mockito.ArgumentMatchers.anyLong());

		loginAnswer = "{\"status\":false,\"message\":\"Invalid totp\"}";
		assertThrows(IllegalStateException.class, () -> counted.login(base, credentials));
		org.mockito.Mockito.verify(usage).recordExternal(org.mockito.ArgumentMatchers.eq("angel-one"), org.mockito.ArgumentMatchers.eq("login"),
				org.mockito.ArgumentMatchers.eq(false), org.mockito.ArgumentMatchers.anyLong());

		assertThrows(IllegalStateException.class, () -> counted.login("http://127.0.0.1:9", credentials));
		org.mockito.Mockito.verify(usage, org.mockito.Mockito.times(2)).recordExternal(org.mockito.ArgumentMatchers.eq("angel-one"),
				org.mockito.ArgumentMatchers.eq("login"), org.mockito.ArgumentMatchers.eq(false), org.mockito.ArgumentMatchers.anyLong());
	}

	@Test
	void theHoldingsAndTheCashAreReadWithOneSignInAndTheCashIsAvailableCash() {
		AngelOneClient.Portfolio portfolio = client.portfolio(base, credentials);

		assertEquals(1, logins.get(), "one sign-in for both reads");
		assertEquals("Bearer the-jwt", fundsAuth.get());
		assertEquals(0, new java.math.BigDecimal("1250.75").compareTo(portfolio.cash()));
		assertEquals(0, portfolio.holdings().size());
	}

	@Test
	void theKeptSignInIsReusedAndOnlyARefusedOneSignsInAgain() {
		client.portfolio(base, credentials);
		client.portfolio(base, credentials);
		assertEquals(1, logins.get(), "the second read reuses the kept sign-in");

		holdingsAnswer = "{\"status\":false,\"message\":\"Invalid Token\"}";
		assertThrows(IllegalStateException.class, () -> client.portfolio(base, credentials));
		assertEquals(2, logins.get(), "a refused sign-in is replaced once");

		holdingsAnswer = "{\"status\":true,\"data\":{\"holdings\":[]}}";
		client.portfolio(base, credentials);
		assertEquals(2, logins.get(), "the replacement is kept");
	}

	@Test
	void aServerErrorOrARateLimitKeepsTheSignInAndABare403MakesANewOneAtTheNextRun() {
		client.portfolio(base, credentials);
		holdingsCode = 500;
		assertEquals(ExternalApiException.Code.REMOTE_ERROR, assertThrows(ExternalApiException.class, () -> client.portfolio(base, credentials)).code());
		holdingsCode = 200;
		holdingsAnswer = "{\"status\":false,\"message\":\"Access denied because of exceeding access rate\",\"errorcode\":\"AB1021\"}";
		assertEquals(ExternalApiException.Code.SLOW_DOWN, assertThrows(ExternalApiException.class, () -> client.portfolio(base, credentials)).code());
		assertEquals(1, logins.get(), "neither says the sign-in ended");

		holdingsCode = 403;
		holdingsAnswer = "Access denied";
		assertThrows(ExternalApiException.class, () -> client.portfolio(base, credentials));
		assertEquals(1, logins.get(), "no sign-in at once after a bare 403");
		AngelOneClient.resetGate(0);
		holdingsCode = 200;
		holdingsAnswer = "{\"status\":true,\"data\":{\"holdings\":[]}}";
		client.portfolio(base, credentials);
		assertEquals(2, logins.get(), "the next run signs in again");
	}

	@Test
	void theKeysAreNeverSentToAnAddressThatIsNotHttpsOrLocal() {
		for (String address : new String[] { "http://example.com", "http://127.0.0.1.example.com", "ftp://127.0.0.1", "", null }) {
			assertEquals(ExternalApiException.Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.login(address, credentials)).code());
		}
	}

	@Test
	void aFundsFailureOrAnUnreadableAnswerGivesNoCashAndNeverStopsTheHoldings() {
		fundsCode = 500;
		assertEquals(null, client.portfolio(base, credentials).cash());
		fundsCode = 200;
		fundsAnswer = "{\"status\":true,\"data\":{\"availablecash\":\"n/a\"}}";
		assertEquals(null, client.portfolio(base, credentials).cash());
		fundsAnswer = "{\"status\":true,\"data\":{}}";
		assertEquals(null, client.portfolio(base, credentials).cash());
		holdingsAnswer = "{\"status\":true,\"data\":{\"holdings\":[{\"tradingsymbol\":\"LT-EQ\",\"quantity\":\"1\"}]}}";
		assertEquals(1, client.portfolio(base, credentials).holdings().size());
	}

	@Test
	void dailyClosesAreAskedForWithTheTokenTheTokenOfTheShareAndTheRangeAndReadOldestFirst() {
		candleAnswer = "{\"status\":true,\"data\":[[\"2026-11-26T00:00:00+05:30\",100,110,95,105.5,1000],[\"2026-11-27T00:00:00+05:30\",105,112,101,\"108.25\",900],"
				+ "[\"bad\",1,2,3,4,5],[\"2026-11-28T00:00:00+05:30\",1,2,3,0,5],[\"2026-11-29T00:00:00+05:30\",1,2],\"x\"]}";

		List<AngelOneClient.Candle> candles = client.dailyCloses(base, credentials, "the-jwt", "NSE", "17963", java.time.LocalDate.of(2025, 10, 7), java.time.LocalDate.of(2026, 11, 30));

		assertEquals("Bearer the-jwt", candleAuth.get());
		assertTrue(candleBody.get().contains("\"symboltoken\":\"17963\"") && candleBody.get().contains("\"exchange\":\"NSE\"") && candleBody.get().contains("\"interval\":\"ONE_DAY\""));
		assertTrue(candleBody.get().contains("\"fromdate\":\"2025-10-07 09:15\"") && candleBody.get().contains("\"todate\":\"2026-11-30 15:30\""));
		assertEquals(2, candles.size(), "a bad date, a zero close, a short row and a non-row are left out");
		assertEquals(java.time.LocalDate.of(2026, 11, 26), candles.get(0).day());
		assertEquals(0, new java.math.BigDecimal("105.5").compareTo(candles.get(0).close()));
		assertEquals(0, new java.math.BigDecimal("108.25").compareTo(candles.get(1).close()));
		assertEquals(0, logins.get(), "the token comes from the caller: no sign-in is made");
	}

	@Test
	void noCandlesIsAnEmptyListAndARefusalIsAFailureWithAngelOnesShortMessage() {
		assertTrue(client.dailyCloses(base, credentials, "t", "NSE", "1", java.time.LocalDate.of(2026, 1, 1), java.time.LocalDate.of(2026, 1, 2)).isEmpty());
		candleAnswer = "{\"status\":true,\"data\":null}";
		assertTrue(client.dailyCloses(base, credentials, "t", "NSE", "1", java.time.LocalDate.of(2026, 1, 1), java.time.LocalDate.of(2026, 1, 2)).isEmpty());

		candleAnswer = "{\"status\":false,\"message\":\"Access denied because of exceeding access rate\",\"errorcode\":\"AB1021\"}";
		assertEquals("Access denied because of exceeding access rate",
				assertThrows(IllegalStateException.class, () -> client.dailyCloses(base, credentials, "t", "NSE", "1", java.time.LocalDate.of(2026, 1, 1), java.time.LocalDate.of(2026, 1, 2))).getMessage());

		candleAnswer = "not json";
		candleCode = 500;
		assertTrue(assertThrows(IllegalStateException.class, () -> client.dailyCloses(base, credentials, "t", "NSE", "1", java.time.LocalDate.of(2026, 1, 1), java.time.LocalDate.of(2026, 1, 2))).getMessage().contains("HTTP 500"));
	}

	@Test
	void theHoldingsCanBeReadWithATokenAlreadyGot() {
		holdingsAnswer = "{\"status\":true,\"data\":{\"holdings\":[{\"tradingsymbol\":\"HAL-EQ\",\"exchange\":\"NSE\",\"isin\":\"INE066F01020\",\"symboltoken\":\"2303\",\"quantity\":5,\"averageprice\":1,\"ltp\":1}]}}";

		List<Holding> holdings = client.holdingsWith(base, credentials, "kept-token");

		assertEquals("Bearer kept-token", holdingsAuth.get());
		assertEquals("2303", holdings.get(0).token());
		assertEquals(0, logins.get());
	}

	@Test
	void afterASlowDownRefusalOnlyCallsOfThatKindAreKeptQuiet() {
		candleAnswer = "Access denied because of exceeding access rate";
		candleCode = 403;
		IllegalStateException refused = assertThrows(IllegalStateException.class,
				() -> client.dailyCloses(base, credentials, "t", "NSE", "1", java.time.LocalDate.of(2026, 1, 1), java.time.LocalDate.of(2026, 1, 2)));
		assertEquals(true, AngelOneClient.slowedDown(refused));
		candleCode = 200;
		candleBody.set(null);
		IllegalStateException quiet = assertThrows(IllegalStateException.class,
				() -> client.dailyCloses(base, credentials, "t", "NSE", "1", java.time.LocalDate.of(2026, 1, 1), java.time.LocalDate.of(2026, 1, 2)));
		assertEquals(true, quiet.getMessage().startsWith("Angel One asked to slow down (kept quiet"));
		assertEquals(true, AngelOneClient.slowedDown(quiet));
		assertEquals(null, candleBody.get(), "the second candle call never reached Angel One");

		assertEquals("the-jwt", client.login(base, credentials), "the sign-in goes on while candles are kept quiet");
		holdingsAnswer = "{\"status\":true,\"data\":{\"holdings\":[]}}";
		assertEquals(0, client.holdingsWith(base, credentials, "the-jwt").size(), "and so do the holdings");
		assertEquals(false, AngelOneClient.slowedDown(new IllegalStateException("Invalid Token")));
		AngelOneClient.resetGate(0);
	}

	@Test
	void aBare403Or429MeansSlowDownAndAnythingElseKeepsItsOwnWording() {
		candleAnswer = "Access denied because of exceeding access rate";
		candleCode = 403;
		assertEquals("Angel One asked to slow down (HTTP 403)", assertThrows(IllegalStateException.class,
				() -> client.dailyCloses(base, credentials, "t", "NSE", "1", java.time.LocalDate.of(2026, 1, 1), java.time.LocalDate.of(2026, 1, 2))).getMessage());
		AngelOneClient.resetGate(0);
		candleCode = 429;
		assertEquals("Angel One asked to slow down (HTTP 429)", assertThrows(IllegalStateException.class,
				() -> client.dailyCloses(base, credentials, "t", "NSE", "1", java.time.LocalDate.of(2026, 1, 1), java.time.LocalDate.of(2026, 1, 2))).getMessage());
		AngelOneClient.resetGate(0);
		candleAnswer = "{\"status\":false,\"message\":\"Invalid Token\"}";
		candleCode = 403;
		assertEquals("Invalid Token", assertThrows(IllegalStateException.class,
				() -> client.dailyCloses(base, credentials, "t", "NSE", "1", java.time.LocalDate.of(2026, 1, 1), java.time.LocalDate.of(2026, 1, 2))).getMessage());
	}

	@Test
	void aSharesTokenIsFoundFromAngelOnesSearchPreferringTheCashSegmentLine() {
		searchAnswer = "{\"status\":true,\"data\":[{\"exchange\":\"NSE\",\"tradingsymbol\":\"HAL-BE\",\"symboltoken\":\"111\"},{\"exchange\":\"NSE\",\"tradingsymbol\":\"HAL-EQ\",\"symboltoken\":\"2303\"},"
				+ "{\"exchange\":\"NSE\",\"tradingsymbol\":\"HAL\",\"symboltoken\":\"222\"}]}";

		assertEquals("2303", client.shareToken(base, credentials, "t", "NSE", "hal"));
		assertTrue(searchBody.get().contains("\"exchange\":\"NSE\"") && searchBody.get().contains("\"searchscrip\":\"hal\""));

		searchAnswer = "{\"status\":true,\"data\":[{\"exchange\":\"NSE\",\"tradingsymbol\":\"NIFTYBEES\",\"symboltoken\":\"333\"},{\"exchange\":\"NSE\",\"tradingsymbol\":\"HAL\",\"symboltoken\":\"222\"}]}";
		assertEquals("222", client.shareToken(base, credentials, "t", "NSE", "HAL"), "the line named exactly like the symbol is the fallback");

		searchAnswer = "{\"status\":true,\"data\":[{\"exchange\":\"NSE\",\"tradingsymbol\":\"HALDIRAM-EQ\",\"symboltoken\":\"444\"}]}";
		assertNull(client.shareToken(base, credentials, "t", "NSE", "HAL"), "a similar name is not the share");
		searchAnswer = "{\"status\":true,\"data\":null}";
		assertNull(client.shareToken(base, credentials, "t", "NSE", "HAL"));
	}
}
