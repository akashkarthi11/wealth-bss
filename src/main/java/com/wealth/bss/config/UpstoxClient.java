package com.wealth.bss.config;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.logger.KarthiLogger;

// Upstox calls. Read-only: the sign-in exchange, the holdings and the cash; no order is ever placed. Only an https address is called (or a local one for tests).
// Every call is counted once as outside usage (provider upstox). The keys, the tokens and the answer bodies are never logged.
@Component
public class UpstoxClient {

	private static final KarthiLogger LOGGER = new KarthiLogger(UpstoxClient.class);
	private static final String PROVIDER = "upstox";
	private static final String LABEL = "Upstox";
	private static final int TRADE_PAGE_SIZE = 100;
	private static final int TRADE_PAGES_MAX = 50;
	private static final ObjectMapper JSON = new ObjectMapper();

	// One holding as Upstox reports it. quantity is the number held as Upstox gives it; t1Quantity is the part bought but not yet delivered, when Upstox states it.
	public record Holding(String symbol, String isin, String exchange, BigDecimal quantity, BigDecimal averagePrice, BigDecimal lastPrice, String product, BigDecimal t1Quantity,
			BigDecimal collateralQuantity, BigDecimal close, BigDecimal profitAndLoss) {
	}

	private final ExternalApiCaller caller;

	public UpstoxClient() {
		this(new ExternalApiCaller(null));
	}

	@Autowired
	public UpstoxClient(ExternalApiCaller caller) {
		this.caller = caller;
	}

	// Exchanges the code of one sign-in for the day's access token (good until Upstox's next 3:30 in the morning). A code works once.
	public String session(String baseUrl, String apiKey, String apiSecret, String redirectUri, String code) {
		String form = "code=" + encode(code) + "&client_id=" + encode(apiKey) + "&client_secret=" + encode(apiSecret) + "&redirect_uri=" + encode(redirectUri) + "&grant_type=authorization_code";
		HttpRequest request = builder(ExternalApiCaller.root(LABEL, baseUrl) + WealthServiceConstants.UPSTOX_SESSION_PATH).header("Content-Type", "application/x-www-form-urlencoded")
				.POST(HttpRequest.BodyPublishers.ofString(form)).build();
		return tokenOf(send("session", request, false));
	}

	// The automatic sign-in: the key, the PIN and the 6-digit code made from the saved TOTP secret for this moment. Upstox answers with the day's access token (good until its next 3:30 in the morning).
	public String totpSession(String baseUrl, String apiKey, String totpSecret, String pin, long nowMillis) {
		ObjectNode body = JSON.createObjectNode();
		body.put("totp", totpCode(totpSecret, nowMillis));
		body.put("pin", pin);
		HttpRequest request = builder(ExternalApiCaller.root(LABEL, baseUrl) + WealthServiceConstants.UPSTOX_TOTP_PATH).header("Content-Type", "application/json").header("x-api-key", apiKey)
				.POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
		return tokenOf(send("totp-session", request, false));
	}

	private static String tokenOf(JsonNode answer) {
		String token = answer.path("access_token").asText("");
		if (token.isBlank()) {
			token = answer.path("data").path("access_token").asText("");
		}
		if (token.isBlank()) {
			throw new ExternalApiException(Code.MAPPING_FAILED, "Upstox did not return an access token");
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
			throw new ExternalApiException(Code.AUTH_REFUSED, "The one-time code could not be made");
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
				throw new ExternalApiException(Code.AUTH_REFUSED, "The TOTP secret is not valid");
			}
			buffer = (buffer << 5) | value;
			bits += 5;
			if (bits >= 8) {
				out.write((buffer >> (bits - 8)) & 0xff);
				bits -= 8;
			}
		}
		if (out.size() == 0) {
			throw new ExternalApiException(Code.AUTH_REFUSED, "The TOTP secret is not valid");
		}
		return out.toByteArray();
	}

	public List<Holding> holdings(String baseUrl, String accessToken) {
		JsonNode list = send("holdings", signed(ExternalApiCaller.root(LABEL, baseUrl) + WealthServiceConstants.UPSTOX_HOLDINGS_PATH, accessToken), true).path("data");
		if (!list.isArray()) {
			throw new ExternalApiException(Code.MAPPING_FAILED, "Upstox did not return a holdings list");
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
			String url = ExternalApiCaller.root(LABEL, baseUrl) + WealthServiceConstants.UPSTOX_TRADES_PATH + "?segment=EQ&start_date=" + from + "&end_date=" + to + "&page_number=" + page + "&page_size=" + TRADE_PAGE_SIZE;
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
			return optional(send("funds", signed(ExternalApiCaller.root(LABEL, baseUrl) + WealthServiceConstants.UPSTOX_MARGINS_PATH, accessToken), true).path("data").path("equity"), "available_margin");
		} catch (RuntimeException e) {
			LOGGER.warn("Upstox cash was not read: " + e.getMessage());
			return null;
		}
	}

	private HttpRequest signed(String url, String accessToken) {
		return builder(url).header("Authorization", "Bearer " + accessToken).GET().build();
	}

	private HttpRequest.Builder builder(String url) {
		return ExternalApiCaller.request(url);
	}

	// data: a data call, which answers {"status":"success", ...} and may be tried again; the token calls answer the token itself and are sent once.
	private JsonNode send(String name, HttpRequest request, boolean data) {
		return caller.send(new ExternalApiCaller.Call(PROVIDER, LABEL, name, request, data), reply -> {
			int status = reply.status();
			if (!reply.ok()) {
				Code code = ExternalApiCaller.codeOf(status);
				if (status >= 400 && status < 500) {
					logRefusal(name, reply);
				}
				if (code == Code.AUTH_REFUSED) {
					throw new ExternalApiException(code, status, "Upstox refused the sign-in (HTTP " + status + ")");
				}
				if (code == Code.REFUSED && name.startsWith("totp")) {
					throw new ExternalApiException(Code.AUTH_REFUSED, status, "Upstox refused the automatic sign-in (HTTP " + status + ")");
				}
				throw new ExternalApiException(code, status, "Upstox answered HTTP " + status);
			}
			JsonNode answer = reply.json();
			if (data && !"success".equals(answer.path("status").asText(""))) {
				throw new ExternalApiException(Code.REFUSED, status, "Upstox did not accept the call");
			}
			return answer;
		});
	}

	// Logs only Upstox's own error code and message, never the request.
	private static void logRefusal(String name, ExternalApiCaller.Reply reply) {
		JsonNode error = reply.json().path("errors").path(0);
		String text = (error.path("errorCode").asText("") + " " + error.path("message").asText("")).trim();
		LOGGER.warn("Upstox " + name + " answered HTTP " + reply.status() + (text.isEmpty() ? "" : ": " + (text.length() > 160 ? text.substring(0, 160) : text)));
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
