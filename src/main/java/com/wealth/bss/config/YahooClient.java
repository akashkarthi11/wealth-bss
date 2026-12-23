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
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.config.AngelOneClient.Candle;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfApiUsageService;
import com.wealth.common.logger.KarthiLogger;

// Yahoo Finance's public chart endpoint, read only: a share's daily closes, and one day's last trade from its hourly bars. No sign-in, no key. Used when Angel One has none for a stock (a refusal or a rate limit),
// so the price history is never only as good as one broker's own limits.
@Component
public class YahooClient {

	private static final KarthiLogger LOGGER = new KarthiLogger(YahooClient.class);
	private static final String PROVIDER = "yahoo";
	private static final String CHART = "/v8/finance/chart/";
	private static final int SECONDS = 15;
	private static final ZoneId ZONE = ZoneId.of(WealthServiceConstants.BROKER_ZONE);
	private static final int SESSION_OPEN_MINUTE = 9 * 60 + 15;
	private static final int SESSION_CLOSE_MINUTE = 15 * 60 + 30;
	private static final java.time.format.DateTimeFormatter CANDLE_START = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(SECONDS)).followRedirects(HttpClient.Redirect.NORMAL).build();
	private final ObjectMapper mapper = new ObjectMapper();
	private final IfApiUsageService usage;

	public YahooClient() {
		this(null);
	}

	@Autowired
	public YahooClient(IfApiUsageService usage) {
		this.usage = usage;
	}

	// The daily closes of one symbol (Yahoo's own form, e.g. RELIANCE.NS), oldest first, for the days from..to inclusive. An empty list when Yahoo has none for the range;
	// IllegalStateException with a short reason when it refuses or cannot be reached. A day with no close (a Yahoo gap) is left out.
	public List<Candle> dailyCloses(String baseUrl, String symbol, LocalDate from, LocalDate to) {
		JsonNode result = chart(baseUrl, symbol, from, to, "1d");
		JsonNode timestamps = result.path("timestamp");
		JsonNode closes = result.path("indicators").path("quote").path(0).path("close");
		List<Candle> candles = new ArrayList<>();
		for (int i = 0; i < timestamps.size() && i < closes.size(); i++) {
			BigDecimal close = price(closes.get(i));
			if (close != null) {
				candles.add(new Candle(day(timestamps.get(i)), close));
			}
		}
		return candles;
	}

	// The daily candles of one symbol (open, high, low, close, volume), oldest first, time written as Angel One writes a day. A day with a missing price is left out. Same refusals as dailyCloses.
	public List<AngelOneClient.Bar> dailyBars(String baseUrl, String symbol, LocalDate from, LocalDate to) {
		JsonNode result = chart(baseUrl, symbol, from, to, "1d");
		JsonNode timestamps = result.path("timestamp");
		JsonNode quote = result.path("indicators").path("quote").path(0);
		List<AngelOneClient.Bar> bars = new ArrayList<>();
		for (int i = 0; i < timestamps.size(); i++) {
			BigDecimal open = price(quote.path("open").get(i));
			BigDecimal high = price(quote.path("high").get(i));
			BigDecimal low = price(quote.path("low").get(i));
			BigDecimal close = price(quote.path("close").get(i));
			if (open != null && high != null && low != null && close != null) {
				bars.add(new AngelOneClient.Bar(day(timestamps.get(i)) + "T00:00:00+05:30", open, high, low, close, quote.path("volume").path(i).asLong(0)));
			}
		}
		return bars;
	}

	// The 15-minute candles of one symbol for the India days from..to whole, oldest first, time written as Angel One writes a candle's start. Only candles that start inside the NSE session
	// (09:15 up to 15:30, which leaves out the closing-auction stub) and have every price. Yahoo keeps about 60 days of them. Same refusals as dailyCloses.
	public List<AngelOneClient.Bar> quarterBars(String baseUrl, String symbol, LocalDate from, LocalDate to) {
		JsonNode result = chart(baseUrl, symbol, from, to, "15m");
		JsonNode timestamps = result.path("timestamp");
		JsonNode quote = result.path("indicators").path("quote").path(0);
		List<AngelOneClient.Bar> bars = new ArrayList<>();
		for (int i = 0; i < timestamps.size(); i++) {
			java.time.ZonedDateTime at = Instant.ofEpochSecond(timestamps.get(i).asLong()).atZone(ZONE);
			int minute = at.getHour() * 60 + at.getMinute();
			BigDecimal open = price(quote.path("open").get(i));
			BigDecimal high = price(quote.path("high").get(i));
			BigDecimal low = price(quote.path("low").get(i));
			BigDecimal close = price(quote.path("close").get(i));
			if (minute >= SESSION_OPEN_MINUTE && minute < SESSION_CLOSE_MINUTE && open != null && high != null && low != null && close != null) {
				bars.add(new AngelOneClient.Bar(at.toLocalDateTime().format(CANDLE_START) + "+05:30", open, high, low, close, quote.path("volume").path(i).asLong(0)));
			}
		}
		return bars;
	}

	// The last price one symbol traded at on one day in India, from Yahoo's hourly bars, or null when it did not trade that day (a weekend or a holiday). For a day the daily
	// bars leave out although the market was open. Hourly bars reach back about two years: an older day is refused, and fails like any other refusal.
	public BigDecimal lastTradeOfDay(String baseUrl, String symbol, LocalDate day) {
		JsonNode result = chart(baseUrl, symbol, day, day, "1h");
		JsonNode timestamps = result.path("timestamp");
		JsonNode closes = result.path("indicators").path("quote").path(0).path("close");
		BigDecimal last = null;
		long lastAt = Long.MIN_VALUE;
		for (int i = 0; i < timestamps.size() && i < closes.size(); i++) {
			BigDecimal close = price(closes.get(i));
			long at = timestamps.get(i).asLong();
			if (close != null && at > lastAt && day.equals(day(timestamps.get(i)))) {
				last = close;
				lastAt = at;
			}
		}
		return last;
	}

	// One bar's close, or null for a gap (no close, or one that is not a price).
	private static BigDecimal price(JsonNode closeNode) {
		if (closeNode == null || closeNode.isNull()) {
			return null;
		}
		// Yahoo sends single-precision numbers written out long (101.30000305175781): four places is the price that was meant
		BigDecimal close = closeNode.decimalValue().setScale(4, java.math.RoundingMode.HALF_UP);
		return close.signum() <= 0 ? null : close;
	}

	// The bar's own time, read as a day in India.
	private static LocalDate day(JsonNode timestamp) {
		return Instant.ofEpochSecond(timestamp.asLong()).atZone(ZONE).toLocalDate();
	}

	// One chart answer for the India days from..to whole, at the given bar size: the first result, which is empty when Yahoo has nothing for the range.
	private JsonNode chart(String baseUrl, String symbol, LocalDate from, LocalDate to, String interval) {
		long started = System.nanoTime();
		boolean worked = false;
		try {
			long period1 = from.atStartOfDay(ZONE).toEpochSecond();
			long period2 = to.plusDays(1).atStartOfDay(ZONE).toEpochSecond();
			String url = baseUrl.replaceAll("/+$", "") + CHART + URLEncoder.encode(symbol, StandardCharsets.UTF_8) + "?period1=" + period1 + "&period2=" + period2 + "&interval=" + interval;
			HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(SECONDS)).header("User-Agent", "Mozilla/5.0").GET().build();
			HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
			JsonNode body;
			try {
				body = mapper.readTree(response.body());
			} catch (IOException e) {
				body = mapper.createObjectNode();
			}
			if (response.statusCode() < 200 || response.statusCode() >= 300) {
				LOGGER.warn("Yahoo refused a request: HTTP " + response.statusCode());
				throw new IllegalStateException("Yahoo refused the request (HTTP " + response.statusCode() + ")");
			}
			JsonNode error = body.path("chart").path("error");
			if (!error.isMissingNode() && !error.isNull()) {
				throw new IllegalStateException(error.path("description").asText("Yahoo refused the request"));
			}
			worked = true;
			return body.path("chart").path("result").path(0);
		} catch (IOException e) {
			throw new IllegalStateException("Yahoo could not be reached");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Yahoo call was interrupted");
		} finally {
			if (usage != null) {
				usage.recordExternal(PROVIDER, "candles", worked, (System.nanoTime() - started) / 1_000_000L);
			}
		}
	}
}
