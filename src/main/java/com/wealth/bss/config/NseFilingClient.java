package com.wealth.bss.config;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.math.BigDecimal;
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
import com.wealth.bss.config.ShareChanges.ShareChange;
import com.wealth.bss.nexus.service.IfApiUsageService;
import com.wealth.common.logger.KarthiLogger;

// The National Stock Exchange's public Integrated Filing index and the XBRL documents it points to: no key, read only. NSE answers a request on www.nseindia.com with a redirect to nseindia.in,
// which is followed. A filing address is used only when it is https on an NSE host. Every call is counted once as outside usage (provider nse-filings); nothing from an answer is logged.
@Component
public class NseFilingClient {

	private static final KarthiLogger LOGGER = new KarthiLogger(NseFilingClient.class);
	private static final String PROVIDER = "nse-filings";
	private static final String INDEX = "https://www.nseindia.com/api/integrated-filing-results";
	private static final String ANNOUNCEMENTS = "https://www.nseindia.com/api/corporate-announcements";
	private static final String SHAREHOLDINGS = "https://www.nseindia.com/api/corporate-share-holdings-master";
	private static final String BOARD_MEETINGS = "https://www.nseindia.com/api/corporate-board-meetings";
	private static final String SHARE_CHANGES = "https://www.nseindia.com/api/corporates-corporateActions";
	private static final int HOLDINGS_KEPT = 4;
	private static final String FILING_TYPE = "Integrated Filing- Financials";
	private static final String AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36";
	private static final String REFERER = "https://www.nseindia.com/companies-listing/corporate-integrated-filing";
	private static final Set<String> HOSTS = Set.of("nsearchives.nseindia.com", "nsearchives.nseindia.in", "www.nseindia.com", "www.nseindia.in");
	private static final int SECONDS = 20;
	private static final int XBRL_MAX_BYTES = 5 * 1024 * 1024;
	private static final int ANNOUNCEMENTS_MAX_BYTES = 2 * 1024 * 1024;
	private static final int LIST_MAX_BYTES = 2 * 1024 * 1024;
	private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd-MM-uuuu", Locale.ENGLISH);
	private static final DateTimeFormatter QUARTER_END = DateTimeFormatter.ofPattern("d-MMM-uuuu", Locale.ENGLISH);
	private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("d-MMM-uuuu HH:mm:ss", Locale.ENGLISH);
	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

	// One filing as NSE's index lists it: period = the month the reporting period ends (2026-09), filedAt = when NSE got it (ISO, may be null).
	public record Filing(String symbol, String company, String period, LocalDate periodEnd, String xbrlUrl, String filedAt, String consolidated, String audited, String sequenceId, String subType,
			String revisionRemark) {
	}

	// One announcement NSE lists for a company: category (NSE's "desc"), the one-line text, the filed document, when it was filed (ISO instant) and NSE's own id.
	public record Announcement(String symbol, String company, String category, String text, String fileUrl, String filedAt, String sequenceId, String fileSize) {
	}

	// One quarter's shareholding pattern from NSE's listing: the promoter and public shares in percent, when NSE got it (ISO instant) and the filed XBRL document.
	public record Holding(String symbol, String company, LocalDate periodEnd, BigDecimal promoter, BigDecimal publicShare, String filedAt, String fileUrl) {
	}

	// One board meeting NSE lists for a company: the meeting day, NSE's purpose and text, when it was filed (ISO instant) and the filed document.
	public record BoardMeeting(String symbol, String company, LocalDate meetingOn, String purpose, String text, String filedAt, String fileUrl) {
	}

	// NSE refused the request or could not be reached at all: nothing about the share asked for, so a caller may wait and ask again later.
	public static class Unavailable extends IllegalStateException {

		private static final long serialVersionUID = 1L;

		public Unavailable(String message) {
			super(message);
		}
	}

	// NSE answered that this one document does not exist (HTTP 404): NSE itself is reachable, so a caller may go on with another document.
	public static class NotFound extends Unavailable {

		private static final long serialVersionUID = 1L;

		public NotFound(String message) {
			super(message);
		}
	}

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(SECONDS)).followRedirects(HttpClient.Redirect.NORMAL).build();
	private final ObjectMapper mapper = new ObjectMapper();
	private final IfApiUsageService usage;
	private final String indexAddress;
	private final String announcementsAddress;
	private final String shareholdingsAddress;
	private final String boardMeetingsAddress;
	private final String shareChangesAddress;
	private final Predicate<URI> allowed;

	public NseFilingClient() {
		this(null);
	}

	@Autowired
	public NseFilingClient(IfApiUsageService usage) {
		this(usage, INDEX, NseFilingClient::isNseAddress);
	}

	NseFilingClient(IfApiUsageService usage, String indexAddress, Predicate<URI> allowed) {
		this(usage, indexAddress, ANNOUNCEMENTS, allowed);
	}

	NseFilingClient(IfApiUsageService usage, String indexAddress, String announcementsAddress, Predicate<URI> allowed) {
		this(usage, indexAddress, announcementsAddress, SHAREHOLDINGS, BOARD_MEETINGS, allowed);
	}

	NseFilingClient(IfApiUsageService usage, String indexAddress, String announcementsAddress, String shareholdingsAddress, String boardMeetingsAddress, Predicate<URI> allowed) {
		this(usage, indexAddress, announcementsAddress, shareholdingsAddress, boardMeetingsAddress, SHARE_CHANGES, allowed);
	}

	NseFilingClient(IfApiUsageService usage, String indexAddress, String announcementsAddress, String shareholdingsAddress, String boardMeetingsAddress, String shareChangesAddress,
			Predicate<URI> allowed) {
		this.usage = usage;
		this.indexAddress = indexAddress;
		this.announcementsAddress = announcementsAddress;
		this.shareholdingsAddress = shareholdingsAddress;
		this.boardMeetingsAddress = boardMeetingsAddress;
		this.shareChangesAddress = shareChangesAddress;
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

	// Every financial filing NSE lists for the symbol (up to its first 50 rows), one per reporting period (the consolidated one when both exist, else the latest revision), newest period first. Used by AI Discover 2
	// to read the history of the filed figures. Empty for a fund; IllegalStateException when NSE cannot be reached or answers with another shape than expected.
	public List<Filing> filings(String symbol) {
		List<Filing> first = new ArrayList<>();
		for (List<Filing> period : filingsByPeriod(symbol)) {
			first.add(period.get(0));
		}
		return first;
	}

	// The same filings with every choice kept: newest period first, and inside a period the consolidated filings before the standalone ones, the latest revision first. NSE lists revisions whose
	// document no longer exists, so a reader needs the next choice of the same period.
	public List<List<Filing>> filingsByPeriod(String symbol) {
		String query = "?index=equities&type=" + enc(FILING_TYPE) + "&page=1&size=50&period_ended=all&symbol=" + enc(symbol);
		JsonNode rows = json(indexAddress + query).path("data");
		if (!rows.isArray()) {
			throw new IllegalStateException("NSE answered with another shape than expected (no data list)");
		}
		java.util.Map<LocalDate, List<Filing>> byPeriod = new java.util.TreeMap<>(Comparator.reverseOrder());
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
			Filing filing = new Filing(symbol.toUpperCase(Locale.ROOT), company, periodEnd.toString().substring(0, 7), periodEnd, xbrl, filed, row.path("consolidated").asText(""), row.path("audited").asText(""),
					row.path("seq_Id").asText(""), row.path("type_Sub").asText(""), row.path("revision_Remark").asText(""));
			byPeriod.computeIfAbsent(periodEnd, key -> new ArrayList<>()).add(filing);
		}
		Comparator<Filing> best = Comparator.comparing((Filing f) -> "consolidated".equalsIgnoreCase(f.consolidated()) ? 0 : 1)
				.thenComparing(f -> f.filedAt() == null ? "" : f.filedAt(), Comparator.reverseOrder());
		List<List<Filing>> periods = new ArrayList<>();
		for (List<Filing> choices : byPeriod.values()) {
			choices.sort(best);
			periods.add(choices);
		}
		return periods;
	}

	// What NSE lists for the symbol between two days (both included), newest first, with only the rows that name this symbol and carry a date and an NSE-hosted document. An empty list for a fund or a
	// quiet company; IllegalStateException when NSE cannot be reached, answers over 2 MB, or answers with another shape than a list.
	public List<Announcement> announcements(String symbol, LocalDate from, LocalDate to) {
		String query = "?index=equities&symbol=" + enc(symbol) + "&from_date=" + DAY.format(from) + "&to_date=" + DAY.format(to);
		String body = text(announcementsAddress + query, "announcements", "application/json, text/plain, */*");
		if (body.length() > ANNOUNCEMENTS_MAX_BYTES) {
			throw new IllegalStateException("NSE's announcements answer is over the 2 MB safety limit");
		}
		JsonNode rows;
		try {
			rows = mapper.readTree(body);
		} catch (IOException e) {
			throw new IllegalStateException("NSE did not answer with JSON");
		}
		if (!rows.isArray()) {
			throw new IllegalStateException("NSE answered with another shape than expected (no list)");
		}
		List<Announcement> found = new ArrayList<>();
		Set<String> seen = new java.util.HashSet<>();
		for (JsonNode row : rows) {
			String file = row.path("attchmntFile").asText("").trim();
			String filed = stamp(row.path("an_dt").asText(""));
			if (!symbol.equalsIgnoreCase(row.path("symbol").asText("").trim()) || filed == null || file.isEmpty() || !allowed.test(safeUri(file)) || !seen.add(file)) {
				continue;
			}
			found.add(new Announcement(symbol.toUpperCase(Locale.ROOT), row.path("sm_name").asText("").trim(), row.path("desc").asText("").trim(), cleanText(row.path("attchmntText").asText("")), file, filed,
					row.path("seq_id").asText(""), row.path("attFileSize").asText("")));
		}
		found.sort(Comparator.comparing(Announcement::filedAt).reversed());
		return found;
	}

	// The last four quarterly shareholding patterns NSE lists for the symbol, newest period first (one per period, the latest filing of it), only rows that name this symbol, carry percentages, a period
	// and an NSE-hosted document. Empty for a fund; IllegalStateException when NSE cannot be reached or answers with another shape than a list.
	public List<Holding> shareholdings(String symbol) {
		JsonNode rows = list(shareholdingsAddress + "?index=equities&symbol=" + enc(symbol), "shareholdings");
		java.util.Map<LocalDate, Holding> byPeriod = new java.util.TreeMap<>(Comparator.reverseOrder());
		for (JsonNode row : rows) {
			LocalDate period = quarterEnd(row.path("date").asText(""));
			BigDecimal promoter = percent(row.path("pr_and_prgrp").asText(""));
			BigDecimal publicShare = percent(row.path("public_val").asText(""));
			String file = row.path("xbrl").asText("").trim();
			String filed = firstNonNull(stamp(row.path("broadcastDate").asText("")), stamp(row.path("systemDate").asText("")));
			if (!symbol.equalsIgnoreCase(row.path("symbol").asText("").trim()) || period == null || promoter == null || publicShare == null || filed == null || file.isEmpty() || !allowed.test(safeUri(file))) {
				continue;
			}
			Holding held = new Holding(symbol.toUpperCase(Locale.ROOT), row.path("name").asText("").trim(), period, promoter, publicShare, filed, file);
			byPeriod.merge(period, held, (old, added) -> added.filedAt().compareTo(old.filedAt()) > 0 ? added : old);
		}
		return byPeriod.values().stream().limit(HOLDINGS_KEPT).toList();
	}

	// The board meetings NSE lists for the symbol between two days (both included), newest meeting first, one per meeting day (the latest filing of it), only rows that name this symbol and carry a meeting
	// day, a filing time and an NSE-hosted document. Empty for a quiet company; IllegalStateException when NSE cannot be reached or answers with another shape than a list.
	public List<BoardMeeting> boardMeetings(String symbol, LocalDate from, LocalDate to) {
		JsonNode rows = list(boardMeetingsAddress + "?index=equities&symbol=" + enc(symbol) + "&from_date=" + DAY.format(from) + "&to_date=" + DAY.format(to), "board-meetings");
		java.util.Map<LocalDate, BoardMeeting> byDay = new java.util.TreeMap<>(Comparator.reverseOrder());
		for (JsonNode row : rows) {
			LocalDate day = quarterEnd(row.path("bm_date").asText(""));
			String filed = stamp(row.path("bm_timestamp").asText(""));
			String file = row.path("attachment").asText("").trim();
			if (file.isEmpty() || !allowed.test(safeUri(file))) {
				file = row.path("ixbrl").asText("").trim();
			}
			if (!symbol.equalsIgnoreCase(row.path("bm_symbol").asText("").trim()) || day == null || filed == null || file.isEmpty() || !allowed.test(safeUri(file))) {
				continue;
			}
			BoardMeeting meeting = new BoardMeeting(symbol.toUpperCase(Locale.ROOT), row.path("sm_name").asText("").trim(), day, row.path("bm_purpose").asText("").trim(), cleanText(row.path("bm_desc").asText("")), filed, file);
			byDay.merge(day, meeting, (old, added) -> added.filedAt().compareTo(old.filedAt()) > 0 ? added : old);
		}
		return new ArrayList<>(byDay.values());
	}

	// The splits, bonuses and demergers NSE lists for the symbol with an ex-date from that day on (coming ones included), oldest first. Empty when there are none; IllegalStateException when NSE cannot be
	// reached or answers with another shape than a list. A share change without a readable ex-date refuses the whole answer: leaving it out would make a wrong figure look right.
	public List<ShareChange> shareChanges(String symbol, LocalDate from) {
		List<ShareChange> changes = new ArrayList<>();
		for (JsonNode row : list(shareChangesAddress + "?index=equities&symbol=" + enc(symbol), "share-changes")) {
			if (!symbol.equalsIgnoreCase(row.path("symbol").asText("").trim())) {
				continue;
			}
			LocalDate day = quarterEnd(row.path("exDate").asText(""));
			ShareChange change = ShareChanges.parse(day, row.path("subject").asText(""));
			if (change == null) {
				continue;
			}
			if (day == null) {
				throw new IllegalStateException("NSE lists a share change without a readable date");
			}
			if (!day.isBefore(from) && !changes.contains(change)) {
				changes.add(change);
			}
		}
		changes.sort(Comparator.comparing(ShareChange::exDate).thenComparing(ShareChange::subject));
		return changes;
	}

	private JsonNode list(String address, String endpoint) {
		String body = text(address, endpoint, "application/json, text/plain, */*");
		if (body.length() > LIST_MAX_BYTES) {
			throw new IllegalStateException("NSE's " + endpoint + " answer is over the 2 MB safety limit");
		}
		JsonNode rows;
		try {
			rows = mapper.readTree(body);
		} catch (IOException e) {
			throw new IllegalStateException("NSE did not answer with JSON");
		}
		if (!rows.isArray()) {
			throw new IllegalStateException("NSE answered with another shape than expected (no list)");
		}
		return rows;
	}

	private static BigDecimal percent(String text) {
		try {
			BigDecimal value = new BigDecimal(text.trim());
			return value.signum() < 0 || value.compareTo(BigDecimal.valueOf(100)) > 0 ? null : value;
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static String firstNonNull(String a, String b) {
		return a != null ? a : b;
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

	// The text of a CSV file from NSE's archives (an index list, a day's closing prices, the 52-week highs and lows); the same checks and the same 5 MB limit as an XBRL document.
	public String csv(String address) {
		URI uri;
		try {
			uri = URI.create(address);
		} catch (IllegalArgumentException e) {
			throw new IllegalStateException("The file address is not valid");
		}
		if (!allowed.test(uri)) {
			throw new IllegalStateException("The file address is not an NSE https address");
		}
		String text = text(address, "archive", "text/csv, text/plain;q=0.9, */*;q=0.1");
		if (text.length() > XBRL_MAX_BYTES) {
			throw new IllegalStateException("The file is over the 5 MB safety limit");
		}
		return text;
	}

	// A filed document (PDF) as it is, for the text to be read from it; the same address check as an XBRL document. IllegalArgumentException when it is over the size given (nothing is wrong with NSE then).
	public byte[] document(String address, int maxBytes) {
		URI uri = safeUri(address);
		if (uri == null || !allowed.test(uri)) {
			throw new IllegalArgumentException("The filing address is not an NSE https address");
		}
		long started = System.nanoTime();
		boolean worked = false;
		try {
			HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(SECONDS)).header("User-Agent", AGENT).header("Accept", "application/pdf, */*;q=0.1").header("Referer", REFERER).GET().build();
			HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
			try (InputStream body = response.body()) {
				if (response.statusCode() == 404) {
					throw new NotFound("NSE does not have that document (HTTP 404)");
				}
				if (response.statusCode() < 200 || response.statusCode() >= 300) {
					LOGGER.warn("NSE refused a document: HTTP " + response.statusCode());
					throw new Unavailable("NSE refused the request (HTTP " + response.statusCode() + ")");
				}
				worked = true;
				byte[] bytes = body.readNBytes(maxBytes + 1);
				if (bytes.length > maxBytes) {
					throw new IllegalArgumentException("The document is over the size limit");
				}
				return bytes;
			}
		} catch (IOException e) {
			throw new Unavailable("NSE could not be reached");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new Unavailable("NSE call was interrupted");
		} finally {
			if (usage != null) {
				usage.recordExternal(PROVIDER, "document", worked, (System.nanoTime() - started) / 1_000_000L);
			}
		}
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
			if (response.statusCode() == 404) {
				LOGGER.warn("NSE does not have a document it lists: HTTP 404");
				throw new NotFound("NSE does not have that document (HTTP 404)");
			}
			if (response.statusCode() < 200 || response.statusCode() >= 300) {
				LOGGER.warn("NSE refused a request: HTTP " + response.statusCode());
				throw new Unavailable("NSE refused the request (HTTP " + response.statusCode() + ")");
			}
			worked = true;
			return response.body();
		} catch (IOException e) {
			throw new Unavailable("NSE could not be reached");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new Unavailable("NSE call was interrupted");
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

	private static URI safeUri(String address) {
		try {
			return URI.create(address);
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	// Plain text only: markup removed, white space collapsed, at most 1,800 characters.
	static String cleanText(String text) {
		String plain = text == null ? "" : text.replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").trim();
		return plain.length() > 1800 ? plain.substring(0, 1800) : plain;
	}

	private static String firstNonBlank(String a, String b) {
		return a != null && !a.isBlank() ? a.trim() : b == null ? "" : b.trim();
	}

}
