package com.wealth.bss.config;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfApiUsageService;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.invest.StockDto;

// Angel One public instrument master: one big JSON array of every instrument (no login). Read as a stream so the whole file is never held; only cash-market shares of NSE and BSE are kept.
@Component
public class ScripMasterClient {

	private static final KarthiLogger LOGGER = new KarthiLogger(ScripMasterClient.class);
	private static final String PROVIDER = "angel-one";
	private static final int SECONDS = 120;
	private static final Pattern NSE_SERIES = Pattern.compile("^[A-Z0-9&-]+-(EQ|BE|BZ|SM|ST)$");
	private static final Pattern PLAIN = Pattern.compile("^[A-Z0-9&.-]{1,40}$");
	private static final Pattern NUMBER = Pattern.compile("^[0-9]{1,20}$");

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NEVER).build();
	private final ObjectMapper mapper = new ObjectMapper();
	private final IfApiUsageService usage;

	public ScripMasterClient() {
		this(null);
	}

	@Autowired
	public ScripMasterClient(IfApiUsageService usage) {
		this.usage = usage;
	}

	// Downloads the master and keeps the shares; IllegalStateException with a short reason when it cannot be read.
	public List<StockDto> download(String url) {
		long started = System.nanoTime();
		boolean worked = false;
		try {
			HttpResponse<InputStream> response = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(SECONDS)).header("Accept", "application/json").GET().build(),
					HttpResponse.BodyHandlers.ofInputStream());
			try (InputStream body = response.body()) {
				if (response.statusCode() < 200 || response.statusCode() >= 300) {
					LOGGER.warn("The stock list was refused: HTTP " + response.statusCode());
					throw new IllegalStateException("The stock list was refused (HTTP " + response.statusCode() + ")");
				}
				List<StockDto> stocks = read(body);
				worked = true;
				return stocks;
			}
		} catch (IOException e) {
			throw new IllegalStateException("The stock list could not be read");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("The stock list call was interrupted");
		} finally {
			if (usage != null) {
				usage.recordExternal(PROVIDER, WealthServiceConstants.USAGE_STOCK_LIST, worked, (System.nanoTime() - started) / 1_000_000L);
			}
		}
	}

	// The shares in a master array, one object at a time. Not an array, or more shares than the cap, is a failure.
	public List<StockDto> read(InputStream body) throws IOException {
		List<StockDto> stocks = new ArrayList<>();
		try (JsonParser parser = new JsonFactory().createParser(body)) {
			if (parser.nextToken() != JsonToken.START_ARRAY) {
				throw new IllegalStateException("The stock list is not a list");
			}
			while (parser.nextToken() == JsonToken.START_OBJECT) {
				StockDto stock = share(mapper.readTree(parser));
				if (stock != null) {
					if (stocks.size() >= WealthServiceConstants.STOCK_MAX_LISTED) {
						throw new IllegalStateException("The stock list is larger than expected");
					}
					stocks.add(stock);
				}
			}
		}
		return stocks;
	}

	// A cash-market share (no derivative type) of NSE (series EQ, BE, BZ, SM, ST) or BSE; null for anything else.
	private static StockDto share(JsonNode item) {
		String exchange = item.path("exch_seg").asText("").trim().toUpperCase(Locale.ROOT);
		String symbol = item.path("symbol").asText("").trim().toUpperCase(Locale.ROOT);
		String token = item.path("token").asText("").trim();
		if (!item.path("instrumenttype").asText("").isBlank() || !NUMBER.matcher(token).matches()) {
			return null;
		}
		boolean listed = "NSE".equals(exchange) ? NSE_SERIES.matcher(symbol).matches() : "BSE".equals(exchange) && PLAIN.matcher(symbol).matches();
		if (!listed) {
			return null;
		}
		StockDto stock = new StockDto();
		stock.setExchange(exchange);
		stock.setToken(token);
		stock.setSymbol(symbol);
		String name = item.path("name").asText("").replaceAll("\\p{Cntrl}", " ").trim();
		stock.setName(name.length() > 80 ? name.substring(0, 80) : name);
		stock.setLotSize(lot(item.path("lotsize").asText("")));
		stock.setTickSize(tick(item.path("tick_size").asText("")));
		return stock;
	}

	private static Integer lot(String text) {
		try {
			int value = Integer.parseInt(text.trim());
			return value > 0 ? value : null;
		} catch (NumberFormatException e) {
			return null;
		}
	}

	// Angel One gives the tick size in paise ("5.000000" is 0.05 rupee); stored in rupees.
	private static BigDecimal tick(String text) {
		try {
			BigDecimal paise = new BigDecimal(text.trim());
			return paise.signum() > 0 ? paise.movePointLeft(2).setScale(4, RoundingMode.HALF_UP) : null;
		} catch (NumberFormatException e) {
			return null;
		}
	}
}
