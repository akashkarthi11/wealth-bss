package com.wealth.bss.config;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.logger.KarthiLogger;

// Zerodha Kite Connect calls. Read-only: the sign-in exchange, the holdings and the cash; no order is ever placed. Only an https address is called (or a local one for tests).
// Every call is counted once as outside usage (provider zerodha). The keys, the tokens and the answer bodies are never logged.
@Component
public class ZerodhaClient {

	private static final KarthiLogger LOGGER = new KarthiLogger(ZerodhaClient.class);
	private static final String PROVIDER = "zerodha";
	private static final String LABEL = "Zerodha";

	// One holding as Zerodha reports it. quantity is everything held: the settled shares and those bought but not yet delivered (T1).
	public record Holding(String symbol, String isin, String exchange, BigDecimal quantity, BigDecimal averagePrice, BigDecimal lastPrice, String product, BigDecimal t1Quantity,
			BigDecimal collateralQuantity, BigDecimal close, BigDecimal profitAndLoss) {
	}

	private final ExternalApiCaller caller;

	public ZerodhaClient() {
		this(new ExternalApiCaller(null));
	}

	@Autowired
	public ZerodhaClient(ExternalApiCaller caller) {
		this.caller = caller;
	}

	// Exchanges the request token of one sign-in for the day's access token. The checksum is SHA-256 of api key + request token + api secret, as Kite Connect asks.
	public String session(String baseUrl, String apiKey, String apiSecret, String requestToken) {
		String form = "api_key=" + encode(apiKey) + "&request_token=" + encode(requestToken) + "&checksum=" + sha256(apiKey + requestToken + apiSecret);
		HttpRequest request = builder(ExternalApiCaller.root(LABEL, baseUrl) + WealthServiceConstants.ZERODHA_SESSION_PATH).header("Content-Type", "application/x-www-form-urlencoded")
				.POST(HttpRequest.BodyPublishers.ofString(form)).build();
		String token = send("session", request, false).path("data").path("access_token").asText("");
		if (token.isBlank()) {
			throw new ExternalApiException(Code.MAPPING_FAILED, "Zerodha did not return an access token");
		}
		return token;
	}

	public List<Holding> holdings(String baseUrl, String apiKey, String accessToken) {
		JsonNode list = send("holdings", signed(ExternalApiCaller.root(LABEL, baseUrl) + WealthServiceConstants.ZERODHA_HOLDINGS_PATH, apiKey, accessToken), true).path("data");
		if (!list.isArray()) {
			throw new ExternalApiException(Code.MAPPING_FAILED, "Zerodha did not return a holdings list");
		}
		List<Holding> result = new ArrayList<>();
		for (JsonNode item : list) {
			String symbol = item.path("tradingsymbol").asText("").trim();
			if (symbol.isEmpty()) {
				continue;
			}
			BigDecimal t1 = optional(item, "t1_quantity");
			// Kite's quantity is documented as the net held; where it leaves out the T1 shares, the delivered ones plus T1 is the larger and the right figure.
			BigDecimal net = decimal(item, "quantity");
			BigDecimal realised = optional(item, "realised_quantity");
			BigDecimal withT1 = (realised == null ? BigDecimal.ZERO : realised).add(t1 == null ? BigDecimal.ZERO : t1);
			result.add(new Holding(symbol, item.path("isin").asText(""), item.path("exchange").asText(""), net.max(withT1), decimal(item, "average_price"), decimal(item, "last_price"),
					item.path("product").asText("").trim(), t1, optional(item, "collateral_quantity"), optional(item, "close_price"), optional(item, "pnl")));
		}
		return result;
	}

	// The cash in the equity segment; null when it could not be read (the holdings fetch still counts).
	public BigDecimal cash(String baseUrl, String apiKey, String accessToken) {
		try {
			return optional(send("margins", signed(ExternalApiCaller.root(LABEL, baseUrl) + WealthServiceConstants.ZERODHA_MARGINS_PATH, apiKey, accessToken), true).path("data").path("equity").path("available"), "cash");
		} catch (RuntimeException e) {
			LOGGER.warn("Zerodha cash was not read: " + e.getMessage());
			return null;
		}
	}

	private HttpRequest signed(String url, String apiKey, String accessToken) {
		return builder(url).header("Authorization", "token " + apiKey + ":" + accessToken).GET().build();
	}

	private HttpRequest.Builder builder(String url) {
		return ExternalApiCaller.request(url).header("X-Kite-Version", "3");
	}

	private JsonNode send(String name, HttpRequest request, boolean retry) {
		return caller.send(new ExternalApiCaller.Call(PROVIDER, LABEL, name, request, retry), reply -> {
			Code code = reply.ok() ? null : ExternalApiCaller.codeOf(reply.status());
			if (code != null) {
				throw new ExternalApiException(code, reply.status(), code == Code.AUTH_REFUSED ? "Zerodha refused the sign-in (HTTP " + reply.status() + ")" : "Zerodha answered HTTP " + reply.status());
			}
			JsonNode answer = reply.json();
			if (!"success".equals(answer.path("status").asText(""))) {
				throw new ExternalApiException(Code.REFUSED, reply.status(), "Zerodha did not accept the call");
			}
			return answer;
		});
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

	static String sha256(String text) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
