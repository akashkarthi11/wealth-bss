package com.wealth.bss.config;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfApiUsageService;
import com.wealth.common.logger.KarthiLogger;

// Upstox calls. Read-only: the sign-in exchange, the holdings and the cash; no order is ever placed. Only an https address is called (or a local one for tests).
// Every call is counted once as outside usage (provider upstox). The keys, the tokens and the answer bodies are never logged.
@Component
public class UpstoxClient {

	private static final KarthiLogger LOGGER = new KarthiLogger(UpstoxClient.class);
	private static final String PROVIDER = "upstox";
	private static final int SECONDS = 15;
	private static final int TRADE_PAGE_SIZE = 100;
	private static final int TRADE_PAGES_MAX = 50;
	private static final ObjectMapper JSON = new ObjectMapper();

	// One holding as Upstox reports it. quantity is the number held as Upstox gives it; t1Quantity is the part bought but not yet delivered, when Upstox states it.
	public record Holding(String symbol, String isin, String exchange, BigDecimal quantity, BigDecimal averagePrice, BigDecimal lastPrice, String product, BigDecimal t1Quantity,
			BigDecimal collateralQuantity, BigDecimal close, BigDecimal profitAndLoss) {
	}

	// refused: Upstox answered that the token is not valid (the user must sign in again); otherwise the call could not be made or was not understood.
	public static class Failure extends IllegalStateException {
		private static final long serialVersionUID = 1L;
		private final boolean refused;

		public Failure(String message, boolean refused) {
			super(message);
			this.refused = refused;
		}

		public boolean refused() {
			return refused;
		}
	}

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(SECONDS)).followRedirects(HttpClient.Redirect.NEVER).build();
	private final IfApiUsageService usage;

	public UpstoxClient() {
		this(null);
	}

	@Autowired
	public UpstoxClient(IfApiUsageService usage) {
		this.usage = usage;
	}

	// Exchanges the code of one sign-in for the day's access token (good until Upstox's next 3:30 in the morning). A code works once.
	public String session(String baseUrl, String apiKey, String apiSecret, String redirectUri, String code) {
		String form = "code=" + encode(code) + "&client_id=" + encode(apiKey) + "&client_secret=" + encode(apiSecret) + "&redirect_uri=" + encode(redirectUri) + "&grant_type=authorization_code";
		HttpRequest request = builder(root(baseUrl) + WealthServiceConstants.UPSTOX_SESSION_PATH).header("Content-Type", "application/x-www-form-urlencoded")
				.POST(HttpRequest.BodyPublishers.ofString(form)).build();
		return tokenOf(send("session", request, false));
	}

	// The automatic sign-in: the key, the PIN and the 6-digit code made from the saved TOTP secret for this moment. Upstox answers with the day's access token (good until its next 3:30 in the morning).
	public String totpSession(String baseUrl, String apiKey, String totpSecret, String pin, long nowMillis) {
		ObjectNode body = JSON.createObjectNode();
		body.put("totp", totpCode(totpSecret, nowMillis));
		body.put("pin", pin);
		HttpRequest request = builder(root(baseUrl) + WealthServiceConstants.UPSTOX_TOTP_PATH).header("Content-Type", "application/json").header("x-api-key", apiKey)
				.POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
		return tokenOf(send("totp-session", request, false));
	}

	private static String tokenOf(JsonNode answer) {
		String token = answer.path("access_token").asText("");
		if (token.isBlank()) {
			token = answer.path("data").path("access_token").asText("");
		}
		if (token.isBlank()) {
			throw new Failure("Upstox did not return an access token", false);
		}
		return token;
	}

	// The 6-digit one-time code of the standard authenticator (RFC 6238: HMAC-SHA1, 30-second steps) for a base32 secret. An unusable secret is a refusal, not a retry.
	public static String totpCode(String base32Secret, long nowMillis) {
		byte[] key = base32(base32Secret);
		long step = nowMillis / 1000L / 30L;
		byte[] counter = java.nio.ByteBuffer.allocate(8).putLong(step).array();
		try {
			javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA1");
			mac.init(new javax.crypto.spec.SecretKeySpec(key, "HmacSHA1"));
			byte[] hash = mac.doFinal(counter);
			int offset = hash[hash.length - 1] & 0x0f;
			int binary = ((hash[offset] & 0x7f) << 24) | ((hash[offset + 1] & 0xff) << 16) | ((hash[offset + 2] & 0xff) << 8) | (hash[offset + 3] & 0xff);
			return String.format("%06d", binary % 1_000_000);
		} catch (java.security.GeneralSecurityException e) {
			throw new Failure("The one-time code could not be made", true);
		}
	}

	static byte[] base32(String text) {
		String clean = text == null ? "" : text.replace(" ", "").replace("-", "").replace("=", "").toUpperCase(java.util.Locale.ROOT);
		String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
		java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
		int buffer = 0;
		int bits = 0;
		for (char c : clean.toCharArray()) {
			int value = alphabet.indexOf(c);
			if (value < 0) {
				throw new Failure("The TOTP secret is not valid", true);
			}
			buffer = (buffer << 5) | value;
			bits += 5;
			if (bits >= 8) {
				out.write((buffer >> (bits - 8)) & 0xff);
				bits -= 8;
			}
		}
		if (out.size() == 0) {
			throw new Failure("The TOTP secret is not valid", true);
		}
		return out.toByteArray();
	}

	public List<Holding> holdings(String baseUrl, String accessToken) {
		JsonNode list = send("holdings", signed(root(baseUrl) + WealthServiceConstants.UPSTOX_HOLDINGS_PATH, accessToken), true).path("data");
		if (!list.isArray()) {
			throw new Failure("Upstox did not return a holdings list", false);
		}
		List<Holding> result = new ArrayList<>();
		for (JsonNode item : list) {
			String symbol = firstText(item, "trading_symbol", "tradingsymbol");
			if (symbol.isEmpty()) {
				symbol = item.path("company_name").asText("").trim();
			}
			if (symbol.isEmpty()) {
				continue;
			}
			result.add(new Holding(symbol, item.path("isin").asText(""), item.path("exchange").asText(""), decimal(item, "quantity"), decimal(item, "average_price"), decimal(item, "last_price"),
					item.path("product").asText("").trim(), optional(item, "t1_quantity"), optional(item, "collateral_quantity"), optional(item, "close_price"), optional(item, "pnl")));
		}
		return result;
	}

	// One executed share trade from Upstox's trade history; side is BUY or SELL.
	public record Trade(String id, String symbol, String isin, String exchange, String side, BigDecimal quantity, BigDecimal price, LocalDate day) {
	}

	// The equity trades done between two days (Upstox keeps the last 3 financial years; one window should stay inside one financial year), page by page. Rows without a date, a side or a quantity are left out.
	public List<Trade> trades(String baseUrl, String accessToken, LocalDate from, LocalDate to) {
		List<Trade> result = new ArrayList<>();
		int pages = 1;
		for (int page = 1; page <= pages && page <= TRADE_PAGES_MAX; page++) {
			String url = root(baseUrl) + WealthServiceConstants.UPSTOX_TRADES_PATH + "?segment=EQ&start_date=" + from + "&end_date=" + to + "&page_number=" + page + "&page_size=" + TRADE_PAGE_SIZE;
			JsonNode answer = send("trades", signed(url, accessToken), true);
			pages = answer.path("meta_data").path("page").path("total_pages").asInt(1);
			JsonNode rows = answer.path("data");
			if (!rows.isArray()) {
				break;
			}
			for (JsonNode row : rows) {
				String side = row.path("transaction_type").asText("").trim().toUpperCase(java.util.Locale.ROOT);
				BigDecimal quantity = decimal(row, "quantity");
				String id = row.path("trade_id").asText("").trim();
				String symbol = firstText(row, "symbol", "scrip_name");
				LocalDate day;
				try {
					day = LocalDate.parse(row.path("trade_date").asText("").trim());
				} catch (java.time.format.DateTimeParseException e) {
					continue;
				}
				if (id.isEmpty() || symbol.isEmpty() || quantity.signum() <= 0 || !("BUY".equals(side) || "SELL".equals(side))) {
					continue;
				}
				result.add(new Trade(id, symbol, row.path("isin").asText("").trim(), row.path("exchange").asText("").trim(), side, quantity, decimal(row, "price"), day));
			}
		}
		return result;
	}

	// The cash available for the equity segment; null when it could not be read (the holdings fetch still counts).
	public BigDecimal cash(String baseUrl, String accessToken) {
		try {
			return optional(send("funds", signed(root(baseUrl) + WealthServiceConstants.UPSTOX_MARGINS_PATH, accessToken), true).path("data").path("equity"), "available_margin");
		} catch (RuntimeException e) {
			LOGGER.warn("Upstox cash was not read (" + e.getClass().getSimpleName() + ")");
			return null;
		}
	}

	private HttpRequest signed(String url, String accessToken) {
		return builder(url).header("Authorization", "Bearer " + accessToken).GET().build();
	}

	private HttpRequest.Builder builder(String url) {
		return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(SECONDS)).header("Accept", "application/json");
	}

	// checkStatus: the data calls answer {"status":"success", ...}; the token call answers the token itself.
	private JsonNode send(String name, HttpRequest request, boolean checkStatus) {
		long started = System.nanoTime();
		boolean worked = false;
		try {
			HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
			int status = response.statusCode();
			if (status >= 400 && status < 500) {
				logRefusal(name, status, response.body());
			}
			if (status == 401 || status == 403) {
				throw new Failure("Upstox refused the sign-in (HTTP " + status + ")", true);
			}
			if (status >= 400 && status < 500 && status != 429 && name.startsWith("totp")) {
				throw new Failure("Upstox refused the automatic sign-in (HTTP " + status + ")", true);
			}
			if (status < 200 || status >= 300) {
				throw new Failure("Upstox answered HTTP " + status, false);
			}
			JsonNode answer = JSON.readTree(response.body());
			if (checkStatus && !"success".equals(answer.path("status").asText(""))) {
				throw new Failure("Upstox did not accept the call", false);
			}
			worked = true;
			return answer;
		} catch (IOException e) {
			throw new Failure("Upstox could not be reached", false);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new Failure("The Upstox call was interrupted", false);
		} finally {
			if (usage != null) {
				usage.recordExternal(PROVIDER, name, worked, (System.nanoTime() - started) / 1_000_000L);
			}
		}
	}

	// Logs only Upstox's own error code and message, never the request.
	private static void logRefusal(String name, int status, String body) {
		try {
			JsonNode error = JSON.readTree(body).path("errors").path(0);
			String text = error.path("errorCode").asText("") + " " + error.path("message").asText("");
			LOGGER.warn("Upstox " + name + " answered HTTP " + status + ": " + (text.length() > 160 ? text.substring(0, 160) : text.trim()));
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Upstox " + name + " answered HTTP " + status);
		}
	}

	private static String root(String baseUrl) {
		String root = baseUrl == null ? "" : baseUrl.trim();
		while (root.endsWith("/")) {
			root = root.substring(0, root.length() - 1);
		}
		if (!(root.startsWith("https://") || root.startsWith("http://127.0.0.1") || root.startsWith("http://localhost"))) {
			throw new Failure("The Upstox address is not usable", false);
		}
		return root;
	}

	private static String firstText(JsonNode item, String... fields) {
		for (String field : fields) {
			String text = item.path(field).asText("").trim();
			if (!text.isEmpty()) {
				return text;
			}
		}
		return "";
	}

	private static BigDecimal decimal(JsonNode item, String field) {
		BigDecimal value = optional(item, field);
		return value == null ? BigDecimal.ZERO : value;
	}

	private static BigDecimal optional(JsonNode item, String field) {
		JsonNode node = item.path(field);
		if (node.isMissingNode() || node.isNull()) {
			return null;
		}
		try {
			return new BigDecimal(node.asText().trim());
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8);
	}
}
