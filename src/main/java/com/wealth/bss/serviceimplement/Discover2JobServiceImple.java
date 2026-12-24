package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthDiscover2Dao;
import com.wealth.bss.common.model.dao.IfWealthResearchSourceDao;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.common.model.entity.WealthDiscover2StockEntity;
import com.wealth.bss.common.model.entity.WealthResearchSourceEntity;
import com.wealth.bss.config.AiAgentClient.AgentFailure;
import com.wealth.bss.config.Discover2AgentClient;
import com.wealth.bss.config.NseFilingClient;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusCacheService;
import com.wealth.bss.serviceinterface.IfDiscover2FinancialsService;
import com.wealth.bss.serviceinterface.IfDiscover2JobService;
import com.wealth.bss.serviceinterface.IfStockEvidenceService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;

// AI Discover 2: a market-wide scan, new code next to the old AI Discover and sharing none of its tables or logic. A scan (about once a day): (1) the Nifty Total Market list and NSE's day files give every
// share a screening score from figures that exist for all of them (price against its 52-week range, delivery share, turnover); the best 30 that trade enough are shortlisted. (2) Their evidence is collected,
// one share at a time, with the same collector the Stock Advisor uses. (3) Nine research roles look at each, one model call each, and say "not available" where a figure is not stored. (4) The portfolio
// manager ranks the researched shares and returns up to 10, fewer when fewer qualify. The screen only orders the shares; the roles and the ranking decide. Each tick does as much as fits in under a minute.
@Service
public class Discover2JobServiceImple implements IfDiscover2JobService {

	private static final KarthiLogger LOGGER = new KarthiLogger(Discover2JobServiceImple.class);
	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final String ARCHIVE = "https://nsearchives.nseindia.com";
	static final String LIST_PATH = "/content/indices/ind_niftytotalmarket_list.csv";
	static final String HIGH_LOW_PATH = "/content/CM_52_wk_High_low_%s.csv";
	static final String PRICES_PATH = "/products/content/sec_bhavdata_full_%s.csv";
	private static final DateTimeFormatter FILE_DAY = DateTimeFormatter.ofPattern("ddMMuuuu");
	private static final int LOOK_BACK_DAYS = 7;
	private static final int MIN_LIST_ROWS = 50;
	// How many shares are shortlisted, the least turnover (rupees lakh a day) a share must have, and how long a finished scan keeps the next one away.
	static final int SHORTLIST_SIZE = 30;
	static final BigDecimal MIN_TURNOVER_LACS = new BigDecimal("50");
	static final int SCAN_EVERY_HOURS = 20;
	private static final int STALE_SCAN_HOURS = 24;
	private static final int TICK_SECONDS = 45;
	private static final int MAX_ATTEMPTS = 3;
	private static final int TOP = 10;
	// Shares ranked in one call; how much trouble a share may give before it is left out; how long the Stock Advisor gives way to a ranking.
	static final int RANK_GROUP = 6;
	private static final int RANK_TROUBLE_LIMIT = 6;
	static final int RANK_PRIORITY_MINUTES = 45;
	private static final int PAUSE_MINUTES = 60;
	private static final int MAX_PAUSE_MINUTES = 720;

	private final IfWealthDiscover2Dao dao;
	private final NseFilingClient nse;
	private final IfStockEvidenceService evidence;
	private final IfDiscover2FinancialsService financials;
	private final IfWealthResearchSourceDao sourceDao;
	private final IfWealthConnectionDao connectionDao;
	private final SettingsCipher cipher;
	private final Discover2AgentClient agent;
	private final IfNexusCacheService nexusCache;
	private final String serviceKey;
	private final Clock clock;
	private final Executor worker;
	private final String archive;
	private final AtomicBoolean running = new AtomicBoolean(false);
	// Kept in memory: a restart ends the wait and the next tick simply tries again.
	private volatile Instant pausedUntil = Instant.EPOCH;
	private volatile int refusals;
	// The ranking under way (worker thread only); a restart starts it again from the first group.
	private String rankScanId;
	private final Map<String, ObjectNode> rankEntries = new LinkedHashMap<>();
	private final Set<String> rankHandled = new HashSet<>();
	private final Map<String, Integer> rankTrouble = new HashMap<>();
	private int rankLeftOut;
	private volatile Instant rankingSince;

	@Autowired
	public Discover2JobServiceImple(IfWealthDiscover2Dao dao, NseFilingClient nse, IfStockEvidenceService evidence, IfDiscover2FinancialsService financials, IfWealthResearchSourceDao sourceDao, IfWealthConnectionDao connectionDao,
			SettingsCipher cipher, Discover2AgentClient agent, IfNexusCacheService nexusCache, @Value("${WEALTH_SERVICE_KEY:}") String serviceKey) {
		this(dao, nse, evidence, financials, sourceDao, connectionDao, cipher, agent, nexusCache, serviceKey, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)), ARCHIVE, Executors.newSingleThreadExecutor(runnable -> {
			Thread thread = new Thread(runnable, "discover2");
			thread.setDaemon(true);
			return thread;
		}));
	}

	Discover2JobServiceImple(IfWealthDiscover2Dao dao, NseFilingClient nse, IfStockEvidenceService evidence, IfDiscover2FinancialsService financials, IfWealthResearchSourceDao sourceDao, IfWealthConnectionDao connectionDao, SettingsCipher cipher,
			Discover2AgentClient agent, IfNexusCacheService nexusCache, String serviceKey, Clock clock, String archive, Executor worker) {
		this.dao = dao;
		this.nse = nse;
		this.evidence = evidence;
		this.financials = financials;
		this.sourceDao = sourceDao;
		this.connectionDao = connectionDao;
		this.cipher = cipher;
		this.agent = agent;
		this.nexusCache = nexusCache;
		this.serviceKey = serviceKey == null ? "" : serviceKey;
		this.clock = clock;
		this.archive = archive;
		this.worker = worker;
	}

	@Override
	public int runDue(String presentedKey) {
		if (serviceKey.isEmpty() || presentedKey == null || !MessageDigest.isEqual(serviceKey.getBytes(StandardCharsets.UTF_8), presentedKey.getBytes(StandardCharsets.UTF_8))) {
			throw new KarthiException(BaseError.SERVICE_KEY_REJECTED);
		}
		if (Instant.now(clock).isBefore(pausedUntil) || !nexusCache.tryLock(WealthServiceConstants.DISCOVER2_LOCK, Duration.ofSeconds(TICK_SECONDS))) {
			return 0;
		}
		worker.execute(this::runRound);
		return 1;
	}

	void runRound() {
		if (!running.compareAndSet(false, true)) {
			return;
		}
		try {
			long end = System.currentTimeMillis() + TICK_SECONDS * 1000L;
			boolean progressed;
			do {
				progressed = step();
			} while (progressed && System.currentTimeMillis() < end);
		} catch (RuntimeException e) {
			LOGGER.warn("AI Discover 2 stopped a round (" + e.getClass().getSimpleName() + ")");
		} finally {
			running.set(false);
		}
	}

	// One piece of work. true when something was done and the next piece may follow at once; false when the scan waits (nothing due, a pause, or something missing).
	boolean step() {
		if (Instant.now(clock).isBefore(pausedUntil)) {
			return false;
		}
		Optional<String[]> connection = agentConnection();
		if (connection.isEmpty()) {
			return false;
		}
		Map<String, Object> open = dao.findOpenScan();
		if (open == null) {
			Map<String, Object> latest = dao.findLatestScan();
			if (latest != null && latest.get("STARTED_AT") instanceof Timestamp started && started.toInstant().isAfter(Instant.now(clock).minus(Duration.ofHours(SCAN_EVERY_HOURS)))) {
				return false;
			}
			return startScan();
		}
		String scanId = String.valueOf(open.get("ID"));
		if (open.get("STARTED_AT") instanceof Timestamp started && started.toInstant().isBefore(Instant.now(clock).minus(Duration.ofHours(STALE_SCAN_HOURS)))) {
			dao.finishScan(scanId, "failed", "The scan did not finish in a day and was closed.", "[]");
			rankingSince = null;
			return false;
		}
		return switch (String.valueOf(open.get("STATUS"))) {
		case "collecting" -> collectStep(scanId);
		case "researching" -> researchStep(scanId, connection.get());
		case "ranking" -> rankStep(scanId, connection.get());
		default -> false;
		};
	}

	// ---- 1. screen

	private boolean startScan() {
		List<WealthDiscover2StockEntity> stocks;
		try {
			stocks = screen();
		} catch (IllegalStateException e) {
			LOGGER.warn("AI Discover 2 could not read the list and price files: " + e.getMessage());
			pause(PAUSE_MINUTES);
			return false;
		}
		refusals = 0;
		dao.saveStocks(stocks);
		dao.startScan(shortlistSize(), MIN_TURNOVER_LACS);
		Map<String, Integer> counts = dao.countByStatus();
		int shortlisted = counts.getOrDefault("shortlisted", 0) + counts.getOrDefault("collected", 0);
		String scanId = dao.insertScan(stocks.size(), shortlisted, "Collecting the evidence of the shortlist.");
		LOGGER.info("AI Discover 2 started scan " + scanId + ": " + stocks.size() + " shares screened, " + shortlisted + " shortlisted");
		return true;
	}

	// The shortlist size saved on the Environment screen, kept within 5 to 100; 30 when none is saved.
	int shortlistSize() {
		Integer saved = dao.findSetting(WealthServiceConstants.DISCOVER2_SHORTLIST_KEY);
		if (saved == null) {
			return SHORTLIST_SIZE;
		}
		return Math.max(WealthServiceConstants.DISCOVER2_SHORTLIST_MIN, Math.min(WealthServiceConstants.DISCOVER2_SHORTLIST_MAX, saved));
	}

	// The Nifty Total Market list with the newest day's closing price, turnover, delivery share and 52-week range (today's files, else the days before; a holiday has none).
	List<WealthDiscover2StockEntity> screen() {
		List<WealthDiscover2StockEntity> stocks = listed(nse.csv(archive + LIST_PATH));
		if (stocks.size() < MIN_LIST_ROWS) {
			throw new IllegalStateException("the list has only " + stocks.size() + " shares");
		}
		Map<String, BigDecimal[]> days = null;
		Map<String, BigDecimal[]> ranges = null;
		LocalDate tradedOn = null;
		LocalDate today = LocalDate.now(clock);
		for (int back = 0; back <= LOOK_BACK_DAYS && days == null; back++) {
			LocalDate day = today.minusDays(back);
			if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) {
				continue;
			}
			try {
				String stamp = FILE_DAY.format(day);
				Map<String, BigDecimal[]> prices = dayFigures(nse.csv(archive + String.format(PRICES_PATH, stamp)));
				Map<String, BigDecimal[]> highLow = highLow(nse.csv(archive + String.format(HIGH_LOW_PATH, stamp)));
				if (!prices.isEmpty() && !highLow.isEmpty()) {
					days = prices;
					ranges = highLow;
					tradedOn = day;
				}
			} catch (IllegalStateException e) {
				// that day has no files; the day before is tried
			}
		}
		if (days == null) {
			throw new IllegalStateException("no price files for the last " + LOOK_BACK_DAYS + " days");
		}
		for (WealthDiscover2StockEntity stock : stocks) {
			BigDecimal[] day = days.get(stock.getSymbol());
			BigDecimal[] range = ranges.get(stock.getSymbol());
			if (day != null) {
				stock.setClosePrice(day[0]);
				stock.setTurnoverLacs(day[1]);
				stock.setDeliveryPct(day[2]);
				stock.setTradedOn(Date.valueOf(tradedOn));
			}
			if (range != null) {
				stock.setHigh52w(range[0]);
				stock.setLow52w(range[1]);
			}
			stock.setScreenScore(day == null ? null : score(day[0], range == null ? null : range[0], range == null ? null : range[1], day[1], day[2]));
		}
		return stocks;
	}

	// Only the order the shares are looked at in. Up to 40 for where the close stands in the 52-week range (best between a third and nine tenths: not broken down, not at its peak), up to 35 for the share of
	// the day's volume that was taken for delivery (80% or more is full marks), up to 25 for turnover (rupees lakh; 5,000 or more is full marks). null when there is no price.
	static BigDecimal score(BigDecimal close, BigDecimal high, BigDecimal low, BigDecimal turnoverLacs, BigDecimal deliveryPct) {
		if (close == null || close.signum() <= 0) {
			return null;
		}
		double points = 0;
		if (high != null && low != null && high.compareTo(low) > 0) {
			double position = close.subtract(low).doubleValue() / high.subtract(low).doubleValue();
			position = Math.max(0, Math.min(1, position));
			points += position < 1.0 / 3 ? 40 * position * 3 * 0.5 : position <= 0.9 ? 40 : 40 * (1 - (position - 0.9) / 0.1 * 0.6);
		}
		if (deliveryPct != null) {
			points += 35 * Math.min(deliveryPct.doubleValue(), 80) / 80;
		}
		if (turnoverLacs != null && turnoverLacs.signum() > 0) {
			points += 25 * Math.min(1, Math.log10(turnoverLacs.doubleValue()) / Math.log10(5000));
		}
		return BigDecimal.valueOf(points).setScale(2, RoundingMode.HALF_UP);
	}

	// The list file: company name, industry, symbol, series, ISIN. Only ordinary shares (series EQ) with a plain symbol.
	static List<WealthDiscover2StockEntity> listed(String csv) {
		List<WealthDiscover2StockEntity> stocks = new ArrayList<>();
		for (String line : csv.lines().toList()) {
			List<String> cells = cells(line);
			if (cells.size() < 5 || !"EQ".equals(cells.get(3)) || !cells.get(2).matches("^[A-Z0-9&-]{1,30}$")) {
				continue;
			}
			WealthDiscover2StockEntity stock = new WealthDiscover2StockEntity();
			stock.setName(cells.get(0));
			stock.setIndustry(cells.get(1));
			stock.setSymbol(cells.get(2));
			stock.setIsin(cells.get(4).isBlank() ? null : cells.get(4));
			stocks.add(stock);
		}
		return stocks;
	}

	// The day file: symbol, series, ..., close (9th cell), ..., turnover in lakh (12th), ..., delivery share (15th). Only series EQ. {close, turnover, delivery} per symbol; a dash is no figure.
	static Map<String, BigDecimal[]> dayFigures(String csv) {
		Map<String, BigDecimal[]> figures = new HashMap<>();
		for (String line : csv.lines().toList()) {
			List<String> cells = cells(line);
			if (cells.size() < 12 || !"EQ".equals(cells.get(1))) {
				continue;
			}
			BigDecimal close = number(cells.get(8));
			if (close != null && close.signum() > 0) {
				figures.put(cells.get(0), new BigDecimal[] { close, number(cells.get(11)), cells.size() > 14 ? number(cells.get(14)) : null });
			}
		}
		return figures;
	}

	// The 52-week file: symbol, series, high, its day, low, its day (a few lines of notes come first). Only series EQ. {high, low} per symbol.
	static Map<String, BigDecimal[]> highLow(String csv) {
		Map<String, BigDecimal[]> ranges = new HashMap<>();
		for (String line : csv.lines().toList()) {
			List<String> cells = cells(line);
			if (cells.size() < 6 || !"EQ".equals(cells.get(1))) {
				continue;
			}
			BigDecimal high = number(cells.get(2));
			BigDecimal low = number(cells.get(4));
			if (high != null && low != null) {
				ranges.put(cells.get(0), new BigDecimal[] { high, low });
			}
		}
		return ranges;
	}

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

	// ---- 2. collect

	private boolean collectStep(String scanId) {
		WealthDiscover2StockEntity next = dao.findNextToCollect();
		if (next == null) {
			dao.setScanStatus(scanId, "researching", "The nine research roles are looking at the shortlist.");
			return true;
		}
		String owner = angelOneOwner();
		if (owner == null) {
			LOGGER.warn("AI Discover 2 cannot collect evidence: no admin owns the Angel One connection");
			pause(PAUSE_MINUTES);
			return false;
		}
		String symbol = next.getSymbol();
		dao.ensureInstrument(symbol, next.getName() == null || next.getName().isBlank() ? symbol : next.getName(), next.getIsin());
		String result;
		try {
			result = evidence.collectOne(owner, symbol);
		} catch (RuntimeException e) {
			LOGGER.warn("AI Discover 2 could not collect " + symbol + " (" + e.getClass().getSimpleName() + ")");
			return failedCollect(next, "The evidence could not be collected.");
		}
		if (result.startsWith("statement refused")) {
			// NSE is refusing: the share stays for later and the scan waits, longer for each refusal in a row.
			pause((int) Math.min((long) PAUSE_MINUTES << Math.min(refusals++, 8), MAX_PAUSE_MINUTES));
			LOGGER.warn("AI Discover 2 waits: NSE refused to give the filings of " + symbol);
			return false;
		}
		if (result.startsWith("not a stored share") || result.contains("statement failed")) {
			return failedCollect(next, "The evidence could not be collected (" + result + ").");
		}
		// The filed results of the last years (growth, margins, return on equity, P/E): what the roles need and the newest statement alone cannot give.
		String history;
		try {
			history = financials.collect(symbol, next.getClosePrice());
		} catch (NseFilingClient.Unavailable e) {
			pause((int) Math.min((long) PAUSE_MINUTES << Math.min(refusals++, 8), MAX_PAUSE_MINUTES));
			LOGGER.warn("AI Discover 2 waits: NSE refused to give the filing history of " + symbol);
			return false;
		} catch (RuntimeException e) {
			LOGGER.warn("AI Discover 2 could not read the filing history of " + symbol + " (" + e.getClass().getSimpleName() + ")");
			history = "history failed";
		}
		refusals = 0;
		String note = result + "; " + history;
		dao.markCollected(symbol, note.length() > 240 ? note.substring(0, 240) : note);
		return true;
	}

	private boolean failedCollect(WealthDiscover2StockEntity share, String note) {
		if (share.getAttempts() + 1 >= MAX_ATTEMPTS) {
			dao.setStatus(share.getSymbol(), "unavailable", note);
		} else {
			dao.bumpAttempts(share.getSymbol(), note);
		}
		return true;
	}

	// ---- 3. research

	private boolean researchStep(String scanId, String[] connection) {
		WealthDiscover2StockEntity next = dao.findNextToResearch();
		if (next == null) {
			dao.setScanStatus(scanId, "ranking", "The portfolio manager is ranking the researched shares.");
			return true;
		}
		ObjectNode notes = parseObject(next.getNotes());
		String role = null;
		for (String key : Discover2Roles.LABELS.keySet()) {
			if (!notes.has(key)) {
				role = key;
				break;
			}
		}
		if (role == null) {
			dao.markResearched(next.getSymbol());
			return true;
		}
		List<WealthResearchSourceEntity> sources = sourceDao.findPackSources(next.getSymbol());
		ObjectNode request = MAPPER.createObjectNode();
		request.put("role", role);
		request.put("ticker", next.getSymbol());
		request.put("name", next.getName() == null ? next.getSymbol() : next.getName());
		request.put("sector", next.getIndustry() == null ? "" : next.getIndustry());
		request.set("screen", screenFigures(next));
		request.set("sources", sourcesJson(sources));
		JsonNode answer;
		try {
			answer = agent.role(connection[0], connection[1], request);
		} catch (AgentFailure failure) {
			return failedAgent(failure, next, role);
		}
		ObjectNode note = MAPPER.createObjectNode();
		note.put("available", answer.path("available").asBoolean(false));
		note.put("score", answer.path("score").asInt(0));
		note.put("finding", answer.path("finding").asText(""));
		note.put("concern", answer.path("concern").asText(""));
		note.set("evidenceIds", answer.path("evidenceIds").isArray() ? answer.path("evidenceIds") : MAPPER.createArrayNode());
		note.put("model", answer.path("model").asText(""));
		dao.putNote(next.getSymbol(), role, note.toString());
		return true;
	}

	// A refusal of the agent: busy waits as long as it asked; a wrong key or an agent that is off waits an hour; an unreadable answer is tried again, and after three tries the role is left as not available.
	private boolean failedAgent(AgentFailure failure, WealthDiscover2StockEntity share, String role) {
		String code = failure.getCode();
		if ("BAD_ANSWER".equals(code) || "BAD_REQUEST".equals(code)) {
			if (share.getAttempts() + 1 >= MAX_ATTEMPTS) {
				ObjectNode note = MAPPER.createObjectNode();
				note.put("available", false);
				note.put("score", 0);
				note.put("finding", "Not available: the AI could not give a readable answer for this role.");
				note.put("concern", "");
				note.set("evidenceIds", MAPPER.createArrayNode());
				note.put("model", "");
				dao.putNote(share.getSymbol(), role, note.toString());
			} else {
				dao.bumpAttempts(share.getSymbol(), "The AI gave an unreadable answer for " + role + ".");
			}
			return true;
		}
		long wait = "AI_DEFERRED".equals(code) || "AI_GATEWAY_ERROR".equals(code) || "AI_UNREACHABLE".equals(code) ? Math.max(30_000L, failure.getRetryAfterMillis()) : (long) PAUSE_MINUTES * 60_000L;
		pausedUntil = Instant.now(clock).plusMillis(Math.min(wait, (long) PAUSE_MINUTES * 60_000L));
		LOGGER.warn("AI Discover 2 waits: the AI agent answered " + code);
		return false;
	}

	private ObjectNode screenFigures(WealthDiscover2StockEntity s) {
		ObjectNode screen = MAPPER.createObjectNode();
		put(screen, "close", s.getClosePrice());
		put(screen, "high52w", s.getHigh52w());
		put(screen, "low52w", s.getLow52w());
		if (s.getClosePrice() != null && s.getHigh52w() != null && s.getHigh52w().signum() > 0) {
			screen.put("pctFromHigh", s.getClosePrice().divide(s.getHigh52w(), 6, RoundingMode.HALF_UP).subtract(BigDecimal.ONE).multiply(new BigDecimal("100")).setScale(2, RoundingMode.HALF_UP));
		}
		put(screen, "turnoverLacs", s.getTurnoverLacs());
		put(screen, "deliveryPct", s.getDeliveryPct());
		if (s.getTradedOn() != null) {
			screen.put("tradedOn", s.getTradedOn().toString());
		}
		return screen;
	}

	private static void put(ObjectNode node, String key, BigDecimal value) {
		if (value != null) {
			node.put(key, value);
		}
	}

	private ArrayNode sourcesJson(List<WealthResearchSourceEntity> sources) {
		ArrayNode out = MAPPER.createArrayNode();
		for (WealthResearchSourceEntity row : sources) {
			ObjectNode node = MAPPER.createObjectNode();
			node.put("id", row.getId());
			node.put("type", row.getSourceType());
			node.put("title", row.getTitle() == null ? "" : row.getTitle());
			node.put("publisher", row.getPublisher() == null ? "" : row.getPublisher());
			node.put("publishedAt", row.getPublishedAt() == null ? null : row.getPublishedAt().toInstant().toString());
			node.put("excerpt", row.getExcerpt() == null ? "" : (row.getExcerpt().length() > 600 ? row.getExcerpt().substring(0, 600) : row.getExcerpt()));
			node.set("evidence", parseObject(row.getEvidence()));
			node.put("status", row.getVerificationStatus() == null ? "" : row.getVerificationStatus());
			out.add(node);
			if (out.size() >= 50) {
				break;
			}
		}
		return out;
	}

	// ---- 4. rank

	// One small group of shares per call, so a refusal by the shared free AI costs one group and not the whole ranking. Finished groups are kept until all are done, then the best scores make the list.
	private boolean rankStep(String scanId, String[] connection) {
		List<WealthDiscover2StockEntity> researched = dao.findByStatus("researched");
		if (researched.isEmpty()) {
			dao.finishScan(scanId, "done", "No share was researched this time, so nothing is listed.", "[]");
			return true;
		}
		if (!scanId.equals(rankScanId)) {
			rankScanId = scanId;
			rankEntries.clear();
			rankHandled.clear();
			rankTrouble.clear();
			rankLeftOut = 0;
			rankingSince = Instant.now(clock);
		}
		List<WealthDiscover2StockEntity> group = nextRankGroup(researched);
		if (!group.isEmpty()) {
			ObjectNode request = MAPPER.createObjectNode();
			request.put("top", Math.min(TOP, group.size()));
			request.set("candidates", candidates(group));
			JsonNode answer;
			try {
				answer = agent.rank(connection[0], connection[1], request);
			} catch (AgentFailure failure) {
				return failedRank(failure, group);
			}
			Map<String, WealthDiscover2StockEntity> bySymbol = new HashMap<>();
			group.forEach(s -> bySymbol.put(s.getSymbol(), s));
			for (JsonNode item : answer.path("ranked")) {
				WealthDiscover2StockEntity s = bySymbol.get(item.path("ticker").asText(""));
				if (s != null) {
					rankEntries.put(s.getSymbol(), rankedEntry(item, s));
				}
			}
			group.forEach(s -> rankHandled.add(s.getSymbol()));
			dao.setScanStatus(scanId, "ranking", "The portfolio manager has gone through " + rankHandled.size() + " of " + researched.size() + " researched shares.");
			if (!nextRankGroup(researched).isEmpty()) {
				return true;
			}
		}
		finishRanking(scanId, researched.size());
		return true;
	}

	// The next shares to rank: the ones with the least trouble so far, so a group that keeps failing never holds up the others. Empty when every share is handled.
	private List<WealthDiscover2StockEntity> nextRankGroup(List<WealthDiscover2StockEntity> researched) {
		return researched.stream().filter(s -> !rankHandled.contains(s.getSymbol())).sorted(Comparator.comparingInt(s -> rankTrouble.getOrDefault(s.getSymbol(), 0))).limit(RANK_GROUP).toList();
	}

	private ArrayNode candidates(List<WealthDiscover2StockEntity> group) {
		ArrayNode candidates = MAPPER.createArrayNode();
		for (WealthDiscover2StockEntity s : group) {
			ObjectNode c = MAPPER.createObjectNode();
			c.put("ticker", s.getSymbol());
			c.put("name", s.getName() == null ? s.getSymbol() : s.getName());
			c.put("sector", s.getIndustry() == null ? "" : s.getIndustry());
			c.set("screen", screenFigures(s));
			c.set("notes", parseObject(s.getNotes()));
			candidates.add(c);
		}
		return candidates;
	}

	private ObjectNode rankedEntry(JsonNode item, WealthDiscover2StockEntity s) {
		ObjectNode out = ((ObjectNode) item).deepCopy();
		out.put("name", s.getName() == null ? s.getSymbol() : s.getName());
		out.put("sector", s.getIndustry() == null ? "" : s.getIndustry());
		if (s.getClosePrice() != null) {
			out.put("price", s.getClosePrice());
		}
		out.set("notes", parseObject(s.getNotes()));
		return out;
	}

	// Busy only waits. An unreadable answer (3 times) or a call that runs out of time (6 times) leaves the group's shares out; the scan's note says how many.
	private boolean failedRank(AgentFailure failure, List<WealthDiscover2StockEntity> group) {
		String code = failure.getCode();
		boolean unreadable = "BAD_ANSWER".equals(code) || "BAD_REQUEST".equals(code);
		if (unreadable || "AI_UNREACHABLE".equals(code)) {
			for (WealthDiscover2StockEntity s : group) {
				if (rankTrouble.merge(s.getSymbol(), unreadable ? 2 : 1, Integer::sum) >= RANK_TROUBLE_LIMIT) {
					rankHandled.add(s.getSymbol());
					rankLeftOut++;
				}
			}
		}
		pausedUntil = Instant.now(clock).plusMillis(Math.min(Math.max(30_000L, failure.getRetryAfterMillis()), (long) PAUSE_MINUTES * 60_000L));
		LOGGER.warn("AI Discover 2 waits: the AI agent answered " + code + " to the ranking");
		return false;
	}

	private void finishRanking(String scanId, int researched) {
		rankingSince = null;
		rankScanId = null;
		if (rankLeftOut >= researched) {
			dao.finishScan(scanId, "failed", "The portfolio manager's answer could not be read.", "[]");
			return;
		}
		ArrayNode top = MAPPER.createArrayNode();
		rankEntries.values().stream().sorted(Comparator.comparingDouble((ObjectNode e) -> e.path("score").asDouble(0)).reversed()).limit(TOP).forEach(e -> {
			e.put("rank", top.size() + 1);
			top.add(e);
		});
		String note = (top.isEmpty() ? "No share qualified this time; fewer than 10 is normal." : top.size() + " shares ranked from " + researched + " researched.")
				+ (rankLeftOut > 0 ? " " + rankLeftOut + " could not be ranked: the AI gave no usable answer for them." : "");
		dao.finishScan(scanId, "done", note, top.toString());
		LOGGER.info("AI Discover 2 finished scan " + scanId + ": " + note);
	}

	@Override
	public boolean needsTheAi() {
		Instant since = rankingSince;
		return since != null && Instant.now(clock).isBefore(since.plus(Duration.ofMinutes(RANK_PRIORITY_MINUTES)));
	}

	// ---- helpers

	private void pause(int minutes) {
		pausedUntil = Instant.now(clock).plus(Duration.ofMinutes(Math.min(minutes, MAX_PAUSE_MINUTES)));
	}

	static ObjectNode parseObject(String json) {
		if (json == null || json.isBlank()) {
			return MAPPER.createObjectNode();
		}
		try {
			JsonNode node = MAPPER.readTree(json);
			return node != null && node.isObject() ? (ObjectNode) node : MAPPER.createObjectNode();
		} catch (JsonProcessingException e) {
			return MAPPER.createObjectNode();
		}
	}

	// {address, secret} of the ai-agent connection when it is on and has a key.
	private Optional<String[]> agentConnection() {
		return connectionDao.findAll().stream().filter(row -> WealthServiceConstants.AI_AGENT_PROVIDER.equals(row.getProvider()) && row.isEnabled() && row.getCredentialEnc() != null)
				.findFirst().map((WealthConnectionEntity row) -> new String[] { row.getBaseUrl(), cipher.decrypt(row.getCredentialEnc()) });
	}

	private String angelOneOwner() {
		return connectionDao.findAll().stream().filter(row -> WealthServiceConstants.BROKER_ANGEL_ONE.equals(row.getProvider())).map(WealthConnectionEntity::getOwnerUserId)
				.filter(id -> id != null && !id.isBlank()).findFirst().orElse(null);
	}
}
