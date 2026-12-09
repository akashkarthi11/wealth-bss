package com.wealth.bss.config;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfApiUsageService;

// The daily NAV of every Indian mutual fund, from AMFI's public list (no key). One call returns all funds; each line is
// scheme code;ISIN;ISIN (reinvestment);scheme name;...;NAV;date (the NAV and the date are the last two; older lists had no plan and option columns). Counted once as outside usage (provider amfi).
@Component
public class AmfiClient {

	// One fund's latest NAV; day is YYYY-MM-DD.
	public record Nav(BigDecimal value, String day) {
	}

	private static final String PROVIDER = "amfi";
	private static final int SECONDS = 30;
	private static final DateTimeFormatter AMFI_DAY = DateTimeFormatter.ofPattern("d-MMM-uuuu", Locale.ENGLISH);

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(SECONDS)).followRedirects(HttpClient.Redirect.NORMAL).build();
	private final IfApiUsageService usage;
	private final String url;
	// The parsed list is reused for 30 minutes (AMFI publishes once a day), so back-to-back uploads do not each download the file.
	private static final long CACHE_MILLIS = 1_800_000L;
	private Map<String, Nav> cached;
	private long cachedAt;

	@Autowired
	public AmfiClient(IfApiUsageService usage) {
		this(usage, WealthServiceConstants.AMFI_NAV_URL);
	}

	public AmfiClient(IfApiUsageService usage, String url) {
		this.usage = usage;
		this.url = url;
	}

	// The NAV of every fund by ISIN (a fund's two ISINs both point at its NAV). An IllegalStateException with a short message when the list cannot be fetched.
	public synchronized Map<String, Nav> navs() {
		if (cached != null && System.currentTimeMillis() - cachedAt < CACHE_MILLIS) {
			return cached;
		}
		long started = System.nanoTime();
		boolean worked = false;
		try {
			HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(SECONDS)).GET().build(), HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 200) {
				throw new IllegalStateException("AMFI answered HTTP " + response.statusCode());
			}
			Map<String, Nav> result = parse(response.body());
			if (result.isEmpty()) {
				throw new IllegalStateException("AMFI returned no NAV");
			}
			worked = true;
			cached = result;
			cachedAt = System.currentTimeMillis();
			return result;
		} catch (IOException e) {
			throw new IllegalStateException("AMFI could not be reached");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("The AMFI call was interrupted");
		} finally {
			if (usage != null) {
				usage.recordExternal(PROVIDER, "nav-all", worked, (System.nanoTime() - started) / 1_000_000L);
			}
		}
	}

	static Map<String, Nav> parse(String body) {
		Map<String, Nav> result = new HashMap<>();
		for (String line : body.split("\\r?\\n")) {
			String[] parts = line.split(";");
			if (parts.length < 6) {
				continue;
			}
			Nav nav;
			try {
				BigDecimal value = new BigDecimal(parts[parts.length - 2].trim());
				if (value.signum() <= 0) {
					continue;
				}
				nav = new Nav(value, LocalDate.parse(parts[parts.length - 1].trim(), AMFI_DAY).toString());
			} catch (NumberFormatException | DateTimeParseException e) {
				continue;
			}
			for (int i = 1; i <= 2; i++) {
				String isin = parts[i].trim();
				if (isin.startsWith("INF") && isin.length() == 12) {
					result.put(isin, nav);
				}
			}
		}
		return result;
	}
}
