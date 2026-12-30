package com.wealth.bss.config;

import java.math.BigDecimal;
import java.net.http.HttpRequest;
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

// Groww calls. Read-only: the token goes in the Authorization header as a Bearer token, only to an https address (or a local one for tests).
// Every call is counted once as outside usage (provider groww). Tokens, keys and answer bodies are never logged.
@Component
public class GrowwClient {

	private static final KarthiLogger LOGGER = new KarthiLogger(GrowwClient.class);
	private static final String PROVIDER = "groww";
	private static final String LABEL = "Groww";
	private static final ObjectMapper JSON = new ObjectMapper();

	private final ExternalApiCaller caller;

	public GrowwClient() {
		this(new ExternalApiCaller(null));
	}

	@Autowired
	public GrowwClient(ExternalApiCaller caller) {
		this.caller = caller;
	}

	// One Groww holding. Groww gives no last price, so the price job supplies it.
	public record Holding(String symbol, String isin, BigDecimal quantity, BigDecimal averagePrice, BigDecimal t1Quantity) {
	}

	// The automatic sign-in: the API key (the TOTP token from Groww Cloud) as the Bearer, and the 6-digit code made from the saved TOTP secret. Groww answers with the token in "token".
	public String generateToken(String baseUrl, String apiKey, String totpSecret, long nowMillis) {
		ObjectNode body = JSON.createObjectNode();
		body.put("key_type", "totp");
		body.put("totp", UpstoxClient.totpCode(totpSecret, nowMillis));
		HttpRequest request = ExternalApiCaller.request(ExternalApiCaller.root(LABEL, baseUrl) + WealthServiceConstants.GROWW_TOKEN_PATH).header("Authorization", "Bearer " + apiKey)
				.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
		JsonNode answer = send("token", request, false);
		String token = answer.path("token").asText("");
		if (token.isBlank()) {
			token = answer.path("payload").path("token").asText("");
		}
		if (token.isBlank()) {
			throw new ExternalApiException(Code.MAPPING_FAILED, "Groww did not return a token");
		}
		return token;
	}

	// The equity holdings of the demat account.
	public List<Holding> holdings(String baseUrl, String token) {
		if (token == null || token.isBlank()) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The Groww token is not usable");
		}
		HttpRequest request = ExternalApiCaller.request(ExternalApiCaller.root(LABEL, baseUrl) + WealthServiceConstants.GROWW_HOLDINGS_PATH).header("Authorization", "Bearer " + token)
				.header("X-API-VERSION", "1.0").GET().build();
		JsonNode answer = send("holdings", request, true);
		JsonNode list = answer.path("payload").path("holdings");
		if (!list.isArray()) {
			list = answer.path("data").path("holdings");
		}
		if (!list.isArray()) {
			throw new ExternalApiException(Code.MAPPING_FAILED, "Groww did not return a holdings list");
		}
		List<Holding> result = new ArrayList<>();
		for (JsonNode item : list) {
			String symbol = item.path("trading_symbol").asText("").trim();
			if (!symbol.isEmpty()) {
				result.add(new Holding(symbol, item.path("isin").asText("").trim(), number(item, "quantity"), number(item, "average_price"), number(item, "t1_quantity")));
			}
		}
		return result;
	}

	// data: a read that may be tried again; the token call is sent once.
	private JsonNode send(String name, HttpRequest request, boolean data) {
		return caller.send(new ExternalApiCaller.Call(PROVIDER, LABEL, name, request, data), reply -> {
			if (!reply.ok()) {
				Code code = ExternalApiCaller.codeOf(reply.status());
				if (reply.status() >= 400 && reply.status() < 500) {
					logRefusal(name, reply);
				}
				if (code == Code.REFUSED && "token".equals(name)) {
					code = Code.AUTH_REFUSED;
				}
				throw new ExternalApiException(code, reply.status(),
						code == Code.AUTH_REFUSED ? "Groww refused the " + name + " call (HTTP " + reply.status() + ")" : "Groww answered HTTP " + reply.status());
			}
			return reply.json();
		});
	}

	// Only Groww's own error text, never the request.
	private static void logRefusal(String name, ExternalApiCaller.Reply reply) {
		try {
			JsonNode error = JSON.readTree(reply.body()).path("error");
			String text = error.path("code").asText("") + " " + error.path("message").asText("");
			LOGGER.warn("Groww " + name + " answered HTTP " + reply.status() + ": " + (text.length() > 160 ? text.substring(0, 160) : text.trim()));
		} catch (java.io.IOException | RuntimeException e) {
			LOGGER.warn("Groww " + name + " answered HTTP " + reply.status());
		}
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
}
