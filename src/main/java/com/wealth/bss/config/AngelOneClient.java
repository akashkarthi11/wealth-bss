package com.wealth.bss.config;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.nexus.service.IfApiUsageService;
import com.wealth.common.logger.KarthiLogger;

// Angel One SmartAPI, read only: sign in (client code, PIN and a one-time code made from the TOTP secret), read the holdings and the cash, and read a share's daily candles
// (the price history). Failures carry a short reason that never includes a secret; nothing from the answer is logged.
@Component
public class AngelOneClient {

	private static final KarthiLogger LOGGER = new KarthiLogger(AngelOneClient.class);
	private static final String PROVIDER = "angel-one";
	private static final String LOGIN = "/rest/auth/angelbroking/user/v1/loginByPassword";
	private static final String HOLDINGS = "/rest/secure/angelbroking/portfolio/v1/getAllHolding";
	private static final String FUNDS = "/rest/secure/angelbroking/user/v1/getRMS";
	private static final String CANDLES = "/rest/secure/angelbroking/historical/v1/getCandleData";
	private static final String SEARCH = "/rest/secure/angelbroking/order/v1/searchScrip";
	private static final String TRADE_BOOK = "/rest/secure/angelbroking/order/v1/getTradeBook";
	private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
	private static final int SECONDS = 15;
	private static final long SESSION_MILLIS = 6L * 60 * 60 * 1000;
	private static final int TOTP_STEP_SECONDS = 30;
	private static final int TOTP_DIGITS = 6;
	// Every call from every job goes through one gate: at least GAP_MILLIS apart. After Angel One refuses a call as too fast, calls of that same kind (candles, login ...) are not sent
	// for QUIET_MILLIS; the other kinds go on, so refused candles never stop the sign-in, the holdings or the balance.
	static final long GAP_MILLIS = 600;
	private static long gap = GAP_MILLIS;
	static final long QUIET_MILLIS = 5L * 60 * 1000;
	private static long lastCall;
	private static final Map<String, Long> QUIET_UNTIL = new ConcurrentHashMap<>();

	// The values Angel One needs to sign in.
	public record Credentials(String apiKey, String clientCode, String pin, String totpSecret, String macAddress) {
		public boolean complete() {
			return filled(apiKey) && filled(clientCode) && filled(pin) && filled(totpSecret) && filled(macAddress);
		}

		private static boolean filled(String value) {
			return value != null && !value.isBlank();
		}
	}

	// One holding as Angel One reports it.
	public record Holding(String symbol, String isin, String exchange, String token, BigDecimal quantity, BigDecimal averagePrice, BigDecimal lastPrice, String product,
			BigDecimal t1Quantity, BigDecimal collateralQuantity, BigDecimal haircut, BigDecimal close, BigDecimal profitAndLoss, BigDecimal pnlPercent) {
	}

	// One trading day's close from the candle history (the day as Angel One dates it, in Indian time).
	public record Candle(LocalDate day, BigDecimal close) {
	}

	// What one sign-in reads: the holdings and the cash in the trading account (Angel One's availablecash; it can include margin, so it is only an estimate). cash is null when
	// the funds could not be read; that never stops the holdings from being saved.
	public record Portfolio(List<Holding> holdings, BigDecimal cash) {
	}

	// The login values kept together as one encrypted block, by these names.
	public static final List<String> EXTRA_KEYS = List.of("clientCode", "pin", "totpSecret", "macAddress");

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(SECONDS)).followRedirects(HttpClient.Redirect.NEVER).build();
	private final ObjectMapper mapper = new ObjectMapper();
	// The access token of the last sign-in per client code, kept in memory only so the timed fetch does not sign in on every run.
	private final Map<String, Session> sessions = new ConcurrentHashMap<>();

	private record Session(String token, long at) {
	}
	// Counts every call to Angel One (rules: API usage). Null in a test that does not need counting.
	private final IfApiUsageService usage;

	public AngelOneClient() {
		this(null);
	}

	@Autowired
	public AngelOneClient(IfApiUsageService usage) {
		this.usage = usage;
	}

	// The block of login values (JSON of EXTRA_KEYS) as a map; empty when there is none or it cannot be read.
	public Map<String, String> readExtra(String json) {
		if (json == null || json.isBlank()) {
			return new LinkedHashMap<>();
		}
		try {
			return mapper.readValue(json, new TypeReference<LinkedHashMap<String, String>>() {
			});
		} catch (IOException e) {
			return new LinkedHashMap<>();
		}
	}

	public String writeExtra(Map<String, String> values) {
		try {
			return mapper.writeValueAsString(values);
		} catch (IOException e) {
			throw new IllegalStateException("The login values could not be saved");
		}
	}

	public Credentials credentials(String apiKey, Map<String, String> extra) {
		return new Credentials(apiKey, extra.get("clientCode"), extra.get("pin"), extra.get("totpSecret"), extra.get("macAddress"));
	}

	// Signs in; the access token, or IllegalStateException with a short reason.
	public String login(String baseUrl, Credentials credentials) {
		try {
			String body = mapper.writeValueAsString(java.util.Map.of("clientcode", credentials.clientCode(), "password", credentials.pin(), "totp",
					totp(credentials.totpSecret(), System.currentTimeMillis() / 1000)));
			JsonNode answer = send("login", request(baseUrl + LOGIN, credentials).POST(HttpRequest.BodyPublishers.ofString(body)).build());
			String token = answer.path("data").path("jwtToken").asText("");
			if (token.isEmpty()) {
				throw new IllegalStateException("Angel One sign-in did not return an access token");
			}
			sessions.put(credentials.clientCode(), new Session(token, System.currentTimeMillis()));
			return token;
		} catch (IOException e) {
			throw new IllegalStateException("Angel One could not be reached");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Angel One call was interrupted");
		}
	}

	// Reads the holdings and the cash with the kept sign-in (up to 6 hours old); when Angel One refuses it, signs in again once and retries.
	public Portfolio portfolio(String baseUrl, Credentials credentials) {
		Session kept = sessions.get(credentials.clientCode());
		if (kept != null && System.currentTimeMillis() - kept.at() < SESSION_MILLIS) {
			try {
				return read(baseUrl, credentials, kept.token());
			} catch (IllegalStateException e) {
				sessions.remove(credentials.clientCode());
			}
		}
		return read(baseUrl, credentials, login(baseUrl, credentials));
	}

	private Portfolio read(String baseUrl, Credentials credentials, String token) {
		List<Holding> list = readHoldings(baseUrl, credentials, token);
		return new Portfolio(list, readCash(baseUrl, credentials, token));
	}

	// Signs in and reads the holdings.
	public List<Holding> holdings(String baseUrl, Credentials credentials) {
		return readHoldings(baseUrl, credentials, login(baseUrl, credentials));
	}

	// The holdings with an access token already got from login (so one sign-in serves the holdings and every candle call).
	public List<Holding> holdingsWith(String baseUrl, Credentials credentials, String token) {
		return readHoldings(baseUrl, credentials, token);
	}

	// One executed share trade of today as Angel One reports it; side is BUY or SELL. The trade book carries a time but no date, so the caller dates it.
	public record Trade(String exchange, String symbol, String side, BigDecimal quantity, BigDecimal price, String orderId, String fillId) {
	}


	// Today's trades with the kept sign-in (up to 6 hours old); when Angel One refuses it, signs in again once and retries.
	public List<Trade> trades(String baseUrl, Credentials credentials) {
		Session kept = sessions.get(credentials.clientCode());
		if (kept != null && System.currentTimeMillis() - kept.at() < SESSION_MILLIS) {
			try {
				return readTrades(baseUrl, credentials, kept.token());
			} catch (IllegalStateException e) {
				sessions.remove(credentials.clientCode());
			}
		}
		return readTrades(baseUrl, credentials, login(baseUrl, credentials));
	}
	// Today's executed trades (Angel One keeps no older ones). Futures and options are left out; IllegalStateException with Angel One's short message when it refuses.
	private List<Trade> readTrades(String baseUrl, Credentials credentials, String token) {
		try {
			JsonNode answer = send("tradebook", request(baseUrl + TRADE_BOOK, credentials).header("Authorization", "Bearer " + token).GET().build());
			List<Trade> result = new ArrayList<>();
			JsonNode rows = answer.path("data");
			if (!rows.isArray()) {
				return result;
			}
			for (JsonNode row : rows) {
				String side = row.path("transactiontype").asText("").toUpperCase(Locale.ROOT);
				BigDecimal quantity = decimal(row, "fillsize");
				if (!row.path("instrumenttype").asText("").isBlank() || !("BUY".equals(side) || "SELL".equals(side)) || quantity.signum() <= 0 || row.path("tradingsymbol").asText("").isBlank()) {
					continue;
				}
				result.add(new Trade(row.path("exchange").asText(""), row.path("tradingsymbol").asText(""), side, quantity, decimal(row, "fillprice"), row.path("orderid").asText(""),
						row.path("fillid").asText("")));
			}
			return result;
		} catch (IOException e) {
			throw new IllegalStateException("Angel One could not be reached");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Angel One call was interrupted");
		}
	}

	// The daily closes of one share from the candle history, oldest first. An empty list when Angel One has no candles for the range; IllegalStateException with Angel One's short
	// message when it refuses (a rate limit says so in that message). Rows that are not a date and a positive close are left out.
	public List<Candle> dailyCloses(String baseUrl, Credentials credentials, String token, String exchange, String symbolToken, LocalDate from, LocalDate to) {
		try {
			String body = mapper.writeValueAsString(Map.of("exchange", exchange, "symboltoken", symbolToken, "interval", "ONE_DAY", "fromdate", from + " 09:15", "todate", to + " 15:30"));
			JsonNode answer = send("candles", request(baseUrl + CANDLES, credentials).header("Authorization", "Bearer " + token).POST(HttpRequest.BodyPublishers.ofString(body)).build());
			JsonNode rows = answer.path("data");
			List<Candle> result = new ArrayList<>();
			if (!rows.isArray()) {
				return result;
			}
			for (JsonNode row : rows) {
				if (!row.isArray() || row.size() < 5) {
					continue;
				}
				try {
					LocalDate day = LocalDate.parse(row.get(0).asText("").substring(0, 10));
					BigDecimal close = new BigDecimal(row.get(4).asText("").trim());
					if (close.signum() > 0) {
						result.add(new Candle(day, close));
					}
				} catch (RuntimeException e) {
					// not a date and a number: leave the row out
				}
			}
			return result;
		} catch (IOException e) {
			throw new IllegalStateException("Angel One could not be reached");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Angel One call was interrupted");
		}
	}

	// One candle with open, high, low, close and volume; time is Angel One's own text (Indian time).
	public record Bar(String time, BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close, long volume) {
	}

	// The candles of one share for an interval (ONE_DAY, FIFTEEN_MINUTE ...), oldest first. Same refusals as dailyCloses; rows that are not four positive prices are left out.
	public List<Bar> bars(String baseUrl, Credentials credentials, String token, String exchange, String symbolToken, String interval, String from, String to) {
		try {
			String body = mapper.writeValueAsString(Map.of("exchange", exchange, "symboltoken", symbolToken, "interval", interval, "fromdate", from, "todate", to));
			JsonNode answer = send("candles", request(baseUrl + CANDLES, credentials).header("Authorization", "Bearer " + token).POST(HttpRequest.BodyPublishers.ofString(body)).build());
			JsonNode rows = answer.path("data");
			List<Bar> result = new ArrayList<>();
			if (!rows.isArray()) {
				return result;
			}
			for (JsonNode row : rows) {
				if (!row.isArray() || row.size() < 6) {
					continue;
				}
				try {
					BigDecimal open = new BigDecimal(row.get(1).asText("").trim());
					BigDecimal high = new BigDecimal(row.get(2).asText("").trim());
					BigDecimal low = new BigDecimal(row.get(3).asText("").trim());
					BigDecimal close = new BigDecimal(row.get(4).asText("").trim());
					if (open.signum() > 0 && high.signum() > 0 && low.signum() > 0 && close.signum() > 0) {
						result.add(new Bar(row.get(0).asText(""), open, high, low, close, row.get(5).asLong(0)));
					}
				} catch (RuntimeException e) {
					// not numbers: leave the row out
				}
			}
			return result;
		} catch (IOException e) {
			throw new IllegalStateException("Angel One could not be reached");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Angel One call was interrupted");
		}
	}

	// The Angel One token of a share, from Angel One's search (the exchange and the share's symbol): the cash-segment line (RELIANCE-EQ) first, else the line named exactly like the symbol. null when
	// Angel One lists none. It is for a share that is not in the signed-in login's own holdings, which give their tokens directly.
	public String shareToken(String baseUrl, Credentials credentials, String accessToken, String exchange, String symbol) {
		try {
			String body = mapper.writeValueAsString(Map.of("exchange", exchange, "searchscrip", symbol));
			JsonNode answer = send("search", request(baseUrl + SEARCH, credentials).header("Authorization", "Bearer " + accessToken).POST(HttpRequest.BodyPublishers.ofString(body)).build());
			JsonNode rows = answer.path("data");
			if (!rows.isArray()) {
				return null;
			}
			String upper = symbol.toUpperCase(Locale.ROOT);
			String exact = null;
			for (JsonNode row : rows) {
				String line = row.path("tradingsymbol").asText("").trim().toUpperCase(Locale.ROOT);
				String token = row.path("symboltoken").asText("").trim();
				if (token.isEmpty()) {
					continue;
				}
				if (line.equals(upper + "-EQ")) {
					return token;
				}
				if (line.equals(upper)) {
					exact = token;
				}
			}
			return exact;
		} catch (IOException e) {
			throw new IllegalStateException("Angel One could not be reached");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Angel One call was interrupted");
		}
	}

	private BigDecimal readCash(String baseUrl, Credentials credentials, String token) {
		try {
			JsonNode answer = send("funds", request(baseUrl + FUNDS, credentials).header("Authorization", "Bearer " + token).GET().build());
			return optional(answer.path("data"), "availablecash");
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Angel One funds were not read (" + e.getClass().getSimpleName() + ")");
			return null;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		}
	}

	private List<Holding> readHoldings(String baseUrl, Credentials credentials, String token) {
		try {
			JsonNode answer = send("holdings", request(baseUrl + HOLDINGS, credentials).header("Authorization", "Bearer " + token).GET().build());
			JsonNode list = answer.path("data").path("holdings");
			if (!list.isArray()) {
				throw new IllegalStateException("Angel One did not return a holdings list");
			}
			List<Holding> result = new ArrayList<>();
			for (JsonNode item : list) {
				String symbol = item.path("tradingsymbol").asText("").trim();
				if (symbol.isEmpty()) {
					continue;
				}
				result.add(new Holding(symbol, item.path("isin").asText(""), item.path("exchange").asText(""), item.path("symboltoken").asText(""),
						decimal(item, "quantity"), decimal(item, "averageprice"), decimal(item, "ltp"), item.path("product").asText("").trim(), optional(item, "t1quantity"),
						optional(item, "collateralquantity"), optional(item, "haircut"), optional(item, "close"), optional(item, "profitandloss"), optional(item, "pnlpercentage")));
			}
			return result;
		} catch (IOException e) {
			throw new IllegalStateException("Angel One could not be reached");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Angel One call was interrupted");
		}
	}

	private HttpRequest.Builder request(String url, Credentials credentials) {
		return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(SECONDS)).header("Content-Type", "application/json").header("Accept", "application/json")
				.header("X-PrivateKey", credentials.apiKey()).header("X-MACAddress", credentials.macAddress()).header("X-UserType", "USER").header("X-SourceID", "WEB");
	}

	// One call to Angel One, counted once with its result and time, whatever the answer. endpoint is a short name (login, holdings), never the address.
	private JsonNode send(String endpoint, HttpRequest request) throws IOException, InterruptedException {
		long started = System.nanoTime();
		boolean worked = false;
		try {
			gate(endpoint);
			JsonNode answer;
			try {
				answer = exchange(endpoint, request);
			} catch (IllegalStateException e) {
				if (slowedDown(e)) {
					QUIET_UNTIL.put(endpoint, System.currentTimeMillis() + QUIET_MILLIS);
				}
				throw e;
			}
			worked = true;
			return answer;
		} finally {
			if (usage != null) {
				usage.recordExternal(PROVIDER, endpoint, worked, (System.nanoTime() - started) / 1_000_000L);
			}
		}
	}

	static void resetGate(long gapMillis) {
		QUIET_UNTIL.clear();
		lastCall = 0;
		gap = gapMillis;
	}

	private static final String SLOW = "Angel One asked to slow down";

	// True for Angel One's "too fast" refusal and for a call not sent because that kind of call is being kept quiet.
	public static boolean slowedDown(RuntimeException e) {
		return e instanceof IllegalStateException && String.valueOf(e.getMessage()).startsWith(SLOW);
	}

	private static synchronized void gate(String endpoint) throws InterruptedException {
		long now = System.currentTimeMillis();
		long quietUntil = QUIET_UNTIL.getOrDefault(endpoint, 0L);
		if (now < quietUntil) {
			throw new IllegalStateException(SLOW + " (kept quiet for " + (quietUntil - now) / 1000 + " s more)");
		}
		long wait = lastCall + gap - now;
		if (wait > 0) {
			Thread.sleep(wait);
		}
		lastCall = System.currentTimeMillis();
	}

	// The answer as JSON; a refusal (HTTP error, or status false) is an IllegalStateException with Angel One's own short message.
	private JsonNode exchange(String endpoint, HttpRequest request) throws IOException, InterruptedException {
		HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
		JsonNode body;
		try {
			body = mapper.readTree(response.body());
		} catch (IOException e) {
			body = mapper.createObjectNode();
		}
		boolean refused = response.statusCode() < 200 || response.statusCode() >= 300 || body.path("status").asText("true").equalsIgnoreCase("false");
		if (refused) {
			String message = body.path("message").asText("");
			LOGGER.warn("Angel One refused a request: HTTP " + response.statusCode() + " | " + endpoint + " | " + said(response.body(), body));
			// Angel One answers a request made too fast with a bare 403 (or 429) and no readable message: that is "slow down", which the price history retries after a pause.
			boolean slowDown = message.isEmpty() && (response.statusCode() == 403 || response.statusCode() == 429);
			throw new IllegalStateException(slowDown ? SLOW + " (HTTP " + response.statusCode() + ")"
					: message.isEmpty() ? "Angel One refused the request (HTTP " + response.statusCode() + ")" : shorten(message));
		}
		return body;
	}

	// What Angel One said in a refusal, for the log only: its error code when the answer is JSON, else the first words of the text.
	private static String said(String raw, JsonNode body) {
		String code = body.path("errorcode").asText(body.path("errorCode").asText(""));
		String text = code.isEmpty() ? String.valueOf(raw).replaceAll("<[^>]*>", " ") : code;
		String clean = text.replaceAll("\\p{Cntrl}", " ").replaceAll("\\s+", " ").trim();
		return clean.length() > 80 ? clean.substring(0, 80) : clean;
	}

	private static String shorten(String message) {
		String clean = message.replaceAll("\\p{Cntrl}", " ").trim();
		return clean.length() > 120 ? clean.substring(0, 120) : clean;
	}

	// A number Angel One may leave out: null when it is missing, empty or not a number.
	private static BigDecimal optional(JsonNode item, String field) {
		JsonNode value = item.path(field);
		if (value.isMissingNode() || value.isNull() || value.asText("").isBlank()) {
			return null;
		}
		try {
			return new BigDecimal(value.asText().trim());
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static BigDecimal decimal(JsonNode item, String field) {
		try {
			return new BigDecimal(item.path(field).asText("0").trim());
		} catch (NumberFormatException e) {
			return BigDecimal.ZERO;
		}
	}

	// The 6-digit one-time code for this moment (RFC 6238: HMAC-SHA1, 30-second steps) from a base32 TOTP secret.
	public static String totp(String base32Secret, long epochSeconds) {
		byte[] key = decodeBase32(base32Secret);
		byte[] counter = ByteBuffer.allocate(8).putLong(epochSeconds / TOTP_STEP_SECONDS).array();
		try {
			Mac mac = Mac.getInstance("HmacSHA1");
			mac.init(new SecretKeySpec(key, "HmacSHA1"));
			byte[] hash = mac.doFinal(counter);
			int offset = hash[hash.length - 1] & 0x0f;
			int binary = ((hash[offset] & 0x7f) << 24) | ((hash[offset + 1] & 0xff) << 16) | ((hash[offset + 2] & 0xff) << 8) | (hash[offset + 3] & 0xff);
			int modulo = 1;
			for (int i = 0; i < TOTP_DIGITS; i++) {
				modulo *= 10;
			}
			return String.format(Locale.ROOT, "%0" + TOTP_DIGITS + "d", binary % modulo);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("The one-time code could not be made");
		}
	}

	private static byte[] decodeBase32(String secret) {
		String clean = secret.toUpperCase(Locale.ROOT).replaceAll("[=\\s]", "");
		java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
		int buffer = 0;
		int bits = 0;
		for (char c : clean.toCharArray()) {
			int value = BASE32.indexOf(c);
			if (value < 0) {
				throw new IllegalStateException("The TOTP secret is not valid base32");
			}
			buffer = (buffer << 5) | value;
			bits += 5;
			if (bits >= 8) {
				out.write((buffer >> (bits - 8)) & 0xff);
				bits -= 8;
			}
		}
		return out.toByteArray();
	}
}
