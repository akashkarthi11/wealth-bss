package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wealth.bss.common.model.dao.IfWealthInvestmentDao;
import com.wealth.bss.common.model.dao.IfWealthResearchSourceDao;
import com.wealth.bss.common.model.entity.WealthAnnouncementSummaryEntity;
import com.wealth.bss.common.model.entity.WealthDailyCloseEntity;
import com.wealth.bss.common.model.entity.WealthInstrumentEntity;
import com.wealth.bss.common.model.entity.WealthResearchSourceEntity;
import com.wealth.bss.config.FilingImportance;
import com.wealth.bss.config.FilingText;
import com.wealth.bss.config.NseFilingClient;
import com.wealth.bss.config.NseFilingClient.Announcement;
import com.wealth.bss.config.NseFilingClient.BoardMeeting;
import com.wealth.bss.config.NseFilingClient.Filing;
import com.wealth.bss.config.NseFilingClient.Holding;
import com.wealth.bss.config.NseXbrlParser;
import com.wealth.bss.config.ShareChanges;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.bss.serviceinterface.IfStockAdvisorPackService;
import com.wealth.bss.serviceinterface.IfStockEvidenceService;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.advisor.EvidenceDto;
import com.wealth.common.model.dto.advisor.EvidenceRunDto;
import com.wealth.common.model.dto.advisor.EvidenceStatementDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class StockEvidenceServiceImple implements IfStockEvidenceService {

	private static final KarthiLogger LOGGER = new KarthiLogger(StockEvidenceServiceImple.class);
	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final String STATUS_STORED = "stored";
	private static final String SEGMENTS_MARK = "#segments";
	private static final java.util.regex.Pattern AMOUNT = java.util.regex.Pattern.compile("(?i)(?<![a-z])(?:rs[.]?|inr|₹)[ ]?[0-9][0-9,]*(?:[.][0-9]+)?(?:[ ]?(?:crore|crores|cr|lakh|lakhs|million|billion|mn|bn))?");
	private static final String STATUS_NONE = "none";
	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
	// Routine filings an agent gains nothing from; matched against the NSE category, lower case.
	private static final List<String> ROUTINE = List.of("trading window", "newspaper publication", "loss of share certificate", "duplicate share certificate", "certificate under sebi (depositories",
			"takeover regulations", "reg. 74");
	// NSE files many items under a bare "Updates"; those are kept only when the text names something that moves a stock.
	private static final List<String> VAGUE = List.of("updates", "general updates");
	private static final List<String> MATERIAL = List.of("result", "dividend", "acquisition", "order", "rating", "board meeting", "merger", "demerger", "buyback", "fund raising", "default", "fraud",
			"penalty", "agreement", "capacity", "expansion", "bonus", "split", "outcome");
	private static final List<String> NEWS = List.of("press release", "analysts/institutional investor meet");

	private final IfRequestContextService requestContextService;
	private final IfWealthInvestmentDao investmentDao;
	private final IfWealthResearchSourceDao sourceDao;
	private final NseFilingClient nse;
	private final IfStockAdvisorPackService packService;
	private final Executor worker;
	private final long pauseMillis;
	// collectOne waits this many times the pause between its NSE calls (2 seconds with the deployed half second)
	private static final int ONE_SHARE_PAUSE_FACTOR = 4;
	// Where the collection is (one for everyone). Kept in memory: after a restart it shows nothing running.
	private final AtomicReference<EvidenceRunDto> progress = new AtomicReference<>();

	@Autowired
	public StockEvidenceServiceImple(IfRequestContextService requestContextService, IfWealthInvestmentDao investmentDao, IfWealthResearchSourceDao sourceDao, NseFilingClient nse,
			IfStockAdvisorPackService packService) {
		this(requestContextService, investmentDao, sourceDao, nse, packService, WealthServiceConstants.EVIDENCE_PAUSE_MILLIS, Executors.newSingleThreadExecutor(runnable -> {
			Thread thread = new Thread(runnable, "stock-evidence");
			thread.setDaemon(true);
			return thread;
		}));
	}

	StockEvidenceServiceImple(IfRequestContextService requestContextService, IfWealthInvestmentDao investmentDao, IfWealthResearchSourceDao sourceDao, NseFilingClient nse,
			IfStockAdvisorPackService packService, long pauseMillis, Executor worker) {
		this.requestContextService = requestContextService;
		this.investmentDao = investmentDao;
		this.sourceDao = sourceDao;
		this.nse = nse;
		this.packService = packService;
		this.pauseMillis = pauseMillis;
		this.worker = worker;
	}

	@Override
	public EvidenceRunDto collect() {
		requestContextService.requireAdmin();
		return begin(RequestHeaderUtil.getUserId());
	}

	@Override
	public EvidenceRunDto collectAs(String userId) {
		return begin(userId);
	}

	// The same steps a collection takes for one stock, for one share only; each step is on its own, so a failed one does not stop the others.
	@Override
	public String collectOne(String userId, String symbol) {
		String instrumentId = investmentDao.findInstrumentId(WealthServiceConstants.INSTRUMENT_CLASS_INDIAN_EQUITY, symbol);
		if (instrumentId == null) {
			return "not a stored share";
		}
		WealthInstrumentEntity instrument = new WealthInstrumentEntity();
		instrument.setId(instrumentId);
		instrument.setSymbol(symbol);
		String previous = RequestHeaderUtil.getUserId();
		RequestHeaderUtil.setUserId(userId);
		try {
			String statement = one(symbol);
			if ("refused".equals(statement)) {
				// NSE is refusing: the other filings are not asked for, so a refusal is not answered with three more requests.
				LOGGER.info("Stock evidence for one share: NSE refused, nothing else was asked for");
				return "statement refused";
			}
			// the four NSE calls of one share are spaced out, further apart than the stocks of a collection
			pause(pauseMillis * ONE_SHARE_PAUSE_FACTOR);
			int held = holding(symbol);
			pause(pauseMillis * ONE_SHARE_PAUSE_FACTOR);
			int meeting = meetings(symbol);
			pause(pauseMillis * ONE_SHARE_PAUSE_FACTOR);
			int news = announce(symbol);
			int read = news < 0 ? 0 : readFilings(symbol, WealthServiceConstants.FILINGS_READ_ONE_SHARE, pauseMillis * ONE_SHARE_PAUSE_FACTOR);
			boolean technicals = technical(instrument);
			String note = "statement " + statement + (held < 0 ? ", shareholding failed" : "") + (meeting < 0 ? ", board meetings failed" : "") + (news < 0 ? ", announcements failed" : ", " + news + " announcements") + (read > 0 ? ", " + read + " filings read" : "")
					+ (technicals ? ", technical figures stored" : ", no technical figures");
			LOGGER.info("Stock evidence for one share: " + note);
			return note;
		} finally {
			RequestHeaderUtil.setUserId(previous);
		}
	}

	@Override
	public EvidenceRunDto progress() {
		EvidenceRunDto known = progress.get();
		return known != null ? known : new EvidenceRunDto();
	}

	private EvidenceRunDto begin(String userId) {
		EvidenceRunDto starting = new EvidenceRunDto();
		starting.setRunning(true);
		boolean[] begun = { false };
		progress.updateAndGet(old -> {
			if (old != null && old.isRunning()) {
				return old;
			}
			begun[0] = true;
			return starting;
		});
		if (begun[0]) {
			worker.execute(() -> run(userId));
		}
		return progress.get();
	}

	@Override
	public EvidenceRunDto status() {
		requestContextService.requireAdmin();
		EvidenceRunDto known = progress.get();
		return known != null ? known : new EvidenceRunDto();
	}

	@Override
	public EvidenceDto list() {
		requestContextService.requireAdmin();
		Map<String, WealthResearchSourceEntity> latest = new HashMap<>();
		for (WealthResearchSourceEntity source : sourceDao.findLatestStatements()) {
			latest.put(source.getTicker(), source);
		}
		Map<String, WealthAnnouncementSummaryEntity> announcements = new HashMap<>();
		for (WealthAnnouncementSummaryEntity summary : sourceDao.findAnnouncementSummaries()) {
			announcements.put(summary.getTicker(), summary);
		}
		Map<String, WealthResearchSourceEntity> technicals = new HashMap<>();
		for (WealthResearchSourceEntity source : sourceDao.findLatestTechnicals()) {
			technicals.put(source.getTicker(), source);
		}
		List<EvidenceStatementDto> rows = new ArrayList<>();
		for (WealthInstrumentEntity instrument : investmentDao.findHeldInstruments()) {
			EvidenceStatementDto row = row(instrument.getSymbol(), latest.get(instrument.getSymbol()));
			WealthAnnouncementSummaryEntity news = announcements.get(instrument.getSymbol());
			if (news != null) {
				row.setAnnouncements(news.getTotal());
				row.setNewestAnnouncementAt(news.getNewestAt());
				row.setNewestAnnouncementCategory(news.getNewestCategory());
			}
			technicalFigures(row, technicals.get(instrument.getSymbol()));
			gate(row, instrument);
			rows.add(row);
		}
		EvidenceDto result = new EvidenceDto();
		result.setRun(status());
		result.setStatements(rows);
		return result;
	}

	private static EvidenceStatementDto row(String symbol, WealthResearchSourceEntity source) {
		EvidenceStatementDto dto = new EvidenceStatementDto();
		dto.setSymbol(symbol);
		if (source == null) {
			dto.setStatus(STATUS_NONE);
			return dto;
		}
		dto.setStatus(STATUS_STORED);
		dto.setFiledAt(source.getPublishedAt());
		try {
			JsonNode evidence = MAPPER.readTree(source.getEvidence() == null ? "{}" : source.getEvidence());
			dto.setCompany(evidence.path("company").asText(null));
			dto.setPeriod(evidence.path("reporting_period").asText(null));
			dto.setConsolidated(evidence.path("consolidated").asText(null));
			JsonNode figures = evidence.path("figures");
			dto.setRevenue(figure(figures, "revenue"));
			dto.setNetProfit(figure(figures, "net_profit"));
			dto.setEps(figure(figures, "eps"));
			dto.setTotalAssets(figure(figures, "total_assets"));
			dto.setTotalEquity(figure(figures, "total_equity"));
		} catch (Exception e) {
			LOGGER.warn("A stored statement's evidence could not be read (" + e.getClass().getSimpleName() + ")");
		}
		return dto;
	}

	// The decision gate of the stock as the Stock Advisor would see it now: EVIDENCE_READY or DATA_REQUIRED with the missing evidence types. A pack that cannot be built leaves it empty.
	@SuppressWarnings("unchecked")
	private void gate(EvidenceStatementDto dto, WealthInstrumentEntity instrument) {
		try {
			Map<String, Object> pack = packService.build(instrument);
			dto.setGate((String) pack.get("action_gate"));
			dto.setMissing(String.join(", ", (List<String>) pack.get("missing_evidence_types")));
		} catch (RuntimeException e) {
			LOGGER.warn("The decision gate could not be worked out for one stock (" + e.getClass().getSimpleName() + ")");
		}
	}

	private static void technicalFigures(EvidenceStatementDto dto, WealthResearchSourceEntity source) {
		if (source == null) {
			return;
		}
		try {
			JsonNode figures = MAPPER.readTree(source.getEvidence() == null ? "{}" : source.getEvidence()).path("indicators");
			dto.setTechnicalAsOf(source.getPublishedAt());
			dto.setRsi14(number(figures, "rsi14"));
			dto.setSma50(number(figures, "sma50"));
			dto.setSma200(number(figures, "sma200"));
			dto.setMacd(number(figures, "macd"));
		} catch (Exception e) {
			LOGGER.warn("A stored technical figure's evidence could not be read (" + e.getClass().getSimpleName() + ")");
		}
	}

	private static BigDecimal number(JsonNode figures, String name) {
		JsonNode value = figures.path(name);
		return value.isMissingNode() || value.isNull() ? null : new BigDecimal(value.asText());
	}

	private static BigDecimal figure(JsonNode figures, String name) {
		JsonNode value = figures.path(name).path("value");
		return value.isMissingNode() || value.isNull() ? null : new BigDecimal(value.asText());
	}

	// The work of one collection on the worker thread, as the admin who pressed. The progress is replaced after each stock; the end result stays until the next collection.
	private void run(String userId) {
		String previous = RequestHeaderUtil.getUserId();
		RequestHeaderUtil.setUserId(userId);
		try {
			EvidenceRunDto done = collectAll();
			done.setRunning(false);
			progress.set(done);
		} catch (RuntimeException e) {
			LOGGER.warn("The stock evidence collection stopped (" + e.getClass().getSimpleName() + ")");
			EvidenceRunDto stopped = new EvidenceRunDto();
			stopped.setNote("The collection could not finish. Try again.");
			progress.set(stopped);
		} finally {
			RequestHeaderUtil.setUserId(previous);
		}
	}

	private EvidenceRunDto collectAll() {
		List<WealthInstrumentEntity> todo = new ArrayList<>(investmentDao.findHeldInstruments());
		if (todo.size() > WealthServiceConstants.EVIDENCE_MAX_STOCKS) {
			todo = new ArrayList<>(todo.subList(0, WealthServiceConstants.EVIDENCE_MAX_STOCKS));
		}
		EvidenceRunDto result = new EvidenceRunDto();
		result.setStocks(todo.size());
		publish(result);
		List<String> failedNames = new ArrayList<>();
		List<String> noneNames = new ArrayList<>();
		List<String> announcementFailed = new ArrayList<>();
		List<String> technicalSkipped = new ArrayList<>();
		List<String> holdingFailed = new ArrayList<>();
		List<String> meetingFailed = new ArrayList<>();
		int holdings = 0;
		int meetings = 0;
		for (WealthInstrumentEntity instrument : todo) {
			String outcome = one(instrument.getSymbol());
			int held = holding(instrument.getSymbol());
			if (held < 0) {
				holdingFailed.add(instrument.getSymbol());
			} else {
				holdings += held;
			}
			int meeting = meetings(instrument.getSymbol());
			if (meeting < 0) {
				meetingFailed.add(instrument.getSymbol());
			} else {
				meetings += meeting;
			}
			int news = announce(instrument.getSymbol());
			if (news < 0) {
				result.setAnnouncementsFailed(result.getAnnouncementsFailed() + 1);
				announcementFailed.add(instrument.getSymbol());
			} else {
				result.setAnnouncements(result.getAnnouncements() + news);
				readFilings(instrument.getSymbol(), WealthServiceConstants.FILINGS_READ_DAILY, pauseMillis);
			}
			if (technical(instrument)) {
				result.setTechnicals(result.getTechnicals() + 1);
			} else {
				result.setTechnicalsSkipped(result.getTechnicalsSkipped() + 1);
				technicalSkipped.add(instrument.getSymbol());
			}
			switch (outcome) {
			case "stored" -> result.setStored(result.getStored() + 1);
			case "skipped" -> result.setSkipped(result.getSkipped() + 1);
			case "none" -> {
				result.setNone(result.getNone() + 1);
				noneNames.add(instrument.getSymbol());
			}
			default -> {
				result.setFailed(result.getFailed() + 1);
				failedNames.add(instrument.getSymbol());
			}
			}
			result.setProcessed(result.getProcessed() + 1);
			publish(result);
			if (!pause()) {
				break;
			}
		}
		result.setNote(result.getStocks() + (result.getStocks() == 1 ? " stock: " : " stocks: ") + result.getStored() + " statements stored"
				+ (result.getSkipped() > 0 ? ", " + result.getSkipped() + " already up to date" : "")
				+ (noneNames.isEmpty() ? "" : "; NSE lists no statement for " + names(noneNames))
				+ (failedNames.isEmpty() ? "" : "; failed: " + names(failedNames) + ". Collect again to try them again")
				+ (result.getAnnouncements() > 0 ? "; " + result.getAnnouncements() + " new announcements" : "")
				+ (announcementFailed.isEmpty() ? "" : "; announcements failed for " + names(announcementFailed))
				+ (holdings > 0 ? "; " + holdings + " shareholding patterns" : "")
				+ (holdingFailed.isEmpty() ? "" : "; shareholding failed for " + names(holdingFailed))
				+ (meetings > 0 ? "; " + meetings + " board meetings" : "")
				+ (meetingFailed.isEmpty() ? "" : "; board meetings failed for " + names(meetingFailed))
				+ (result.getTechnicals() > 0 ? "; " + result.getTechnicals() + " technical figures stored" : "")
				+ (technicalSkipped.isEmpty() ? "" : "; no technical figures for " + names(technicalSkipped) + " (needs fresh price history)"));
		LOGGER.info("Stock evidence: " + result.getNote());
		return result;
	}

	private void publish(EvidenceRunDto result) {
		EvidenceRunDto copy = new EvidenceRunDto();
		copy.setRunning(true);
		copy.setStocks(result.getStocks());
		copy.setProcessed(result.getProcessed());
		copy.setStored(result.getStored());
		copy.setSkipped(result.getSkipped());
		copy.setNone(result.getNone());
		copy.setFailed(result.getFailed());
		copy.setAnnouncements(result.getAnnouncements());
		copy.setAnnouncementsFailed(result.getAnnouncementsFailed());
		copy.setTechnicals(result.getTechnicals());
		copy.setTechnicalsSkipped(result.getTechnicalsSkipped());
		progress.set(copy);
	}

	private static String names(List<String> list) {
		return String.join(", ", list.subList(0, Math.min(5, list.size()))) + (list.size() > 5 ? " and more" : "");
	}

	private boolean pause() {
		return pause(pauseMillis);
	}

	private static boolean pause(long millis) {
		if (millis <= 0) {
			return true;
		}
		try {
			Thread.sleep(millis);
			return true;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	// One stock: "stored" (a new statement saved), "skipped" (the newest statement and its segment table are already stored, nothing downloaded), "none" (NSE lists no financial statement for it) or "failed".
	// A statement stored before the segment table existed is downloaded once more for its segments only.
	private String one(String symbol) {
		try {
			Filing filing = nse.latestFiling(symbol).orElse(null);
			if (filing == null) {
				return "none";
			}
			boolean haveStatement = sourceDao.existsShared(symbol, filing.xbrlUrl());
			boolean haveSegments = sourceDao.existsShared(symbol, filing.xbrlUrl() + SEGMENTS_MARK);
			if (haveStatement && haveSegments) {
				return "skipped";
			}
			String xml = nse.xbrl(filing.xbrlUrl());
			String outcome = "skipped";
			if (!haveStatement) {
				NseXbrlParser.Statement statement = NseXbrlParser.parse(xml);
				if (!statement.period().equals(filing.period())) {
					LOGGER.warn("A filing's period does not match NSE's index for one stock");
					return "failed";
				}
				if (statement.symbol() != null && !statement.symbol().equalsIgnoreCase(symbol) && !sameIsin(symbol, xml)) {
					LOGGER.warn("A filing's symbol does not match the stock asked for");
					return "failed";
				}
				sourceDao.saveShared(WealthServiceConstants.ACTOR_OWNER, source(symbol, filing, statement));
				outcome = "stored";
			}
			if (!haveSegments) {
				segments(symbol, filing, xml);
			}
			return outcome;
		} catch (NseFilingClient.Unavailable e) {
			// NSE refused or could not be reached: not about this stock. A collection counts it as failed; AI Discover waits and asks again.
			LOGGER.warn("A financial statement could not be collected: " + e.getMessage());
			return "refused";
		} catch (IllegalStateException | IllegalArgumentException e) {
			LOGGER.warn("A financial statement could not be collected: " + e.getMessage());
			return "failed";
		}
	}

	// A renamed company still files under its old symbol: the filing is its own when the ISIN in it is the one stored for the share. An ISIN missing on either side proves nothing.
	private boolean sameIsin(String symbol, String xml) {
		String filed = NseXbrlParser.isin(xml);
		return filed != null && filed.equalsIgnoreCase(investmentDao.findInstrumentIsin(WealthServiceConstants.INSTRUMENT_CLASS_INDIAN_EQUITY, symbol));
	}

	// The segment table of the filing, stored as its own row (also when the company reports one segment, so the filing is not downloaded again). A failure here never fails the statement.
	private void segments(String symbol, Filing filing, String xml) {
		try {
			sourceDao.saveShared(WealthServiceConstants.ACTOR_OWNER, segmentSource(symbol, filing, NseXbrlParser.segments(xml)));
		} catch (IllegalArgumentException e) {
			LOGGER.warn("A segment table could not be read: " + e.getMessage());
		}
	}

	private static BigDecimal crore(BigDecimal value) {
		return value == null ? null : value.divide(BigDecimal.valueOf(10_000_000L), 1, RoundingMode.HALF_UP);
	}

	private static WealthResearchSourceEntity segmentSource(String symbol, Filing filing, List<NseXbrlParser.Segment> list) {
		ArrayNode rows = MAPPER.createArrayNode();
		StringBuilder text = new StringBuilder();
		for (NseXbrlParser.Segment segment : list) {
			ObjectNode node = MAPPER.createObjectNode();
			node.put("segment", segment.name());
			node.put("revenue_crore", crore(segment.revenue()));
			node.put("result_before_tax_and_finance_costs_crore", crore(segment.result()));
			if (segment.revenue() != null && segment.result() != null && segment.revenue().signum() > 0) {
				node.put("result_margin_percent", segment.result().multiply(BigDecimal.valueOf(100)).divide(segment.revenue(), 1, RoundingMode.HALF_UP));
			}
			rows.add(node);
			if (text.length() < 420) {
				text.append(text.length() == 0 ? "" : "; ").append(segment.name()).append(" revenue ").append(crore(segment.revenue())).append(" cr, result ").append(crore(segment.result())).append(" cr");
				if (node.has("result_margin_percent")) {
					text.append(" (").append(node.get("result_margin_percent").asText()).append("%)");
				}
			}
		}
		ObjectNode evidence = MAPPER.createObjectNode();
		evidence.put("nse_symbol", symbol);
		evidence.put("company", filing.company());
		evidence.put("reporting_period", filing.period());
		evidence.put("consolidated", filing.consolidated());
		evidence.set("segments", rows);
		evidence.put("source", "NSE Integrated Filing - Financials");
		evidence.put("note", list.isEmpty() ? "The filing carries no segment table (one reporting segment). Amounts in crore of rupees, as filed for the quarter."
				: "Segment figures for the quarter as filed in the XBRL document, in crore of rupees. The result is before tax and finance costs.");
		WealthResearchSourceEntity row = new WealthResearchSourceEntity();
		row.setTicker(symbol);
		row.setSourceType(WealthServiceConstants.SOURCE_TYPE_SEGMENTS);
		row.setTitle("Segment results " + filing.period() + " - " + (filing.company().isBlank() ? symbol : filing.company()));
		row.setUrl(filing.xbrlUrl() + SEGMENTS_MARK);
		row.setPublisher(WealthServiceConstants.SOURCE_PUBLISHER_NSE);
		row.setPublishedAt(filing.filedAt() == null ? null : Timestamp.from(Instant.parse(filing.filedAt())));
		row.setExcerpt(list.isEmpty() ? "No segment table: the company reports one segment." : "Quarter " + filing.period() + ": " + text + ".");
		row.setEvidence(evidence.toString());
		row.setVerificationStatus(WealthServiceConstants.SOURCE_VERIFIED);
		return row;
	}

	// The technical figures of one stock from its stored daily closes (Angel One, no call to anyone): stored as one shared row per stock that is refreshed on every collection. false when fewer than 50 closes
	// are stored or the newest close is over 7 days old (the price history needs fetching first).
	private boolean technical(WealthInstrumentEntity instrument) {
		try {
			List<WealthDailyCloseEntity> closes = investmentDao.findDailyCloses(instrument.getId(), WealthServiceConstants.BROKER_PRICE_SOURCE_EOD);
			if (closes.size() < WealthServiceConstants.TECHNICAL_MIN_CLOSES) {
				return false;
			}
			Timestamp last = closes.get(closes.size() - 1).getAsOf();
			if (last.toInstant().isBefore(Instant.now().minus(WealthServiceConstants.TECHNICAL_MAX_AGE_DAYS, ChronoUnit.DAYS))) {
				return false;
			}
			double[] values = closes.stream().mapToDouble(close -> close.getPrice().doubleValue()).toArray();
			// prices of before and after a split, bonus or demerger in one series: every average, RSI and 52-week figure would be wrong, so none is given
			if (ShareChanges.steps(values, values.length - WealthServiceConstants.TECHNICAL_YEAR_CLOSES, WealthServiceConstants.TECHNICAL_BREAK_TIMES)) {
				LOGGER.warn("No technical figures: the stored closes hold prices of two different shares (split, bonus or demerger) | symbol=" + instrument.getSymbol());
				return false;
			}
			sourceDao.saveShared(WealthServiceConstants.ACTOR_OWNER, technicalSource(instrument.getSymbol(), values, last));
			return true;
		} catch (IllegalStateException | IllegalArgumentException | NullPointerException e) {
			LOGGER.warn("Technical figures could not be calculated for one stock (" + e.getClass().getSimpleName() + ")");
			return false;
		}
	}

	private static Double sma(double[] values, int period) {
		if (values.length < period) {
			return null;
		}
		double sum = 0;
		for (int i = values.length - period; i < values.length; i++) {
			sum += values[i];
		}
		return sum / period;
	}

	// Exponential moving average series: seeded with the plain average of the first period values, then smoothed.
	private static double[] ema(double[] values, int period) {
		if (values.length < period) {
			return new double[0];
		}
		double k = 2.0 / (period + 1);
		double[] out = new double[values.length - period + 1];
		double seed = 0;
		for (int i = 0; i < period; i++) {
			seed += values[i];
		}
		out[0] = seed / period;
		for (int i = period; i < values.length; i++) {
			out[i - period + 1] = values[i] * k + out[i - period] * (1 - k);
		}
		return out;
	}

	// RSI over the last 14 changes as plain averages of gains and losses; 100 when there is no loss.
	static double rsi14(double[] values) {
		double gains = 0;
		double losses = 0;
		for (int i = values.length - 14; i < values.length; i++) {
			double change = values[i] - values[i - 1];
			gains += Math.max(0, change);
			losses += Math.max(0, -change);
		}
		return losses == 0 ? 100 : 100 - 100 / (1 + (gains / 14) / (losses / 14));
	}

	private static BigDecimal round(Double value, int places) {
		return value == null ? null : BigDecimal.valueOf(value).setScale(places, RoundingMode.HALF_UP);
	}

	private static WealthResearchSourceEntity technicalSource(String symbol, double[] values, Timestamp last) {
		double[] fast = ema(values, 12);
		double[] slow = ema(values, 26);
		double[] line = new double[slow.length];
		for (int i = 0; i < slow.length; i++) {
			line[i] = fast[fast.length - slow.length + i] - slow[i];
		}
		double[] signal = ema(line, 9);
		ObjectNode figures = MAPPER.createObjectNode();
		figures.put("as_of", last.toInstant().atZone(IST).toLocalDate().toString());
		figures.put("observations", values.length);
		figures.put("close", round(values[values.length - 1], 2));
		figures.put("sma20", round(sma(values, 20), 2));
		figures.put("sma50", round(sma(values, 50), 2));
		figures.put("sma200", round(sma(values, 200), 2));
		figures.put("rsi14", round(rsi14(values), 2));
		figures.put("macd", round(line.length == 0 ? null : line[line.length - 1], 4));
		figures.put("macd_signal", round(signal.length == 0 ? null : signal[signal.length - 1], 4));
		int yearFrom = Math.max(0, values.length - WealthServiceConstants.TECHNICAL_YEAR_CLOSES);
		double high = Double.NEGATIVE_INFINITY;
		double low = Double.POSITIVE_INFINITY;
		for (int i = yearFrom; i < values.length; i++) {
			high = Math.max(high, values[i]);
			low = Math.min(low, values[i]);
		}
		figures.put("high_52w", round(high, 2));
		figures.put("low_52w", round(low, 2));
		figures.put("range_observations", values.length - yearFrom);
		figures.put("pct_from_high_52w", round((values[values.length - 1] / high - 1) * 100, 2));
		figures.put("pct_from_low_52w", round((values[values.length - 1] / low - 1) * 100, 2));
		double middle = sma(values, WealthServiceConstants.BOLLINGER_PERIOD);
		double spread = 0;
		for (int i = values.length - WealthServiceConstants.BOLLINGER_PERIOD; i < values.length; i++) {
			spread += (values[i] - middle) * (values[i] - middle);
		}
		spread = Math.sqrt(spread / WealthServiceConstants.BOLLINGER_PERIOD) * WealthServiceConstants.BOLLINGER_WIDTH;
		figures.put("bollinger_upper", round(middle + spread, 2));
		figures.put("bollinger_lower", round(middle - spread, 2));
		ObjectNode evidence = MAPPER.createObjectNode();
		evidence.put("provider", "Angel One daily closes, calculated by Wealth");
		evidence.put("methodology", "SMA20/50/200 of the daily close; RSI14 from simple 14-period average gains and losses; MACD from 12 and 26 EMA with a 9 EMA signal; 52-week high and low of the last 252 closes; "
				+ "Bollinger bands as SMA20 plus and minus two population standard deviations. Closes only: no intraday high or low, no volume.");
		evidence.set("indicators", figures);
		evidence.put("source_observations", values.length);
		evidence.put("source_as_of", figures.path("as_of").asText());
		evidence.put("no_intraday_data", true);
		WealthResearchSourceEntity row = new WealthResearchSourceEntity();
		row.setTicker(symbol);
		row.setSourceType(WealthServiceConstants.SOURCE_TYPE_TECHNICAL);
		row.setTitle("Technical indicators - " + symbol);
		row.setUrl("https://smartapi.angelone.in/getCandleData/NSE/" + symbol + "#technical-indicators");
		row.setPublisher("Angel One / Wealth");
		row.setPublishedAt(last);
		String sma200 = figures.path("sma200").isNull() ? "not available" : figures.path("sma200").asText();
		row.setExcerpt("RSI14 " + figures.path("rsi14").asText() + "; SMA20 " + figures.path("sma20").asText() + "; SMA50 " + figures.path("sma50").asText() + "; SMA200 " + sma200 + "; MACD "
				+ figures.path("macd").asText() + "; 52-week high " + figures.path("high_52w").asText() + ", low " + figures.path("low_52w").asText() + "; Bollinger " + figures.path("bollinger_lower").asText() + " to "
				+ figures.path("bollinger_upper").asText() + ".");
		row.setEvidence(evidence.toString());
		row.setVerificationStatus(WealthServiceConstants.SOURCE_VERIFIED);
		return row;
	}

	// One stock's announcements: asks NSE from the day of the newest stored one (a day earlier, to be safe), or the last 90 days the first time, and stores each kept item once. Returns the number
	// newly stored, or -1 when NSE could not be asked.
	private int announce(String symbol) {
		try {
			LocalDate today = LocalDate.now(IST);
			Timestamp newest = sourceDao.findLatestAnnouncementAt(symbol);
			LocalDate from = newest == null ? today.minusDays(WealthServiceConstants.ANNOUNCEMENT_FIRST_DAYS) : newest.toInstant().atZone(IST).toLocalDate().minusDays(1);
			int added = 0;
			for (Announcement item : nse.announcements(symbol, from, today)) {
				if (!keep(item) || sourceDao.existsShared(symbol, item.fileUrl())) {
					continue;
				}
				sourceDao.saveShared(WealthServiceConstants.ACTOR_OWNER, announcementSource(symbol, item));
				added++;
			}
			return added;
		} catch (IllegalStateException | IllegalArgumentException e) {
			LOGGER.warn("Announcements could not be collected: " + e.getMessage());
			return -1;
		}
	}

	// Opens the documents of the share's most important recent filings that were not opened before, at most `most`, and keeps the passage that says something with the stored announcement: the listing
	// alone is one line ("has informed the Exchange about Credit Rating"). A document that cannot be read is marked, so it is not asked for again; when NSE refuses, the rest waits for the next
	// collection. Returns how many were read. Never fails a collection.
	private int readFilings(String symbol, int most, long pause) {
		int read = 0;
		try {
			List<WealthResearchSourceEntity> worth = sourceDao.findRecentAnnouncements(symbol, WealthServiceConstants.ANNOUNCEMENT_FIRST_DAYS).stream()
					.filter(row -> importance(row) >= FilingImportance.WORTH_READING && row.getUrl() != null && row.getUrl().toLowerCase(Locale.ROOT).endsWith(".pdf"))
					.sorted(Comparator.comparingDouble(StockEvidenceServiceImple::importance).reversed()).limit(WealthServiceConstants.FILINGS_READ_ONE_SHARE).toList();
			int asked = 0;
			for (WealthResearchSourceEntity row : worth) {
				if (asked >= most) {
					break;
				}
				if (evidenceOf(row).has("document_read_at")) {
					continue;
				}
				pause(pause);
				asked++;
				String passage = null;
				try {
					passage = FilingText.read(nse.document(row.getUrl(), WealthServiceConstants.FILING_MAX_BYTES));
				} catch (NseFilingClient.NotFound | IllegalArgumentException e) {
					LOGGER.info("A filed document could not be used: " + e.getMessage());
				}
				ObjectNode found = MAPPER.createObjectNode();
				found.put("document_read_at", Instant.now().toString());
				if (passage == null) {
					found.put("note", "The one-line listing NSE gives for the filing. The filed document could not be read.");
				} else {
					found.put("document_text", passage);
					found.put("content_kind", "filed_document_extract");
					found.put("note", "document_text holds the company's own words, taken from the filed document (… marks what was left out). It is what the company states, not an independent check.");
					read++;
				}
				sourceDao.addToEvidence(WealthServiceConstants.ACTOR_OWNER, row.getId(), found.toString());
			}
		} catch (RuntimeException e) {
			LOGGER.warn("The filed documents could not be read: " + e.getClass().getSimpleName() + " " + e.getMessage());
		}
		return read;
	}

	private static double importance(WealthResearchSourceEntity row) {
		return FilingImportance.weight(evidenceOf(row).path("category").asText(""), row.getTitle() + " " + row.getExcerpt());
	}

	private static JsonNode evidenceOf(WealthResearchSourceEntity row) {
		try {
			return MAPPER.readTree(row.getEvidence() == null ? "{}" : row.getEvidence());
		} catch (JsonProcessingException e) {
			return MAPPER.createObjectNode();
		}
	}

	// One stock's shareholding pattern: stores the newest quarter once (with the last four quarters' promoter and public shares as the trend). Returns 1 when stored, 0 when nothing new or none listed, -1 when
	// NSE could not be asked.
	private int holding(String symbol) {
		try {
			List<Holding> quarters = nse.shareholdings(symbol);
			if (quarters.isEmpty() || sourceDao.existsShared(symbol, quarters.get(0).fileUrl())) {
				return 0;
			}
			sourceDao.saveShared(WealthServiceConstants.ACTOR_OWNER, holdingSource(symbol, quarters, pledge(quarters.get(0))));
			return 1;
		} catch (IllegalStateException | IllegalArgumentException e) {
			LOGGER.warn("A shareholding pattern could not be collected: " + e.getMessage());
			return -1;
		}
	}

	// The promoter pledge declaration read from the filed shareholding XBRL; null when the document cannot be fetched or read (the pattern is stored without it).
	private NseXbrlParser.Pledge pledge(Holding latest) {
		try {
			return NseXbrlParser.pledge(nse.xbrl(latest.fileUrl()));
		} catch (IllegalStateException | IllegalArgumentException e) {
			LOGGER.warn("A pledge declaration could not be read: " + e.getMessage());
			return null;
		}
	}

	private static WealthResearchSourceEntity holdingSource(String symbol, List<Holding> quarters, NseXbrlParser.Pledge pledge) {
		Holding latest = quarters.get(0);
		ArrayNode trend = MAPPER.createArrayNode();
		for (Holding quarter : quarters) {
			ObjectNode node = MAPPER.createObjectNode();
			node.put("period_end", quarter.periodEnd().toString());
			node.put("promoter_percent", quarter.promoter());
			node.put("public_percent", quarter.publicShare());
			trend.add(node);
		}
		ObjectNode evidence = MAPPER.createObjectNode();
		evidence.put("nse_symbol", symbol);
		evidence.put("company", latest.company());
		evidence.put("period_end", latest.periodEnd().toString());
		evidence.put("promoter_percent", latest.promoter());
		evidence.put("public_percent", latest.publicShare());
		if (quarters.size() > 1) {
			evidence.put("promoter_change_points", latest.promoter().subtract(quarters.get(1).promoter()));
		}
		evidence.set("last_quarters", trend);
		evidence.put("filed_at", latest.filedAt());
		evidence.put("source", "nse-share-holdings-master");
		String pledgeText;
		if (pledge == null || pledge.pledged() == null && pledge.figures().isEmpty()) {
			evidence.putNull("promoter_shares_pledged");
			pledgeText = "Promoter pledge declaration not read.";
		} else {
			boolean yes = Boolean.TRUE.equals(pledge.pledged()) || pledge.figures().values().stream().anyMatch(v -> v.signum() > 0);
			evidence.put("promoter_shares_pledged", yes);
			ObjectNode figures = MAPPER.createObjectNode();
			pledge.figures().forEach((name, value) -> figures.put(name, value));
			evidence.set("promoter_pledge_figures", figures);
			pledgeText = yes ? "Promoter shares are pledged or encumbered (see the filed figures)." : "The filing declares no promoter shares pledged.";
		}
		evidence.put("note", "Promoter and public percentages as NSE lists them; the pledge declaration is read from the filed shareholding XBRL. The individual holders were not read.");
		WealthResearchSourceEntity row = new WealthResearchSourceEntity();
		row.setTicker(symbol);
		row.setSourceType(WealthServiceConstants.SOURCE_TYPE_SHAREHOLDING);
		row.setTitle("Shareholding pattern " + latest.periodEnd() + " - " + (latest.company().isBlank() ? symbol : latest.company()));
		row.setUrl(latest.fileUrl());
		row.setPublisher(WealthServiceConstants.SOURCE_PUBLISHER_NSE);
		row.setPublishedAt(Timestamp.from(Instant.parse(latest.filedAt())));
		row.setExcerpt("Promoter " + latest.promoter().toPlainString() + "%, public " + latest.publicShare().toPlainString() + "% at " + latest.periodEnd()
				+ (quarters.size() > 1 ? "; promoter " + latest.promoter().subtract(quarters.get(1).promoter()).toPlainString() + " points against " + quarters.get(1).periodEnd() : "") + ". " + pledgeText);
		row.setEvidence(evidence.toString());
		row.setVerificationStatus(WealthServiceConstants.SOURCE_UNVERIFIED);
		return row;
	}

	// One stock's board meetings from the last 30 days to 120 days ahead; each filing is stored once. Returns the number newly stored, or -1 when NSE could not be asked.
	private int meetings(String symbol) {
		try {
			LocalDate today = LocalDate.now(IST);
			int added = 0;
			for (BoardMeeting meeting : nse.boardMeetings(symbol, today.minusDays(WealthServiceConstants.BOARD_MEETING_BACK_DAYS), today.plusDays(WealthServiceConstants.BOARD_MEETING_AHEAD_DAYS))) {
				if (sourceDao.existsShared(symbol, meeting.fileUrl())) {
					continue;
				}
				sourceDao.saveShared(WealthServiceConstants.ACTOR_OWNER, meetingSource(symbol, meeting));
				added++;
			}
			return added;
		} catch (IllegalStateException | IllegalArgumentException e) {
			LOGGER.warn("Board meetings could not be collected: " + e.getMessage());
			return -1;
		}
	}

	private static WealthResearchSourceEntity meetingSource(String symbol, BoardMeeting meeting) {
		ObjectNode evidence = MAPPER.createObjectNode();
		evidence.put("nse_symbol", symbol);
		evidence.put("company", meeting.company());
		evidence.put("meeting_date", meeting.meetingOn().toString());
		evidence.put("purpose", meeting.purpose());
		evidence.put("filed_at", meeting.filedAt());
		evidence.put("source", "nse-board-meetings");
		evidence.put("content_kind", "exchange_listing_text");
		evidence.put("note", "The intimation text NSE lists for the meeting. The filed document was not read.");
		String title = (meeting.company().isBlank() ? symbol : meeting.company()) + ": board meeting on " + meeting.meetingOn() + (meeting.purpose().isBlank() ? "" : " - " + meeting.purpose());
		WealthResearchSourceEntity row = new WealthResearchSourceEntity();
		row.setTicker(symbol);
		row.setSourceType(WealthServiceConstants.SOURCE_TYPE_BOARD_MEETING);
		row.setTitle(title.length() > 500 ? title.substring(0, 500) : title);
		row.setUrl(meeting.fileUrl());
		row.setPublisher(WealthServiceConstants.SOURCE_PUBLISHER_NSE);
		row.setPublishedAt(Timestamp.from(Instant.parse(meeting.filedAt())));
		row.setExcerpt(meeting.text().isBlank() ? meeting.purpose() : meeting.text());
		row.setEvidence(evidence.toString());
		row.setVerificationStatus(WealthServiceConstants.SOURCE_UNVERIFIED);
		return row;
	}

	// false for the routine filings (trading window, newspaper copies, share-certificate notices) and for a vague "Updates" item whose text names nothing material.
	static boolean keep(Announcement item) {
		String category = item.category().toLowerCase(Locale.ROOT);
		if (ROUTINE.stream().anyMatch(category::contains)) {
			return false;
		}
		if (VAGUE.contains(category.trim())) {
			String text = item.text().toLowerCase(Locale.ROOT);
			return MATERIAL.stream().anyMatch(text::contains);
		}
		return true;
	}

	// The rupee amounts the one-line listing names ("Rs. 2,210 crore", "INR 500 million"), at most five, as written. Empty when the text names none.
	static List<String> amounts(String text) {
		List<String> found = new ArrayList<>();
		java.util.regex.Matcher matcher = AMOUNT.matcher(text == null ? "" : text);
		while (matcher.find() && found.size() < 5) {
			found.add(matcher.group().trim());
		}
		return found;
	}

	static String announcementType(Announcement item) {
		String category = item.category().toLowerCase(Locale.ROOT);
		return NEWS.stream().anyMatch(category::contains) ? WealthServiceConstants.SOURCE_TYPE_NEWS : WealthServiceConstants.SOURCE_TYPE_ANNOUNCEMENT;
	}

	private static WealthResearchSourceEntity announcementSource(String symbol, Announcement item) {
		ObjectNode evidence = MAPPER.createObjectNode();
		evidence.put("category", item.category());
		evidence.put("nse_symbol", symbol);
		evidence.put("company", item.company());
		evidence.put("nse_seq_id", item.sequenceId());
		evidence.put("file_size", item.fileSize());
		evidence.put("filed_at", item.filedAt());
		ArrayNode amounts = MAPPER.createArrayNode();
		amounts(item.text()).forEach(amounts::add);
		evidence.set("amounts_mentioned", amounts);
		evidence.put("source", "nse-corporate-announcements");
		evidence.put("content_kind", "exchange_listing_text");
		evidence.put("note", "The one-line listing NSE gives for the filing. The filed document was not read.");
		String title = (item.company().isBlank() ? symbol : item.company()) + ": " + (item.category().isBlank() ? "Announcement" : item.category());
		WealthResearchSourceEntity row = new WealthResearchSourceEntity();
		row.setTicker(symbol);
		row.setSourceType(announcementType(item));
		row.setTitle(title.length() > 500 ? title.substring(0, 500) : title);
		row.setUrl(item.fileUrl());
		row.setPublisher(WealthServiceConstants.SOURCE_PUBLISHER_NSE);
		row.setPublishedAt(Timestamp.from(Instant.parse(item.filedAt())));
		row.setExcerpt(item.text().isBlank() ? item.category() : item.text());
		row.setEvidence(evidence.toString());
		row.setVerificationStatus(WealthServiceConstants.SOURCE_UNVERIFIED);
		return row;
	}

	private static WealthResearchSourceEntity source(String symbol, Filing filing, NseXbrlParser.Statement statement) {
		ObjectNode evidence = MAPPER.createObjectNode();
		evidence.put("xbrl_url", filing.xbrlUrl());
		evidence.put("filing_title", "NSE Integrated Filing - Financials - " + filing.company() + " - " + statement.period());
		evidence.put("match_basis", "nse_integrated_filing_index");
		evidence.put("nse_symbol", symbol);
		evidence.put("company", filing.company());
		evidence.put("reporting_period", statement.period());
		evidence.put("reporting_period_start", statement.periodStart() == null ? null : statement.periodStart().toString());
		evidence.put("reporting_period_end", statement.periodEnd().toString());
		evidence.put("context_ref", statement.contextRef());
		evidence.put("nse_filing_id", filing.sequenceId());
		evidence.put("filing_subtype", filing.subType());
		evidence.put("revision_remark", filing.revisionRemark());
		evidence.put("filed_at", filing.filedAt());
		evidence.put("consolidated", filing.consolidated());
		evidence.put("audited", filing.audited());
		Map<String, Object> figures = new LinkedHashMap<>();
		statement.figures().forEach((name, figure) -> {
			ObjectNode node = MAPPER.createObjectNode();
			node.put("value", figure.value());
			node.put("raw_value", figure.raw());
			node.put("unit", figure.unit());
			node.put("decimals", figure.decimals());
			node.put("context_ref", figure.contextRef());
			node.put("element", figure.element());
			figures.put(name, node);
		});
		evidence.set("figures", MAPPER.valueToTree(figures));
		evidence.put("note", "Figures were read from the NSE-filed XBRL instance document. No third-party figures were used.");
		evidence.put("source", "NSE Integrated Filing - Financials");
		WealthResearchSourceEntity row = new WealthResearchSourceEntity();
		row.setTicker(symbol);
		row.setSourceType(WealthServiceConstants.SOURCE_TYPE_STATEMENT);
		row.setTitle("NSE filed financial statement - " + filing.company() + " - " + statement.period() + (filing.consolidated().isBlank() ? "" : " - " + filing.consolidated()));
		row.setUrl(filing.xbrlUrl());
		row.setPublisher(WealthServiceConstants.SOURCE_PUBLISHER_NSE);
		row.setPublishedAt(filing.filedAt() == null ? null : Timestamp.from(Instant.parse(filing.filedAt())));
		row.setExcerpt("Filed NSE XBRL statement; reporting period " + statement.period() + "; figures are in their reported units.");
		row.setEvidence(evidence.toString());
		row.setVerificationStatus(WealthServiceConstants.SOURCE_VERIFIED);
		return row;
	}
}
