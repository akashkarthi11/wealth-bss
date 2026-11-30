package com.wealth.bss.config;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.nexus.service.IfApiUsageService;
import com.wealth.common.logger.KarthiLogger;

// The National Stock Exchange's public Integrated Filing index and the XBRL documents it points to: no key, read only. NSE answers a request on www.nseindia.com with a redirect to nseindia.in,
// which is followed. A filing address is used only when it is https on an NSE host. Every call is counted once as outside usage (provider nse-filings); nothing from an answer is logged.
@Component
public class NseFilingClient {

	private static final KarthiLogger LOGGER = new KarthiLogger(NseFilingClient.class);
	private static final String PROVIDER = "nse-filings";
	private static final String INDEX = "https://www.nseindia.com/api/integrated-filing-results";
	private static final String FILING_TYPE = "Integrated Filing- Financials";
	private static final String AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36";
	private static final String REFERER = "https://www.nseindia.com/companies-listing/corporate-integrated-filing";
	private static final Set<String> HOSTS = Set.of("nsearchives.nseindia.com", "nsearchives.nseindia.in", "www.nseindia.com", "www.nseindia.in");
	private static final int SECONDS = 20;
	private static final int XBRL_MAX_BYTES = 5 * 1024 * 1024;
	private static final DateTimeFormatter QUARTER_END = DateTimeFormatter.ofPattern("d-MMM-uuuu", Locale.ENGLISH);
	private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("d-MMM-uuuu HH:mm:ss", Locale.ENGLISH);
	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

	// One filing as NSE's index lists it: period = the month the reporting period ends (2026-09), filedAt = when NSE got it (ISO, may be null).
	public record Filing(String symbol, String company, String period, LocalDate periodEnd, String xbrlUrl, String filedAt, String consolidated, String audited, String sequenceId, String subType,
			String revisionRemark) {
	}

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(SECONDS)).followRedirects(HttpClient.Redirect.NORMAL).build();
	private final ObjectMapper mapper = new ObjectMapper();
	private final IfApiUsageService usage;
	private final String indexAddress;
	private final Predicate<URI> allowed;

	public NseFilingClient() {
		this(null);
	}

	@Autowired
	public NseFilingClient(IfApiUsageService usage) {
		this(usage, INDEX, NseFilingClient::isNseAddress);
	}

	NseFilingClient(IfApiUsageService usage, String indexAddress, Predicate<URI> allowed) {
		this.usage = usage;
		this.indexAddress = indexAddress;
		this.allowed = allowed;
	}

	static boolean isNseAddress(URI uri) {
		return uri != null && "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && HOSTS.contains(uri.getHost().toLowerCase(Locale.ROOT));
	}

	// The newest financial filing NSE lists for the symbol: the latest reporting period first, then the consolidated one, then the latest revision. Optional.empty when NSE lists none (a fund, or a
	// company that has not filed in the new format); IllegalStateException when NSE cannot be reached or its answer has another shape than expected.
	public Optional<Filing> latestFiling(String symbol) {
		String query = "?index=equities&type=" + enc(FILING_TYPE) + "&page=1&size=50&period_ended=all&symbol=" + enc(symbol);
		JsonNode body = json(indexAddress + query);
		JsonNode rows = body.path("data");
		if (!rows.isArray()) {
			throw new IllegalStateException("NSE answered with another shape than expected (no data list)");
		}
		List<Filing> candidates = new ArrayList<>();
		for (JsonNode row : rows) {
			if (!symbol.equalsIgnoreCase(row.path("symbol").asText("").trim()) || !FILING_TYPE.equals(row.path("type").asText(""))) {
				continue;
			}
			String xbrl = row.path("xbrl").asText("").trim();
			LocalDate periodEnd = quarterEnd(row.path("qe_Date").asText(""));
			if (xbrl.isEmpty() || periodEnd == null || !allowed.test(URI.create(xbrl))) {
				continue;
			}
			String company = firstNonBlank(row.path("cmName").asText(""), row.path("smName").asText(""));
			String filed = stamp(row.path("revised_Date").asText("")) != null ? stamp(row.path("revised_Date").asText("")) : stamp(row.path("creation_Date").asText(""));
			candidates.add(new Filing(symbol.toUpperCase(Locale.ROOT), company, periodEnd.toString().substring(0, 7), periodEnd, xbrl, filed, row.path("consolidated").asText(""), row.path("audited").asText(""),
					row.path("seq_Id").asText(""), row.path("type_Sub").asText(""), row.path("revision_Remark").asText("")));
		}
		return candidates.stream().max(Comparator.comparing(Filing::periodEnd).thenComparing(f -> "consolidated".equalsIgnoreCase(f.consolidated()) ? 1 : 0)
				.thenComparing(f -> f.filedAt() == null ? "" : f.filedAt()));
	}

	// The text of an XBRL document NSE filed; IllegalStateException when the address is not an NSE https address, NSE refuses, or the document is over 5 MB.
	public String xbrl(String address) {
		URI uri;
		try {
			uri = URI.create(address);
		} catch (IllegalArgumentException e) {
			throw new IllegalStateException("The filing address is not valid");
		}
		if (!allowed.test(uri)) {
			throw new IllegalStateException("The filing address is not an NSE https address");
		}
		String text = text(address, "xbrl", "application/xml, text/xml, application/octet-stream;q=0.9, */*;q=0.1");
		if (text.length() > XBRL_MAX_BYTES) {
			throw new IllegalStateException("The XBRL document is over the 5 MB safety limit");
		}
		return text;
	}

	private JsonNode json(String address) {
		String body = text(address, "filings", "application/json, text/plain, */*");
		try {
			return mapper.readTree(body);
		} catch (IOException e) {
			throw new IllegalStateException("NSE did not answer with JSON");
		}
	}

	private String text(String address, String endpoint, String accept) {
		long started = System.nanoTime();
		boolean worked = false;
		try {
			HttpRequest request = HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofSeconds(SECONDS)).header("User-Agent", AGENT).header("Accept", accept).header("Referer", REFERER).GET().build();
			HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() < 200 || response.statusCode() >= 300) {
				LOGGER.warn("NSE refused a request: HTTP " + response.statusCode());
				throw new IllegalStateException("NSE refused the request (HTTP " + response.statusCode() + ")");
			}
			worked = true;
			return response.body();
		} catch (IOException e) {
			throw new IllegalStateException("NSE could not be reached");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("NSE call was interrupted");
		} finally {
			if (usage != null) {
				usage.recordExternal(PROVIDER, endpoint, worked, (System.nanoTime() - started) / 1_000_000L);
			}
		}
	}

	private static String enc(String text) {
		return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
	}

	// "30-SEP-2026" -> 2026-09-30
	private static LocalDate quarterEnd(String text) {
		String clean = text == null ? "" : text.trim();
		try {
			return LocalDate.parse(titleMonth(clean), QUARTER_END);
		} catch (DateTimeParseException e) {
			return null;
		}
	}

	// 30-SEP-2026 -> 30-Sep-2026 (NSE writes the month in capitals)
	private static String titleMonth(String text) {
		String[] parts = text.split("-");
		if (parts.length != 3 || parts[1].length() < 3) {
			return text;
		}
		return parts[0] + "-" + parts[1].substring(0, 1).toUpperCase(Locale.ROOT) + parts[1].substring(1).toLowerCase(Locale.ROOT) + "-" + parts[2];
	}

	// "12-Nov-2026 15:38:17" (Indian time) -> ISO instant, or null
	private static String stamp(String text) {
		if (text == null || text.isBlank()) {
			return null;
		}
		String clean = text.trim();
		int space = clean.indexOf(' ');
		if (space < 0) {
			return null;
		}
		try {
			return java.time.LocalDateTime.parse(titleMonth(clean.substring(0, space)) + " " + clean.substring(space + 1), STAMP).atZone(IST).toInstant().toString();
		} catch (DateTimeParseException e) {
			return null;
		}
	}

	private static String firstNonBlank(String a, String b) {
		return a != null && !a.isBlank() ? a.trim() : b == null ? "" : b.trim();
	}

}
