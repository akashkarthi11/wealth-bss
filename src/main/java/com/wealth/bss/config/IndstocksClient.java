package com.wealth.bss.config;

import java.net.http.HttpRequest;
import java.math.BigDecimal;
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

// INDstocks calls. Read-only: the token goes in the Authorization header as given (no Bearer prefix) and only to an https address (or a local one for tests).
// Every call is counted once as outside usage (provider indstocks). The token and the answer body are never logged.
@Component
public class IndstocksClient {

	private static final KarthiLogger LOGGER = new KarthiLogger(IndstocksClient.class);
	private static final String PROVIDER = "indstocks";
	private static final String LABEL = "INDstocks";
	private static final ObjectMapper JSON = new ObjectMapper();

	private final ExternalApiCaller caller;

	public IndstocksClient() {
		this(new ExternalApiCaller(null));
	}

	@Autowired
	public IndstocksClient(ExternalApiCaller caller) {
		this.caller = caller;
	}

	// One read of the holdings endpoint to prove the token: returns the HTTP status (2xx works, 401 or 403 means INDstocks refused the token).
	// A network failure or a bad address is an IllegalStateException with a short message, never the token.
	public int probe(String baseUrl, String token) {
		try {
			return read("holdings-check", root(baseUrl, token) + WealthServiceConstants.INDSTOCKS_PROBE_PATH, token, "").status();
		} catch (ExternalApiException e) {
			if (e.httpStatus() > 0) {
				LOGGER.warn("INDstocks probe did not succeed: HTTP " + e.httpStatus());
				return e.httpStatus();
			}
			throw e;
		}
	}

	// The address for a call that carries the token: a blank token is never sent.
	private static String root(String baseUrl, String token) {
		if (token == null || token.isBlank()) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The INDstocks token is not usable");
		}
		return ExternalApiCaller.root(LABEL, baseUrl);
	}

	// The US stocks and the sign-in are at the INDmoney host.
	private static String globalHost(String root) {
		return WealthServiceConstants.INDSTOCKS_API_HOST.equals(root) ? WealthServiceConstants.INDSTOCKS_TOKEN_HOST : root;
	}

	// One read with the token; an answer that is not 2xx is a failure. what names the part refused, for example " for US stocks".
	private ExternalApiCaller.Reply read(String endpoint, String url, String token, String what) {
		HttpRequest request = ExternalApiCaller.request(url).header("Authorization", token).GET().build();
		return caller.send(new ExternalApiCaller.Call(PROVIDER, LABEL, endpoint, request, true), reply -> {
			if (reply.ok()) {
				return reply;
			}
			Code code = ExternalApiCaller.codeOf(reply.status());
			throw new ExternalApiException(code, reply.status(),
					code == Code.AUTH_REFUSED ? "INDstocks refused the token" + what + " (HTTP " + reply.status() + ")" : "INDstocks answered HTTP " + reply.status() + what);
		});
	}

	private static JsonNode list(JsonNode list, String name) {
		if (!list.isArray()) {
			throw new ExternalApiException(Code.MAPPING_FAILED, "INDstocks did not return " + name);
		}
		return list;
	}

	// One INDstocks holding. INDstocks gives no last price, so the price job supplies it.
	public record Holding(String symbol, String isin, BigDecimal quantity, BigDecimal averagePrice, BigDecimal t1Quantity) {
	}

	// The equity holdings. 401 or 403 is a refusal (the token is not valid); a network failure, 429 or a server error is not.
	public List<Holding> holdings(String baseUrl, String token) {
		JsonNode list = list(read("holdings", root(baseUrl, token) + WealthServiceConstants.INDSTOCKS_PROBE_PATH, token, "").json().path("data"), "a holdings list");
		List<Holding> result = new ArrayList<>();
		for (JsonNode item : list) {
			String symbol = item.path("symbol").asText("").trim();
			if (!symbol.isEmpty()) {
				result.add(new Holding(symbol, item.path("isin").asText("").trim(), number(item, "total_qty"), number(item, "avg_price"), number(item, "t1_qty")));
			}
		}
		return result;
	}

	// One executed share order of today from the INDstocks order book; side is BUY or SELL. The book carries the instrument's name and ISIN but no symbol.
	public record Trade(String id, String isin, String name, String side, BigDecimal quantity, BigDecimal price, LocalDate day) {
	}

	// Today's equity orders that traded at least one share (INDstocks keeps no older order book). A 401 or 403 is a refusal; rows without an id, a side, a date or a traded quantity are left out.
	public List<Trade> trades(String baseUrl, String token) {
		JsonNode list = list(read("orderbook", root(baseUrl, token) + WealthServiceConstants.INDSTOCKS_ORDER_BOOK_PATH, token, "").json().path("data"), "an order list");
		List<Trade> result = new ArrayList<>();
		for (JsonNode item : list) {
			String side = item.path("txn_type").asText("").trim().toUpperCase(java.util.Locale.ROOT);
			BigDecimal quantity = number(item, "traded_qty");
			String id = item.path("id").asText("").trim();
			if (!"EQUITY".equalsIgnoreCase(item.path("segment").asText("")) || id.isEmpty() || quantity.signum() <= 0 || !("BUY".equals(side) || "SELL".equals(side))) {
				continue;
			}
			try {
				LocalDate day = LocalDate.parse(item.path("created_at").asText("").substring(0, 10));
				result.add(new Trade(id, item.path("isin").asText("").trim(), item.path("name").asText("").trim(), side, quantity, number(item, "traded_price"), day));
			} catch (RuntimeException e) {
				// no usable date: leave the row out
			}
		}
		return result;
	}

	// The US stocks (INDmoney global): the same token, at the INDmoney host. Pages of 10, at most 20 pages. Quantities and prices are in USD; sold-out rows are left out.
	public List<Holding> usHoldings(String baseUrl, String token) {
		String root = globalHost(root(baseUrl, token));
		List<Holding> result = new ArrayList<>();
		int offset = 0;
		for (int page = 0; page < WealthServiceConstants.INDSTOCKS_US_MAX_PAGES; page++) {
			JsonNode data = read("us-holdings", root + WealthServiceConstants.INDSTOCKS_US_PORTFOLIO_PATH + offset, token, " for US stocks").json().path("data");
			JsonNode list = list(data.path("holdings"), "a US holdings list");
			for (JsonNode item : list) {
				String symbol = item.path("symbol").asText("").trim();
				if (!symbol.isEmpty() && item.path("is_active").asBoolean(true)) {
					result.add(new Holding(symbol, "", number(item, "quantity"), number(item, "avg_price"), BigDecimal.ZERO));
				}
			}
			if (!data.path("has_more").asBoolean(false)) {
				return result;
			}
			offset = data.path("next_offset").asInt(offset + list.size());
		}
		return result;
	}

	private static BigDecimal number(JsonNode item, String field) {
		JsonNode value = item.path(field);
		if (value.isNumber()) {
			return value.decimalValue();
		}
		try {
			return value.isTextual() ? new BigDecimal(value.asText().trim()) : BigDecimal.ZERO;
		} catch (NumberFormatException e) {
			return BigDecimal.ZERO;
		}
	}

	// The automatic sign-in: the Client ID, the MPIN and the 6-digit code made from the saved TOTP secret. INDstocks answers with the token in "token" (good until 7 in the morning, IST, the next day) and cancels the previous one.
	// A 4xx is a refusal (AUTH_REFUSED), a network failure or a server error is not. Nothing secret is logged.
	public String generateToken(String baseUrl, String clientId, String mpin, String totpSecret, long nowMillis) {
		String root = globalHost(ExternalApiCaller.root(LABEL, baseUrl));
		ObjectNode body = JSON.createObjectNode();
		body.put("mpin", mpin);
		body.put("totp", UpstoxClient.totpCode(totpSecret, nowMillis));
		HttpRequest request = ExternalApiCaller.request(root + WealthServiceConstants.INDSTOCKS_TOKEN_PATH).header("Content-Type", "application/json").header("x-api-key", clientId)
				.POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
		return caller.send(new ExternalApiCaller.Call(PROVIDER, LABEL, "token", request, false), reply -> {
			if (!reply.ok()) {
				Code code = ExternalApiCaller.codeOf(reply.status());
				if (code == Code.AUTH_REFUSED || code == Code.REFUSED) {
					logRefusal(reply);
					throw new ExternalApiException(Code.AUTH_REFUSED, reply.status(), "INDstocks refused the sign-in (HTTP " + reply.status() + ")");
				}
				throw new ExternalApiException(code, reply.status(), "INDstocks answered HTTP " + reply.status());
			}
			JsonNode answer = reply.json();
			String token = answer.path("token").asText("");
			if (token.isBlank()) {
				token = answer.path("data").path("token").asText("");
			}
			if (token.isBlank()) {
				throw new ExternalApiException(Code.MAPPING_FAILED, "INDstocks did not return a token");
			}
			return token;
		});
	}

	// Only INDstocks's own error text, never the request.
	private static void logRefusal(ExternalApiCaller.Reply reply) {
		JsonNode answer = reply.json();
		String text = (answer.path("code").asText("") + " " + answer.path("message").asText(answer.path("error").asText(""))).trim();
		LOGGER.warn("INDstocks token call answered HTTP " + reply.status() + (text.isEmpty() ? "" : ": " + (text.length() > 160 ? text.substring(0, 160) : text)));
	}
}
