package com.wealth.bss.config;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfApiUsageService;
import com.wealth.common.logger.KarthiLogger;

// Zerodha Kite Connect calls. Read-only: the sign-in exchange, the holdings and the cash; no order is ever placed. Only an https address is called (or a local one for tests).
// Every call is counted once as outside usage (provider zerodha). The keys, the tokens and the answer bodies are never logged.
@Component
public class ZerodhaClient {

	private static final KarthiLogger LOGGER = new KarthiLogger(ZerodhaClient.class);
	private static final String PROVIDER = "zerodha";
	private static final int SECONDS = 15;
	private static final ObjectMapper JSON = new ObjectMapper();

	// One holding as Zerodha reports it. quantity is everything held: the settled shares and those bought but not yet delivered (T1).
	public record Holding(String symbol, String isin, String exchange, BigDecimal quantity, BigDecimal averagePrice, BigDecimal lastPrice, String product, BigDecimal t1Quantity,
			BigDecimal collateralQuantity, BigDecimal close, BigDecimal profitAndLoss) {
	}

	// refused: Zerodha answered that the key or the token is not valid (the user must sign in again); otherwise the call could not be made or was not understood.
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

	public ZerodhaClient() {
		this(null);
	}

	@Autowired
	public ZerodhaClient(IfApiUsageService usage) {
		this.usage = usage;
	}

	// Exchanges the request token of one sign-in for the day's access token. The checksum is SHA-256 of api key + request token + api secret, as Kite Connect asks.
	public String session(String baseUrl, String apiKey, String apiSecret, String requestToken) {
		String form = "api_key=" + encode(apiKey) + "&request_token=" + encode(requestToken) + "&checksum=" + sha256(apiKey + requestToken + apiSecret);
		HttpRequest request = builder(root(baseUrl) + WealthServiceConstants.ZERODHA_SESSION_PATH).header("Content-Type", "application/x-www-form-urlencoded")
				.POST(HttpRequest.BodyPublishers.ofString(form)).build();
		String token = send("session", request).path("data").path("access_token").asText("");
		if (token.isBlank()) {
			throw new Failure("Zerodha did not return an access token", false);
		}
		return token;
	}

	public List<Holding> holdings(String baseUrl, String apiKey, String accessToken) {
		JsonNode list = send("holdings", signed(root(baseUrl) + WealthServiceConstants.ZERODHA_HOLDINGS_PATH, apiKey, accessToken)).path("data");
		if (!list.isArray()) {
			throw new Failure("Zerodha did not return a holdings list", false);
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
			return optional(send("margins", signed(root(baseUrl) + WealthServiceConstants.ZERODHA_MARGINS_PATH, apiKey, accessToken)).path("data").path("equity").path("available"), "cash");
		} catch (RuntimeException e) {
			LOGGER.warn("Zerodha cash was not read (" + e.getClass().getSimpleName() + ")");
			return null;
		}
	}

	private HttpRequest signed(String url, String apiKey, String accessToken) {
		return builder(url).header("Authorization", "token " + apiKey + ":" + accessToken).GET().build();
	}

	private HttpRequest.Builder builder(String url) {
		return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(SECONDS)).header("X-Kite-Version", "3").header("Accept", "application/json");
	}

	private JsonNode send(String name, HttpRequest request) {
		long started = System.nanoTime();
		boolean worked = false;
		try {
			HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
			int status = response.statusCode();
			if (status == 401 || status == 403) {
				throw new Failure("Zerodha refused the sign-in (HTTP " + status + ")", true);
			}
			if (status < 200 || status >= 300) {
				throw new Failure("Zerodha answered HTTP " + status, false);
			}
			JsonNode answer = JSON.readTree(response.body());
			if (!"success".equals(answer.path("status").asText(""))) {
				throw new Failure("Zerodha did not accept the call", false);
			}
			worked = true;
			return answer;
		} catch (IOException e) {
			throw new Failure("Zerodha could not be reached", false);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new Failure("The Zerodha call was interrupted", false);
		} finally {
			if (usage != null) {
				usage.recordExternal(PROVIDER, name, worked, (System.nanoTime() - started) / 1_000_000L);
			}
		}
	}

	private static String root(String baseUrl) {
		String root = baseUrl == null ? "" : baseUrl.trim();
		while (root.endsWith("/")) {
			root = root.substring(0, root.length() - 1);
		}
		if (!(root.startsWith("https://") || root.startsWith("http://127.0.0.1") || root.startsWith("http://localhost"))) {
			throw new Failure("The Zerodha address is not usable", false);
		}
		return root;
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
