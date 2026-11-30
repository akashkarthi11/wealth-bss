package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wealth.bss.common.model.dao.IfWealthInvestmentDao;
import com.wealth.bss.common.model.dao.IfWealthResearchSourceDao;
import com.wealth.bss.common.model.entity.WealthInstrumentEntity;
import com.wealth.bss.common.model.entity.WealthResearchSourceEntity;
import com.wealth.bss.config.NseFilingClient;
import com.wealth.bss.config.NseFilingClient.Filing;
import com.wealth.bss.config.NseXbrlParser;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfRequestContextService;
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
	private static final String STATUS_NONE = "none";

	private final IfRequestContextService requestContextService;
	private final IfWealthInvestmentDao investmentDao;
	private final IfWealthResearchSourceDao sourceDao;
	private final NseFilingClient nse;
	private final Executor worker;
	private final long pauseMillis;
	// Where the collection is (one for everyone). Kept in memory: after a restart it shows nothing running.
	private final AtomicReference<EvidenceRunDto> progress = new AtomicReference<>();

	@Autowired
	public StockEvidenceServiceImple(IfRequestContextService requestContextService, IfWealthInvestmentDao investmentDao, IfWealthResearchSourceDao sourceDao, NseFilingClient nse) {
		this(requestContextService, investmentDao, sourceDao, nse, WealthServiceConstants.EVIDENCE_PAUSE_MILLIS, Executors.newSingleThreadExecutor(runnable -> {
			Thread thread = new Thread(runnable, "stock-evidence");
			thread.setDaemon(true);
			return thread;
		}));
	}

	StockEvidenceServiceImple(IfRequestContextService requestContextService, IfWealthInvestmentDao investmentDao, IfWealthResearchSourceDao sourceDao, NseFilingClient nse, long pauseMillis,
			Executor worker) {
		this.requestContextService = requestContextService;
		this.investmentDao = investmentDao;
		this.sourceDao = sourceDao;
		this.nse = nse;
		this.pauseMillis = pauseMillis;
		this.worker = worker;
	}

	@Override
	public EvidenceRunDto collect() {
		requestContextService.requireAdmin();
		String userId = RequestHeaderUtil.getUserId();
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
		List<EvidenceStatementDto> rows = new ArrayList<>();
		for (WealthInstrumentEntity instrument : investmentDao.findHeldInstruments()) {
			rows.add(row(instrument.getSymbol(), latest.get(instrument.getSymbol())));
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
		for (WealthInstrumentEntity instrument : todo) {
			String outcome = one(instrument.getSymbol());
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
			if (!"skipped".equals(outcome) && !pause()) {
				break;
			}
		}
		result.setNote(result.getStocks() + (result.getStocks() == 1 ? " stock: " : " stocks: ") + result.getStored() + " statements stored"
				+ (result.getSkipped() > 0 ? ", " + result.getSkipped() + " already up to date" : "")
				+ (noneNames.isEmpty() ? "" : "; NSE lists no statement for " + names(noneNames))
				+ (failedNames.isEmpty() ? "" : "; failed: " + names(failedNames) + ". Collect again to try them again"));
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
		progress.set(copy);
	}

	private static String names(List<String> list) {
		return String.join(", ", list.subList(0, Math.min(5, list.size()))) + (list.size() > 5 ? " and more" : "");
	}

	private boolean pause() {
		if (pauseMillis <= 0) {
			return true;
		}
		try {
			Thread.sleep(pauseMillis);
			return true;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	// One stock: "stored" (a new statement saved), "skipped" (the newest one is already stored, nothing downloaded), "none" (NSE lists no financial statement for it) or "failed".
	private String one(String symbol) {
		try {
			Filing filing = nse.latestFiling(symbol).orElse(null);
			if (filing == null) {
				return "none";
			}
			if (sourceDao.existsShared(symbol, filing.xbrlUrl())) {
				return "skipped";
			}
			NseXbrlParser.Statement statement = NseXbrlParser.parse(nse.xbrl(filing.xbrlUrl()));
			if (!statement.period().equals(filing.period())) {
				LOGGER.warn("A filing's period does not match NSE's index for one stock");
				return "failed";
			}
			if (statement.symbol() != null && !statement.symbol().equalsIgnoreCase(symbol)) {
				LOGGER.warn("A filing's symbol does not match the stock asked for");
				return "failed";
			}
			sourceDao.saveShared(WealthServiceConstants.ACTOR_OWNER, source(symbol, filing, statement));
			return "stored";
		} catch (IllegalStateException | IllegalArgumentException e) {
			LOGGER.warn("A financial statement could not be collected: " + e.getMessage());
			return "failed";
		}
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
