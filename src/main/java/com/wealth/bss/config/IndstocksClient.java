package com.wealth.bss.config;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.math.BigDecimal;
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

// INDstocks calls. Read-only: the token goes in the Authorization header as given (no Bearer prefix) and only to an https address (or a local one for tests).
// Every call is counted once as outside usage (provider indstocks). The token and the answer body are never logged.
@Component
public class IndstocksClient {

	private static final KarthiLogger LOGGER = new KarthiLogger(IndstocksClient.class);
	private static final String PROVIDER = "indstocks";
	private static final int SECONDS = 15;
	private static final ObjectMapper JSON = new ObjectMapper();

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(SECONDS)).followRedirects(HttpClient.Redirect.NEVER).build();
	private final IfApiUsageService usage;

	public IndstocksClient() {
		this(null);
	}

	@Autowired
	public IndstocksClient(IfApiUsageService usage) {
		this.usage = usage;
	}

	// One read of the holdings endpoint to prove the token: returns the HTTP status (2xx works, 401 or 403 means INDstocks refused the token).
	// A network failure or a bad address is an IllegalStateException with a short message, never the token.
	public int probe(String baseUrl, String token) {
		String root = baseUrl == null ? "" : baseUrl.trim();
		while (root.endsWith("/")) {
			root = root.substring(0, root.length() - 1);
		}
		if (token == null || token.isBlank() || !(root.startsWith("https://") || root.startsWith("http://127.0.0.1") || root.startsWith("http://localhost"))) {
			throw new IllegalStateException("The INDstocks address or token is not usable");
		}
		HttpRequest request = HttpRequest.newBuilder(URI.create(root + WealthServiceConstants.INDSTOCKS_PROBE_PATH)).timeout(Duration.ofSeconds(SECONDS))
				.header("Authorization", token).header("Accept", "application/json").GET().build();
		long started = System.nanoTime();
		int status = 0;
		try {
			status = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
			return status;
		} catch (IOException e) {
			throw new IllegalStateException("INDstocks could not be reached");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("The INDstocks call was interrupted");
		} finally {
			boolean worked = status >= 200 && status < 300;
			if (!worked) {
				LOGGER.warn("INDstocks probe did not succeed: HTTP " + status);
			}
			if (usage != null) {
				usage.recordExternal(PROVIDER, "holdings-check", worked, (System.nanoTime() - started) / 1_000_000L);
			}
		}
	}

	// One INDstocks holding. INDstocks gives no last price, so the price job supplies it.
	public record Holding(String symbol, String isin, BigDecimal quantity, BigDecimal averagePrice, BigDecimal t1Quantity) {
	}

	// The equity holdings. 401 or 403 is a refusal (the token is not valid); a network failure, 429 or a server error is not.
	public List<Holding> holdings(String baseUrl, String token) {
		String root = baseUrl == null ? "" : baseUrl.trim();
		while (root.endsWith("/")) {
			root = root.substring(0, root.length() - 1);
		}
		if (token == null || token.isBlank() || !(root.startsWith("https://") || root.startsWith("http://127.0.0.1") || root.startsWith("http://localhost"))) {
			throw new IllegalStateException("The INDstocks address or token is not usable");
		}
		HttpRequest request = HttpRequest.newBuilder(URI.create(root + WealthServiceConstants.INDSTOCKS_PROBE_PATH)).timeout(Duration.ofSeconds(SECONDS)).header("Authorization", token)
				.header("Accept", "application/json").GET().build();
		long started = System.nanoTime();
		boolean worked = false;
		try {
			HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
			int status = response.statusCode();
			if (status == 401 || status == 403) {
				throw new UpstoxClient.Failure("INDstocks refused the token (HTTP " + status + ")", true);
			}
			if (status < 200 || status >= 300) {
				throw new UpstoxClient.Failure("INDstocks answered HTTP " + status, false);
			}
			JsonNode list = JSON.readTree(response.body()).path("data");
			if (!list.isArray()) {
				throw new UpstoxClient.Failure("INDstocks did not return a holdings list", false);
			}
			List<Holding> result = new ArrayList<>();
			for (JsonNode item : list) {
				String symbol = item.path("symbol").asText("").trim();
				if (!symbol.isEmpty()) {
					result.add(new Holding(symbol, item.path("isin").asText("").trim(), number(item, "total_qty"), number(item, "avg_price"), number(item, "t1_qty")));
				}
			}
			worked = true;
			return result;
		} catch (IOException e) {
			throw new UpstoxClient.Failure("INDstocks could not be reached", false);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new UpstoxClient.Failure("The INDstocks call was interrupted", false);
		} finally {
			if (usage != null) {
				usage.recordExternal(PROVIDER, "holdings", worked, (System.nanoTime() - started) / 1_000_000L);
			}
		}
	}

	// One executed share order of today from the INDstocks order book; side is BUY or SELL. The book carries the instrument's name and ISIN but no symbol.
	public record Trade(String id, String isin, String name, String side, BigDecimal quantity, BigDecimal price, LocalDate day) {
	}

	// Today's equity orders that traded at least one share (INDstocks keeps no older order book). A 401 or 403 is a refusal; rows without an id, a side, a date or a traded quantity are left out.
	public List<Trade> trades(String baseUrl, String token) {
		String root = baseUrl == null ? "" : baseUrl.trim();
		while (root.endsWith("/")) {
			root = root.substring(0, root.length() - 1);
		}
		if (token == null || token.isBlank() || !(root.startsWith("https://") || root.startsWith("http://127.0.0.1") || root.startsWith("http://localhost"))) {
			throw new IllegalStateException("The INDstocks address or token is not usable");
		}
		HttpRequest request = HttpRequest.newBuilder(URI.create(root + WealthServiceConstants.INDSTOCKS_ORDER_BOOK_PATH)).timeout(Duration.ofSeconds(SECONDS)).header("Authorization", token)
				.header("Accept", "application/json").GET().build();
		long started = System.nanoTime();
		boolean worked = false;
		try {
			HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
			int status = response.statusCode();
			if (status == 401 || status == 403) {
				throw new UpstoxClient.Failure("INDstocks refused the token (HTTP " + status + ")", true);
			}
			if (status < 200 || status >= 300) {
				throw new UpstoxClient.Failure("INDstocks answered HTTP " + status, false);
			}
			JsonNode list = JSON.readTree(response.body()).path("data");
			if (!list.isArray()) {
				throw new UpstoxClient.Failure("INDstocks did not return an order list", false);
			}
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
			worked = true;
			return result;
		} catch (IOException e) {
			throw new UpstoxClient.Failure("INDstocks could not be reached", false);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new UpstoxClient.Failure("The INDstocks call was interrupted", false);
		} finally {
			if (usage != null) {
				usage.recordExternal(PROVIDER, "orderbook", worked, (System.nanoTime() - started) / 1_000_000L);
			}
		}
	}

	// The US stocks (INDmoney global): the same token, at the INDmoney host. Pages of 10, at most 20 pages. Quantities and prices are in USD; sold-out rows are left out.
	public List<Holding> usHoldings(String baseUrl, String token) {
		String root = baseUrl == null ? "" : baseUrl.trim();
		while (root.endsWith("/")) {
			root = root.substring(0, root.length() - 1);
		}
		if (WealthServiceConstants.INDSTOCKS_API_HOST.equals(root)) {
			root = WealthServiceConstants.INDSTOCKS_TOKEN_HOST;
		}
		if (token == null || token.isBlank() || !(root.startsWith("https://") || root.startsWith("http://127.0.0.1") || root.startsWith("http://localhost"))) {
			throw new IllegalStateException("The INDstocks address or token is not usable");
		}
		List<Holding> result = new ArrayList<>();
		int offset = 0;
		for (int page = 0; page < WealthServiceConstants.INDSTOCKS_US_MAX_PAGES; page++) {
			HttpRequest request = HttpRequest.newBuilder(URI.create(root + WealthServiceConstants.INDSTOCKS_US_PORTFOLIO_PATH + offset)).timeout(Duration.ofSeconds(SECONDS))
					.header("Authorization", token).header("Accept", "application/json").GET().build();
			long started = System.nanoTime();
			boolean worked = false;
			try {
				HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
				int status = response.statusCode();
				if (status == 401 || status == 403) {
					throw new UpstoxClient.Failure("INDstocks refused the token for US stocks (HTTP " + status + ")", true);
				}
				if (status < 200 || status >= 300) {
					throw new UpstoxClient.Failure("INDstocks US stocks answered HTTP " + status, false);
				}
				JsonNode data = JSON.readTree(response.body()).path("data");
				JsonNode list = data.path("holdings");
				if (!list.isArray()) {
					throw new UpstoxClient.Failure("INDstocks did not return a US holdings list", false);
				}
				for (JsonNode item : list) {
					String symbol = item.path("symbol").asText("").trim();
					if (!symbol.isEmpty() && item.path("is_active").asBoolean(true)) {
						result.add(new Holding(symbol, "", number(item, "quantity"), number(item, "avg_price"), BigDecimal.ZERO));
					}
				}
				worked = true;
				if (!data.path("has_more").asBoolean(false)) {
					return result;
				}
				offset = data.path("next_offset").asInt(offset + list.size());
			} catch (IOException e) {
				throw new UpstoxClient.Failure("INDstocks could not be reached", false);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new UpstoxClient.Failure("The INDstocks call was interrupted", false);
			} finally {
				if (usage != null) {
					usage.recordExternal(PROVIDER, "us-holdings", worked, (System.nanoTime() - started) / 1_000_000L);
				}
			}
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
	// A 4xx is a refusal (UpstoxClient.Failure with refused), a network failure or a server error is not. Nothing secret is logged.
	public String generateToken(String baseUrl, String clientId, String mpin, String totpSecret, long nowMillis) {
		String root = baseUrl == null ? "" : baseUrl.trim();
		while (root.endsWith("/")) {
			root = root.substring(0, root.length() - 1);
		}
		if (WealthServiceConstants.INDSTOCKS_API_HOST.equals(root)) {
			root = WealthServiceConstants.INDSTOCKS_TOKEN_HOST;
		}
		if (!(root.startsWith("https://") || root.startsWith("http://127.0.0.1") || root.startsWith("http://localhost"))) {
			throw new IllegalStateException("The INDstocks address is not usable");
		}
		ObjectNode body = JSON.createObjectNode();
		body.put("mpin", mpin);
		body.put("totp", UpstoxClient.totpCode(totpSecret, nowMillis));
		HttpRequest request = HttpRequest.newBuilder(URI.create(root + WealthServiceConstants.INDSTOCKS_TOKEN_PATH)).timeout(Duration.ofSeconds(SECONDS)).header("Content-Type", "application/json")
				.header("Accept", "application/json").header("x-api-key", clientId).POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
		long started = System.nanoTime();
		boolean worked = false;
		try {
			HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
			int status = response.statusCode();
			if (status >= 400 && status < 500 && status != 429) {
				logRefusal(status, response.body());
				throw new UpstoxClient.Failure("INDstocks refused the sign-in (HTTP " + status + ")", true);
			}
			if (status < 200 || status >= 300) {
				throw new UpstoxClient.Failure("INDstocks answered HTTP " + status, false);
			}
			JsonNode answer = JSON.readTree(response.body());
			String token = answer.path("token").asText("");
			if (token.isBlank()) {
				token = answer.path("data").path("token").asText("");
			}
			if (token.isBlank()) {
				throw new UpstoxClient.Failure("INDstocks did not return a token", false);
			}
			worked = true;
			return token;
		} catch (IOException e) {
			throw new UpstoxClient.Failure("INDstocks could not be reached", false);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new UpstoxClient.Failure("The INDstocks call was interrupted", false);
		} finally {
			if (usage != null) {
				usage.recordExternal(PROVIDER, "token", worked, (System.nanoTime() - started) / 1_000_000L);
			}
		}
	}

	// Only INDstocks's own error text, never the request.
	private static void logRefusal(int status, String body) {
		try {
			JsonNode answer = JSON.readTree(body);
			String text = answer.path("code").asText("") + " " + answer.path("message").asText(answer.path("error").asText(""));
			LOGGER.warn("INDstocks token call answered HTTP " + status + ": " + (text.length() > 160 ? text.substring(0, 160) : text.trim()));
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("INDstocks token call answered HTTP " + status);
		}
	}
}
