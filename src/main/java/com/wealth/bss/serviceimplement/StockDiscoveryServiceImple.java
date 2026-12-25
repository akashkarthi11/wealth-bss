package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthDiscoveryDao;
import com.wealth.bss.common.model.entity.WealthDiscoveryIdeaEntity;
import com.wealth.bss.common.model.entity.WealthDiscoveryProgressEntity;
import com.wealth.bss.common.model.entity.WealthDiscoveryStockEntity;
import com.wealth.bss.config.DiscoveryJobSettings;
import com.wealth.bss.config.NseFilingClient;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfStockAdvisorService;
import com.wealth.bss.serviceinterface.IfStockDiscoveryService;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.advisor.DiscoverIdeaDto;
import com.wealth.common.model.dto.advisor.DiscoverListDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class StockDiscoveryServiceImple implements IfStockDiscoveryService {

	private static final KarthiLogger LOGGER = new KarthiLogger(StockDiscoveryServiceImple.class);
	// How many shares are wanted on the list at once; the search stops while that many are listed.
	static final int WANTED = 3;
	// A BUY below this confidence (0 to 100) is not listed.
	static final int MIN_CONFIDENCE = 70;
	// A listed share leaves the list after this many days; a share that was looked at is looked at again only after RECHECK_DAYS.
	static final int IDEA_DAYS = 14;
	static final int RECHECK_DAYS = 10;
	// A share whose evidence was not complete is not written off: it goes back in the queue and is tried again after this many hours (a statement may have been filed, a fresh price stored).
	static final int INCOMPLETE_RECHECK_HOURS = 20;
	// A share whose debate still asked for more data after the further search is debated again after this many days, not written off.
	static final int UNDECIDED_RECHECK_DAYS = 7;
	// A share whose debate stopped or was lost has no result, so it is debated again after this many days.
	static final int STOPPED_RECHECK_DAYS = 1;
	static final String STILL_DATA_REQUIRED = "DATA REQUIRED after the debate and a further search";
	// The largest share of a portfolio one listed share may be given, in percent, whatever the debate said.
	private static final BigDecimal MAX_ALLOCATION = new BigDecimal("5");
	private static final BigDecimal DEFAULT_ALLOCATION = BigDecimal.ONE;
	// After a fetch that was refused the search waits this long, twice as long for each refusal in a row, up to the longest wait; it never gives up on the share.
	static final int PAUSE_MINUTES = 60;
	static final int MAX_PAUSE_MINUTES = 720;
	private static final int SCREEN_HOURS = 20;
	private static final int PREPARING_STALE_MINUTES = 30;
	private static final int RUN_STALE_HOURS = 6;
	private static final int OTHER_RUN_MINUTES = 10;
	private static final int LOOK_BACK_DAYS = 7;
	private static final int MIN_LIST_ROWS = 50;
	private static final String ARCHIVE = "https://nsearchives.nseindia.com";
	static final String LIST_PATH = "/content/indices/ind_niftytotalmarket_list.csv";
	static final String HIGH_LOW_PATH = "/content/CM_52_wk_High_low_%s.csv";
	static final String PRICES_PATH = "/products/content/sec_bhavdata_full_%s.csv";
	static final String EVIDENCE_NOT_COMPLETE = "Evidence not complete";
	private static final DateTimeFormatter FILE_DAY = DateTimeFormatter.ofPattern("ddMMuuuu");
	private static final DateTimeFormatter WAIT_TIME = DateTimeFormatter.ofPattern("HH:mm");
	private static final DateTimeFormatter DUE_TIME = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH);
	private static final DateTimeFormatter HIGH_LOW_DAY = new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("dd-MMM-uuuu").toFormatter(Locale.ENGLISH);
	private static final Pattern SYMBOL = Pattern.compile("^[A-Z0-9&-]{1,30}$");
	private static final BigDecimal HUNDRED = new BigDecimal("100");

	// The 52-week high and low of a share with the days they were reached.
	record Range(BigDecimal high, LocalDate highOn, BigDecimal low, LocalDate lowOn) {
	}

	private final IfWealthDiscoveryDao dao;
	private final IfStockAdvisorService advisor;
	private final NseFilingClient nse;
	private final Clock clock;
	private final String archive;
	private final DiscoveryJobSettings discoverySettings;
	// Kept in memory: a restart of this server ends the wait, and the next step simply tries again.
	private volatile Instant pausedUntil = Instant.EPOCH;
	private volatile String pauseReason = "";
	// how many fetches in a row were refused; a debate that starts sets it back to none
	private final AtomicInteger refusals = new AtomicInteger();

	@Autowired
	public StockDiscoveryServiceImple(IfWealthDiscoveryDao dao, IfStockAdvisorService advisor, NseFilingClient nse, DiscoveryJobSettings discoverySettings) {
		this(dao, advisor, nse, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)), ARCHIVE, discoverySettings);
	}

	StockDiscoveryServiceImple(IfWealthDiscoveryDao dao, IfStockAdvisorService advisor, NseFilingClient nse, Clock clock, String archive) {
		this(dao, advisor, nse, clock, archive, new DiscoveryJobSettings());
	}

	StockDiscoveryServiceImple(IfWealthDiscoveryDao dao, IfStockAdvisorService advisor, NseFilingClient nse, Clock clock, String archive, DiscoveryJobSettings discoverySettings) {
		this.dao = dao;
		this.advisor = advisor;
		this.nse = nse;
		this.clock = clock;
		this.archive = archive;
		this.discoverySettings = discoverySettings;
	}

	@Override
	public DiscoverListDto list() {
		String userId = RequestHeaderUtil.getUserId();
		BigDecimal value = userId == null || userId.isBlank() ? BigDecimal.ZERO : dao.findPortfolioValue(userId);
		List<DiscoverIdeaDto> ideas = new ArrayList<>();
		for (WealthDiscoveryIdeaEntity row : dao.findOpenIdeas()) {
			ideas.add(idea(row, value));
		}
		WealthDiscoveryProgressEntity progress = dao.findProgress(dayStart());
		WealthDiscoveryStockEntity now = dao.findInProgress().stream().findFirst().orElse(null);
		boolean agentReady = advisor.agentReady();
		DiscoverListDto result = new DiscoverListDto();
		result.setIdeas(ideas);
		result.setWanted(WANTED);
		result.setAgentReady(agentReady);
		result.setPortfolioValue(value);
		result.setUniverse(progress == null ? 0 : progress.getUniverse());
		result.setExaminedToday(progress == null ? 0 : progress.getExaminedToday());
		result.setExaminedTotal(progress == null ? 0 : progress.getExaminedTotal());
		result.setLastExaminedAt(progress == null ? null : progress.getLastExaminedAt());
		result.setSearching(now != null);
		result.setExamining(now == null ? null : now.getSymbol());
		result.setExaminingRunId(now == null ? null : now.getRunId());
		String status = status(agentReady, ideas.size(), now, result.getUniverse());
		int waitingForData = progress == null ? 0 : progress.getWaitingForData();
		result.setStatus(waitingForData > 0 ? status + " " + waitingForData + (waitingForData == 1 ? " share is" : " shares are") + " waiting for data and will be tried again." : status);
		return result;
	}

	// The quantity is the caller's own: the suggested share of their priced holdings, in whole shares at the buy price. Nothing is worked out for a caller who holds nothing priced.
	private static DiscoverIdeaDto idea(WealthDiscoveryIdeaEntity row, BigDecimal portfolioValue) {
		DiscoverIdeaDto dto = new DiscoverIdeaDto();
		dto.setSymbol(row.getSymbol());
		dto.setCompany(row.getName());
		dto.setRunId(row.getRunId());
		dto.setFoundAt(row.getFoundAt());
		dto.setExpiresAt(row.getExpiresAt());
		dto.setConfidence(row.getConfidence());
		dto.setBuyPrice(row.getBuyPrice());
		dto.setAllocationPct(row.getAllocationPct());
		dto.setReason(row.getReason());
		dto.setRisk(row.getRisk());
		if (portfolioValue != null && portfolioValue.signum() > 0 && row.getBuyPrice() != null && row.getBuyPrice().signum() > 0 && row.getAllocationPct() != null) {
			BigDecimal budget = portfolioValue.multiply(row.getAllocationPct()).divide(HUNDRED, 2, RoundingMode.DOWN);
			long quantity = budget.divide(row.getBuyPrice(), 0, RoundingMode.DOWN).longValue();
			dto.setQuantity(quantity);
			dto.setAmount(row.getBuyPrice().multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP));
		}
		return dto;
	}

	private String status(boolean agentReady, int listed, WealthDiscoveryStockEntity now, int universe) {
		if (!agentReady) {
			return "The AI agent is not set up, so the search cannot run.";
		}
		if (now != null) {
			return "debating".equals(now.getStatus()) ? "The debate on " + now.getSymbol() + " is running." : "Collecting the prices and the evidence of " + now.getSymbol() + ".";
		}
		if (listed >= WANTED) {
			return WANTED + " shares are listed. The search starts again when one of them leaves the list.";
		}
		if (Instant.now(clock).isBefore(pausedUntil)) {
			return "The search is waiting because " + pauseReason + ". It tries again after " + WAIT_TIME.format(pausedUntil.atZone(clock.getZone())) + ".";
		}
		if (universe == 0) {
			return "The list of shares has not been read yet. The search starts by itself.";
		}
		int maxDebatesPerDay = discoverySettings.current().maxDebatesPerDay();
		if (dao.countDebatedSince(dayStart()) >= maxDebatesPerDay) {
			return "Today's " + maxDebatesPerDay + " debates are done. The search goes on tomorrow.";
		}
		Timestamp due = dao.findNextDueAt(RECHECK_DAYS, INCOMPLETE_RECHECK_HOURS, UNDECIDED_RECHECK_DAYS, STOPPED_RECHECK_DAYS);
		if (due != null && due.toInstant().isAfter(Instant.now(clock))) {
			return "All shares have been looked at. The next one is due again on " + DUE_TIME.format(due.toInstant().atZone(clock.getZone())) + ".";
		}
		return "Waiting for a free moment to look at the next share.";
	}

	@Override
	public String prepareNext() {
		settle();
		dao.expireIdeas();
		if (!advisor.agentReady() || Instant.now(clock).isBefore(pausedUntil)) {
			return null;
		}
		Timestamp screened = dao.findLastScreenedAt();
		if (screened == null || screened.toInstant().isBefore(Instant.now(clock).minus(Duration.ofHours(SCREEN_HOURS)))) {
			try {
				LOGGER.info("AI Discover ranked " + screen() + " shares of the index");
			} catch (IllegalStateException e) {
				LOGGER.warn("AI Discover could not read the index and price files: " + e.getMessage());
				if (screened == null) {
					return null;
				}
			}
		}
		if (dao.countOpenIdeas() >= WANTED || dao.findInProgress().size() >= StockAdvisorServiceImple.PARALLEL_DEBATES || dao.countDebatedSince(dayStart()) >= discoverySettings.current().maxDebatesPerDay() || dao.countOtherActiveRuns(OTHER_RUN_MINUTES) > 0) {
			return null;
		}
		WealthDiscoveryStockEntity next = dao.findNext(RECHECK_DAYS, INCOMPLETE_RECHECK_HOURS, UNDECIDED_RECHECK_DAYS, STOPPED_RECHECK_DAYS);
		if (next == null || !dao.markPreparing(next.getSymbol())) {
			return null;
		}
		dao.ensureInstrument(next.getSymbol(), next.getName() == null || next.getName().isBlank() ? next.getSymbol() : next.getName(), next.getIsin());
		return next.getSymbol();
	}

	@Override
	public String startDebate(String symbol, String userId) {
		String runId = advisor.startDiscovery(userId, symbol);
		if (runId == null) {
			// It stays as preparing and goes back in the queue after half an hour, so an agent that is down is not asked every few minutes.
			return null;
		}
		refusals.set(0);
		dao.markDebating(symbol, runId);
		return runId;
	}

	@Override
	public void waitAfterRefusedFetch(String symbol, String reason) {
		int inARow = Math.min(refusals.incrementAndGet(), 16);
		long minutes = Math.min((long) PAUSE_MINUTES << Math.min(inARow - 1, 8), MAX_PAUSE_MINUTES);
		dao.release(symbol);
		pauseReason = reason == null ? "" : reason;
		pausedUntil = Instant.now(clock).plus(Duration.ofMinutes(minutes));
		LOGGER.warn("AI Discover put " + symbol + " back and waits " + minutes + " minutes (refusal " + inARow + " in a row): " + pauseReason);
	}

	// Closes what has finished: a debate that ended is judged (and its share listed when it passed); one that failed or stopped moving is given up; a share whose preparation never reached a
	// debate goes back in the queue.
	private void settle() {
		Instant now = Instant.now(clock);
		for (WealthDiscoveryStockEntity row : dao.findInProgress()) {
			if (!"debating".equals(row.getStatus())) {
				if (row.getChangedAt() == null || row.getChangedAt().toInstant().isBefore(now.minus(Duration.ofMinutes(PREPARING_STALE_MINUTES)))) {
					dao.release(row.getSymbol());
				}
				continue;
			}
			WealthDiscoveryStockEntity run = row.getRunId() == null ? null : dao.findRunResult(row.getRunId());
			if (run == null) {
				dao.markExamined(row.getSymbol(), "The debate was not found");
			} else if ("completed".equals(run.getStatus())) {
				String result = conclude(row, run);
				dao.markExamined(row.getSymbol(), result);
				LOGGER.info("AI Discover looked at " + row.getSymbol() + ": " + result);
			} else if ("failed".equals(run.getStatus()) || "partially_completed".equals(run.getStatus())) {
				dao.markExamined(row.getSymbol(), "The debate stopped before it finished");
			} else if (run.getChangedAt() != null && run.getChangedAt().toInstant().isBefore(now.minus(Duration.ofHours(RUN_STALE_HOURS)))) {
				dao.markExamined(row.getSymbol(), "The debate stopped moving");
			}
		}
	}

	// How a finished debate ended, as the text kept with the share. A share is listed only for a BUY with complete evidence and enough confidence, at a known price, while fewer than WANTED are listed.
	private String conclude(WealthDiscoveryStockEntity stock, WealthDiscoveryStockEntity run) {
		String decision = run.getDecision() == null || run.getDecision().isBlank() ? "DATA REQUIRED" : run.getDecision();
		if (!"EVIDENCE_READY".equals(run.getEvidenceGate())) {
			// Not an ending: the share is tried again later. What was missing is kept with it.
			return EVIDENCE_NOT_COMPLETE + (run.getMissing() == null || run.getMissing().isBlank() ? "" : ": " + run.getMissing().replace('_', ' '));
		}
		if (!"BUY".equals(decision)) {
			return "DATA REQUIRED".equals(decision) ? STILL_DATA_REQUIRED : decision;
		}
		int confidence = run.getConfidence() == null ? 0 : run.getConfidence().intValue();
		if (confidence < MIN_CONFIDENCE) {
			return "BUY, confidence " + confidence + " is below " + MIN_CONFIDENCE;
		}
		BigDecimal price = run.getBuyPrice() != null && run.getBuyPrice().signum() > 0 ? run.getBuyPrice() : dao.findLatestPrice(stock.getSymbol());
		if (price == null || price.signum() <= 0) {
			return "BUY, but no price is stored";
		}
		if (dao.countOpenIdeas() >= WANTED) {
			return "BUY, but " + WANTED + " shares are already listed";
		}
		BigDecimal share = run.getAllocationPct() != null && run.getAllocationPct().signum() > 0 ? run.getAllocationPct().min(MAX_ALLOCATION) : DEFAULT_ALLOCATION;
		WealthDiscoveryIdeaEntity idea = new WealthDiscoveryIdeaEntity();
		idea.setSymbol(stock.getSymbol());
		idea.setName(run.getName() == null || run.getName().isBlank() ? (stock.getName() == null ? stock.getSymbol() : stock.getName()) : run.getName());
		idea.setRunId(stock.getRunId());
		idea.setConfidence(confidence);
		idea.setBuyPrice(price.setScale(2, RoundingMode.HALF_UP));
		idea.setAllocationPct(share.setScale(2, RoundingMode.HALF_UP));
		idea.setReason(run.getReason() == null ? "" : run.getReason());
		idea.setRisk(run.getRisk() == null ? "" : run.getRisk());
		return dao.saveIdea(idea, IDEA_DAYS) ? "BUY: listed" : "BUY, already listed";
	}

	// Reads the index list and the newest day's closing prices and 52-week highs and lows, ranks every share and saves the list. Today's files are tried first, then the days before (a holiday, or
	// a day whose files are not out yet, has none). IllegalStateException when NSE cannot be read.
	private int screen() {
		List<WealthDiscoveryStockEntity> stocks = listed(nse.csv(archive + LIST_PATH));
		if (stocks.size() < MIN_LIST_ROWS) {
			throw new IllegalStateException("the index list has only " + stocks.size() + " shares");
		}
		Map<String, BigDecimal> closes = null;
		Map<String, Range> ranges = null;
		LocalDate today = LocalDate.now(clock);
		for (int back = 0; back <= LOOK_BACK_DAYS && closes == null; back++) {
			LocalDate day = today.minusDays(back);
			if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) {
				continue;
			}
			try {
				String stamp = FILE_DAY.format(day);
				Map<String, BigDecimal> prices = closes(nse.csv(archive + String.format(PRICES_PATH, stamp)));
				Map<String, Range> highLow = ranges(nse.csv(archive + String.format(HIGH_LOW_PATH, stamp)));
				if (!prices.isEmpty() && !highLow.isEmpty()) {
					closes = prices;
					ranges = highLow;
				}
			} catch (IllegalStateException e) {
				// that day has no files; the day before is tried
			}
		}
		if (closes == null) {
			throw new IllegalStateException("no price files for the last " + LOOK_BACK_DAYS + " days");
		}
		for (WealthDiscoveryStockEntity stock : stocks) {
			BigDecimal close = closes.get(stock.getSymbol());
			Range range = ranges.get(stock.getSymbol());
			stock.setClosePrice(close);
			stock.setHigh52w(range == null ? null : range.high());
			stock.setLow52w(range == null ? null : range.low());
			stock.setScore(range == null ? null : score(close, range));
		}
		return dao.saveUniverse(stocks);
	}

	// The order the shares are looked at in, nothing more: the debate decides. Where the close stands between the 52-week low (0) and high (100); 20 more when the high came after the low (a
	// rising year); 30 less within 3% of the high, because a share at its peak leaves no room. null when the figures do not allow it.
	static BigDecimal score(BigDecimal close, Range range) {
		if (close == null || range == null || range.high() == null || range.low() == null || close.signum() <= 0 || range.high().compareTo(range.low()) <= 0) {
			return null;
		}
		BigDecimal position = close.subtract(range.low()).multiply(HUNDRED).divide(range.high().subtract(range.low()), 2, RoundingMode.HALF_UP).max(BigDecimal.ZERO).min(HUNDRED);
		if (range.highOn() != null && range.lowOn() != null && range.highOn().isAfter(range.lowOn())) {
			position = position.add(new BigDecimal("20"));
		}
		if (close.compareTo(range.high().multiply(new BigDecimal("0.97"))) >= 0) {
			position = position.subtract(new BigDecimal("30"));
		}
		return position.setScale(2, RoundingMode.HALF_UP);
	}

	// The index list: company name, industry, symbol, series, ISIN. Only ordinary shares (series EQ) with a plain symbol.
	static List<WealthDiscoveryStockEntity> listed(String csv) {
		List<WealthDiscoveryStockEntity> stocks = new ArrayList<>();
		for (String line : csv.lines().toList()) {
			List<String> cells = cells(line);
			if (cells.size() < 5 || !"EQ".equals(cells.get(3)) || !SYMBOL.matcher(cells.get(2)).matches()) {
				continue;
			}
			WealthDiscoveryStockEntity stock = new WealthDiscoveryStockEntity();
			stock.setName(cells.get(0));
			stock.setIndustry(cells.get(1));
			stock.setSymbol(cells.get(2));
			stock.setIsin(cells.get(4).isBlank() ? null : cells.get(4));
			stocks.add(stock);
		}
		return stocks;
	}

	// The day's price file: symbol, series and, ninth, the closing price. Only series EQ.
	static Map<String, BigDecimal> closes(String csv) {
		Map<String, BigDecimal> closes = new HashMap<>();
		for (String line : csv.lines().toList()) {
			List<String> cells = cells(line);
			if (cells.size() < 9 || !"EQ".equals(cells.get(1))) {
				continue;
			}
			BigDecimal close = number(cells.get(8));
			if (close != null && close.signum() > 0) {
				closes.put(cells.get(0), close);
			}
		}
		return closes;
	}

	// The 52-week file: symbol, series, high, its day, low, its day (a few lines of notes come first). Only series EQ.
	static Map<String, Range> ranges(String csv) {
		Map<String, Range> ranges = new HashMap<>();
		for (String line : csv.lines().toList()) {
			List<String> cells = cells(line);
			if (cells.size() < 6 || !"EQ".equals(cells.get(1))) {
				continue;
			}
			BigDecimal high = number(cells.get(2));
			BigDecimal low = number(cells.get(4));
			if (high != null && low != null) {
				ranges.put(cells.get(0), new Range(high, day(cells.get(3)), low, day(cells.get(5))));
			}
		}
		return ranges;
	}

	// One line of a CSV file as trimmed cells; a comma inside double quotes stays in its cell.
	static List<String> cells(String line) {
		List<String> cells = new ArrayList<>();
		StringBuilder cell = new StringBuilder();
		boolean quoted = false;
		for (int i = 0; i < line.length(); i++) {
			char c = line.charAt(i);
			if (c == '"') {
				quoted = !quoted;
			} else if (c == ',' && !quoted) {
				cells.add(cell.toString().trim());
				cell.setLength(0);
			} else {
				cell.append(c);
			}
		}
		cells.add(cell.toString().trim());
		return cells;
	}

	private static BigDecimal number(String text) {
		try {
			return new BigDecimal(text.trim());
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static LocalDate day(String text) {
		try {
			return LocalDate.parse(text.trim(), HIGH_LOW_DAY);
		} catch (DateTimeParseException e) {
			return null;
		}
	}

	private Timestamp dayStart() {
		return Timestamp.from(LocalDate.now(clock).atStartOfDay(clock.getZone()).toInstant());
	}
}
