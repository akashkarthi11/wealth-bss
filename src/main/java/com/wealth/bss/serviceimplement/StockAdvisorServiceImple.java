package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.LongConsumer;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthAdvisorDao;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.entity.WealthAdvisorMessageEntity;
import com.wealth.bss.common.model.entity.WealthAdvisorPredictionEntity;
import com.wealth.bss.common.model.entity.WealthAdvisorStockEntity;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.config.AiAgentClient;
import com.wealth.bss.config.AiAgentClient.AgentFailure;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfDiscover2FinancialsService;
import com.wealth.bss.serviceinterface.IfDiscover2JobService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.bss.serviceinterface.IfStockAdvisorService;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.advisor.AdvisorEvidenceTagDto;
import com.wealth.common.model.dto.advisor.AdvisorListDto;
import com.wealth.common.model.dto.advisor.AdvisorMessageDto;
import com.wealth.common.model.dto.advisor.AdvisorPredictionDto;
import com.wealth.common.model.dto.advisor.AdvisorRequestDto;
import com.wealth.common.model.dto.advisor.AdvisorRunDto;
import com.wealth.common.model.dto.advisor.AdvisorScorecardDto;
import com.wealth.common.model.dto.advisor.AdvisorScorecardGroupDto;
import com.wealth.common.model.dto.advisor.AdvisorStockDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class StockAdvisorServiceImple implements IfStockAdvisorService {

	private static final KarthiLogger LOGGER = new KarthiLogger(StockAdvisorServiceImple.class);
	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final Pattern SYMBOL = Pattern.compile("^[A-Za-z0-9&-]{1,30}$");
	private static final Pattern UUID = Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
	private static final Set<String> TERMINAL = Set.of("completed", "failed", "partially_completed");
	private static final Set<String> GIVE_UP = Set.of("RUN_NOT_FOUND", "UNAUTHORIZED", "BAD_REQUEST", "NOT_HELD", "NOT_FOUND");
	private static final long DEFAULT_WAIT_MILLIS = 5000L;
	private static final long MAX_WAIT_MILLIS = 60000L;
	private static final long YIELD_MILLIS = 20000L;

	private final IfRequestContextService requestContextService;
	private final IfWealthAdvisorDao advisorDao;
	private final IfWealthConnectionDao connectionDao;
	private final SettingsCipher cipher;
	private final AiAgentClient agent;
	private final Executor worker;
	// AI Discover's debates are driven on their own thread, so a run someone starts by hand never waits behind one.
	private final Executor discoveryWorker;
	private final LongConsumer sleeper;
	// The runs this server is advancing now (kept in memory; after a restart a press on Run continues the run from its saved step).
	private final Set<String> driving = ConcurrentHashMap.newKeySet();
	// The symbols queued by Run all that have not finished yet.
	private final Set<String> waiting = ConcurrentHashMap.newKeySet();
	// How many times this server has taken up each stalled run again.
	private final Map<String, Integer> resumes = new ConcurrentHashMap<>();
	// Reads a share's earlier filed results before its debate, so the agent can compare periods; null in tests that do not need it.
	private IfDiscover2FinancialsService financials;
	// Says when AI Discover 2 is ranking, so the debates give way to it; null in tests that do not need it.
	private IfDiscover2JobService discover2;

	@Autowired
	public StockAdvisorServiceImple(IfRequestContextService requestContextService, IfWealthAdvisorDao advisorDao, IfWealthConnectionDao connectionDao, SettingsCipher cipher, AiAgentClient agent,
			IfDiscover2FinancialsService financials, IfDiscover2JobService discover2) {
		this(requestContextService, advisorDao, connectionDao, cipher, agent, pool("stock-advisor", PARALLEL_DEBATES), pool("stock-discovery", PARALLEL_DEBATES), StockAdvisorServiceImple::sleep);
		this.financials = financials;
		this.discover2 = discover2;
	}

	void useDiscover2(IfDiscover2JobService discover2) {
		this.discover2 = discover2;
	}

	void useFinancials(IfDiscover2FinancialsService financials) {
		this.financials = financials;
	}

	StockAdvisorServiceImple(IfRequestContextService requestContextService, IfWealthAdvisorDao advisorDao, IfWealthConnectionDao connectionDao, SettingsCipher cipher, AiAgentClient agent,
			Executor worker, LongConsumer sleeper) {
		this(requestContextService, advisorDao, connectionDao, cipher, agent, worker, worker, sleeper);
	}

	StockAdvisorServiceImple(IfRequestContextService requestContextService, IfWealthAdvisorDao advisorDao, IfWealthConnectionDao connectionDao, SettingsCipher cipher, AiAgentClient agent,
			Executor worker, Executor discoveryWorker, LongConsumer sleeper) {
		this.requestContextService = requestContextService;
		this.advisorDao = advisorDao;
		this.connectionDao = connectionDao;
		this.cipher = cipher;
		this.agent = agent;
		this.worker = worker;
		this.discoveryWorker = discoveryWorker;
		this.sleeper = sleeper;
	}

	// Two stock debates run at the same time (the agent keeps no state, so each debate is its own chain of requests).
	static final int PARALLEL_DEBATES = 2;

	private static Executor pool(String name, int threads) {
		return Executors.newFixedThreadPool(threads, runnable -> {
			Thread thread = new Thread(runnable, name);
			thread.setDaemon(true);
			return thread;
		});
	}

	// Every signed-in user sees the same list (the stocks anyone holds); only an admin may start a run by hand.
	@Override
	public AdvisorListDto list() {
		AdvisorListDto result = new AdvisorListDto();
		result.setAgentReady(agentConnection().isPresent());
		result.setCanRun(isAdmin());
		List<AdvisorStockDto> stocks = new ArrayList<>();
		for (WealthAdvisorStockEntity row : advisorDao.findStocks()) {
			stocks.add(stock(row));
		}
		result.setStocks(stocks);
		return result;
	}

	private boolean isAdmin() {
		try {
			requestContextService.requireAdmin();
			return true;
		} catch (KarthiException e) {
			return false;
		}
	}

	@Override
	public AdvisorRunDto run(AdvisorRequestDto request) {
		requestContextService.requireAdmin();
		String callerId = RequestHeaderUtil.getUserId();
		String symbol = request == null || request.getSymbol() == null ? "" : request.getSymbol().trim().toUpperCase(Locale.ROOT);
		if (!SYMBOL.matcher(symbol).matches()) {
			return note(symbol, "Choose one of the listed stocks.");
		}
		String userId = advisorDao.findHolder(symbol, callerId);
		if (userId == null) {
			return note(symbol, "Nobody holds that stock now.");
		}
		Optional<String[]> connection = agentConnection();
		if (connection.isEmpty()) {
			return note(symbol, "The AI agent is not set up. Add it in Connections (provider ai-agent) and turn it on.");
		}
		String base = connection.get()[0];
		String key = connection.get()[1];
		JsonNode started;
		try {
			started = start(base, key, userId, symbol, advisorDao.findLatestRun(symbol));
		} catch (AgentFailure failure) {
			return note(symbol, refusal(failure));
		}
		String runId = started.path("runId").asText("");
		if (!UUID.matcher(runId).matches()) {
			return note(symbol, "The AI agent did not start a run.");
		}
		if (!TERMINAL.contains(started.path("status").asText("")) && driving.add(runId)) {
			worker.execute(() -> {
				ensureHistory(symbol);
				drive(runId, base, key);
			});
		}
		AdvisorRunDto dto = toRun(advisorDao.findRun(runId), symbol);
		dto.setRunning(driving.contains(runId));
		return dto;
	}

	@Override
	public AdvisorListDto runAll() {
		requestContextService.requireAdmin();
		String callerId = RequestHeaderUtil.getUserId();
		Optional<String[]> connection = agentConnection();
		if (connection.isPresent()) {
			String base = connection.get()[0];
			String key = connection.get()[1];
			for (WealthAdvisorStockEntity row : advisorDao.findStocks()) {
				boolean going = row.getRunId() != null && driving.contains(row.getRunId());
				// A debate that finished today is left alone; a DATA REQUIRED result is looked at again, because the evidence may be complete now.
				boolean debatedToday = "completed".equals(row.getStatus()) && row.getRunAt() != null && sameDay(row.getRunAt()) && !"DATA REQUIRED".equals(row.getDecision());
				String symbol = row.getSymbol();
				String holder = going || debatedToday ? null : advisorDao.findHolder(symbol, callerId);
				if (holder != null && waiting.add(symbol)) {
					worker.execute(() -> runQueued(holder, symbol, base, key, row));
				}
			}
		}
		return list();
	}

	@Override
	public int newStockCount() {
		return advisorDao.findNewStocks().size();
	}

	// The job's own call (no signed-in user): a run for each stock someone holds that has none yet, one after another on the calling thread, each with one of its holders. Nothing runs when the agent is not set up.
	@Override
	public int runNewStocks() {
		Optional<String[]> connection = agentConnection();
		if (connection.isEmpty()) {
			return 0;
		}
		int started = 0;
		for (WealthAdvisorStockEntity row : advisorDao.findNewStocks()) {
			if (row.getUserId() != null && waiting.add(row.getSymbol())) {
				started++;
				runQueued(row.getUserId(), row.getSymbol(), connection.get()[0], connection.get()[1], null);
			}
		}
		return started;
	}

	// The job's own call (no signed-in user): the same staleness rule as runAll (a run that finished today is left alone unless it was DATA REQUIRED), but without requireAdmin and run one after
	// another on the calling thread, like runNewStocks. Closes the gap where a HOLD or SELL from an earlier day would otherwise sit untouched even though fresh evidence and news are collected daily.
	@Override
	public int redebateStale() {
		Optional<String[]> connection = agentConnection();
		if (connection.isEmpty()) {
			return 0;
		}
		int started = 0;
		for (WealthAdvisorStockEntity row : advisorDao.findStocks()) {
			boolean going = row.getRunId() != null && driving.contains(row.getRunId());
			boolean debatedToday = "completed".equals(row.getStatus()) && row.getRunAt() != null && sameDay(row.getRunAt()) && !"DATA REQUIRED".equals(row.getDecision());
			String symbol = row.getSymbol();
			String holder = going || debatedToday ? null : advisorDao.findHolder(symbol, null);
			if (holder != null && waiting.add(symbol)) {
				started++;
				runQueued(holder, symbol, connection.get()[0], connection.get()[1], row);
			}
		}
		return started;
	}

	@Override
	public boolean agentReady() {
		return agentConnection().isPresent();
	}

	// The run is started by the agent and then driven on AI Discover's own thread, so the caller (the job) is not held for the length of a debate; a restart of this server is covered by resumeStalledRuns.
	@Override
	public String startDiscovery(String userId, String symbol) {
		Optional<String[]> connection = agentConnection();
		if (connection.isEmpty()) {
			return null;
		}
		String base = connection.get()[0];
		String key = connection.get()[1];
		try {
			JsonNode started = agent.runDiscovery(base, key, userId, symbol);
			String runId = started.path("runId").asText("");
			if (!UUID.matcher(runId).matches()) {
				return null;
			}
			if (!TERMINAL.contains(started.path("status").asText("")) && driving.add(runId)) {
				discoveryWorker.execute(() -> {
					ensureHistory(symbol);
					drive(runId, base, key);
				});
			}
			return runId;
		} catch (AgentFailure failure) {
			LOGGER.warn("An AI Discover run could not start: " + failure.getCode());
			return null;
		}
	}

	// The agent does the searching and the saving; it works within a time budget, so it is asked again while it says stocks are left (a few times at most).
	@Override
	public int researchHeldStocks() {
		Optional<String[]> connection = agentConnection();
		if (connection.isEmpty()) {
			return -1;
		}
		int stored = 0;
		try {
			for (int call = 0; call < WealthServiceConstants.WEB_RESEARCH_MAX_CALLS; call++) {
				JsonNode out = agent.research(connection.get()[0], connection.get()[1]);
				stored += out.path("stored").asInt(0);
				if (out.path("remaining").asInt(0) <= 0) {
					break;
				}
			}
		} catch (AgentFailure failure) {
			LOGGER.warn("The news research could not finish: " + failure.getCode());
		}
		return stored;
	}

	// A run that is queued or running in the database but that nobody has moved for a few minutes has lost its driver: it is put back on the worker, one after another like any other run. The agent
	// saves each step once, so a run that is driven twice by mistake is still safe. A run this server has already taken up three times is left for a press on Run.
	@Override
	public int resumeStalledRuns() {
		List<WealthAdvisorStockEntity> stalled = advisorDao.findStalledRuns(WealthServiceConstants.ADVISOR_STALLED_MINUTES);
		if (stalled.isEmpty()) {
			return 0;
		}
		Optional<String[]> connection = agentConnection();
		if (connection.isEmpty()) {
			return 0;
		}
		String base = connection.get()[0];
		String key = connection.get()[1];
		int resumed = 0;
		for (WealthAdvisorStockEntity row : stalled) {
			String runId = row.getRunId();
			if (runId == null || !UUID.matcher(runId).matches() || driving.contains(runId) || waiting.contains(row.getSymbol())) {
				continue;
			}
			if (resumes.merge(runId, 1, Integer::sum) > WealthServiceConstants.ADVISOR_MAX_RESUMES) {
				continue;
			}
			if (driving.add(runId)) {
				LOGGER.info("A stalled Stock Advisor run is continued from step " + row.getStep() + ": " + row.getSymbol());
				worker.execute(() -> drive(runId, base, key));
				resumed++;
			}
		}
		return resumed;
	}

	// A prediction is judged against the stock's own price move (no index is stored): within the band either side is "in_line" (HOLD is right), clearly above is "outperformed" (BUY is right),
	// clearly below is "underperformed" (SELL is right). A price near enough the target day is found with some tolerance; one still unmatched well past its target day is marked invalid so it is
	// not retried forever.
	@Override
	public int evaluatePredictions() {
		List<WealthAdvisorPredictionEntity> due = advisorDao.findDuePredictions(WealthServiceConstants.PREDICTION_EVALUATE_BATCH_MAX);
		LocalDate today = LocalDate.now(ZoneId.of(WealthServiceConstants.BROKER_ZONE));
		int judged = 0;
		for (WealthAdvisorPredictionEntity row : due) {
			LocalDate targetDay = row.getAsOf().toLocalDateTime().toLocalDate().plusDays(row.getHorizonDays());
			BigDecimal observed = advisorDao.findNearestPrice(row.getInstrumentId(), targetDay.toString(), WealthServiceConstants.PREDICTION_PRICE_TOLERANCE_DAYS);
			if (observed != null) {
				BigDecimal returnPct = observed.subtract(row.getReferencePrice()).divide(row.getReferencePrice(), 6, RoundingMode.HALF_UP).multiply(BigDecimal.valueOf(100));
				advisorDao.insertEvaluation(row.getId(), observed, returnPct, outcomeOf(returnPct), null);
				judged++;
			} else if (ChronoUnit.DAYS.between(targetDay, today) > WealthServiceConstants.PREDICTION_GRACE_DAYS) {
				advisorDao.insertEvaluation(row.getId(), null, null, "invalid", "No stored price was found near the target day.");
				judged++;
			}
		}
		return judged;
	}

	private static String outcomeOf(BigDecimal returnPct) {
		double value = returnPct.doubleValue();
		if (value > WealthServiceConstants.PREDICTION_BAND_PCT) {
			return "outperformed";
		}
		return value < -WealthServiceConstants.PREDICTION_BAND_PCT ? "underperformed" : "in_line";
	}

	// Every signed-in user sees the same scorecard (the stocks are shared, like the rest of Stock Advisor).
	@Override
	public AdvisorScorecardDto scorecard() {
		AdvisorScorecardDto dto = new AdvisorScorecardDto();
		Map<String, int[]> byAction = new LinkedHashMap<>();
		Map<String, int[]> byDebateLength = new LinkedHashMap<>();
		for (WealthAdvisorPredictionEntity row : advisorDao.findScorecard()) {
			boolean pending = row.getOutcome() == null || "pending".equals(row.getOutcome());
			boolean invalid = "invalid".equals(row.getOutcome());
			boolean judged = !pending && !invalid;
			boolean correct = judged && isCorrectCall(row.getAction(), row.getOutcome());
			if (pending) {
				dto.setPending(dto.getPending() + 1);
			} else if (invalid) {
				dto.setInvalid(dto.getInvalid() + 1);
			} else {
				dto.setJudged(dto.getJudged() + 1);
				if (correct) {
					dto.setCorrect(dto.getCorrect() + 1);
				}
				bump(byAction, row.getAction(), correct);
				bump(byDebateLength, String.valueOf(row.getTotalSteps()), correct);
			}
			dto.getCalls().add(call(row, judged, correct));
		}
		dto.setByAction(groups(byAction));
		dto.setByDebateLength(groups(byDebateLength));
		return dto;
	}

	private static boolean isCorrectCall(String action, String outcome) {
		return switch (action) {
		case "BUY" -> "outperformed".equals(outcome);
		case "SELL" -> "underperformed".equals(outcome);
		case "HOLD" -> "in_line".equals(outcome);
		default -> false;
		};
	}

	private static void bump(Map<String, int[]> groups, String key, boolean correct) {
		int[] counts = groups.computeIfAbsent(key, k -> new int[2]);
		counts[0]++;
		if (correct) {
			counts[1]++;
		}
	}

	private static List<AdvisorScorecardGroupDto> groups(Map<String, int[]> groups) {
		List<AdvisorScorecardGroupDto> out = new ArrayList<>();
		for (Map.Entry<String, int[]> entry : groups.entrySet()) {
			AdvisorScorecardGroupDto group = new AdvisorScorecardGroupDto();
			group.setLabel(entry.getKey());
			group.setJudged(entry.getValue()[0]);
			group.setCorrect(entry.getValue()[1]);
			out.add(group);
		}
		return out;
	}

	private static AdvisorPredictionDto call(WealthAdvisorPredictionEntity row, boolean judged, boolean correct) {
		AdvisorPredictionDto dto = new AdvisorPredictionDto();
		dto.setTicker(row.getTicker());
		dto.setCompany(row.getCompany());
		dto.setAction(row.getAction());
		dto.setAsOf(row.getAsOf());
		dto.setReferencePrice(row.getReferencePrice());
		dto.setHorizonDays(row.getHorizonDays());
		dto.setTotalSteps(row.getTotalSteps());
		dto.setOutcome(row.getOutcome());
		dto.setObservedPrice(row.getObservedPrice());
		dto.setStockReturnPct(row.getStockReturnPct());
		dto.setEvaluatedAt(row.getEvaluatedAt());
		dto.setJudged(judged);
		dto.setCorrect(judged && correct);
		return dto;
	}

	// One queued stock, on the worker thread: asks the agent to start its run, then advances it to the end before the next stock gets its turn.
	private void runQueued(String userId, String symbol, String base, String key, WealthAdvisorStockEntity latest) {
		try {
			JsonNode started = start(base, key, userId, symbol, latest);
			String runId = started.path("runId").asText("");
			if (UUID.matcher(runId).matches() && !TERMINAL.contains(started.path("status").asText("")) && driving.add(runId)) {
				ensureHistory(symbol);
				drive(runId, base, key);
			}
		} catch (AgentFailure failure) {
			LOGGER.warn("A queued Stock Advisor run could not start: " + failure.getCode());
		} finally {
			waiting.remove(symbol);
		}
	}

	// Before the first step of a debate: the share's earlier filed results are read from NSE once per new filing (nothing is asked again while the stored history is up to date), so the agent
	// has last year's and last quarter's figures to compare with. A failure here never stops the debate: the agent then says that no comparison is possible.
	private void ensureHistory(String symbol) {
		if (financials == null) {
			return;
		}
		try {
			LOGGER.info("Filed results history before a debate | symbol=" + symbol + " result=" + financials.collect(symbol, null));
		} catch (RuntimeException e) {
			LOGGER.warn("The filed results history could not be read before a debate | symbol=" + symbol + " (" + e.getClass().getSimpleName() + ")");
		}
	}

	// A stock whose newest run is completed gets a new run (Run again); any other state asks for the run of the day, which continues a failed or part done one and finds a running one.
	private JsonNode start(String base, String key, String userId, String symbol, WealthAdvisorStockEntity latest) {
		if (latest != null && "completed".equals(latest.getStatus())) {
			return agent.run(base, key, userId, symbol, "again-" + System.currentTimeMillis());
		}
		return agent.run(base, key, userId, symbol);
	}

	private static boolean sameDay(java.sql.Timestamp at) {
		java.time.ZoneId zone = java.time.ZoneId.of(WealthServiceConstants.BROKER_ZONE);
		return at.toInstant().atZone(zone).toLocalDate().equals(java.time.LocalDate.now(zone));
	}

	@Override
	public AdvisorRunDto detail(AdvisorRequestDto request) {
		String runId = request == null || request.getRunId() == null ? "" : request.getRunId().trim();
		if (!UUID.matcher(runId).matches()) {
			return note("", "Choose a run.");
		}
		WealthAdvisorStockEntity row = advisorDao.findRun(runId);
		if (row == null) {
			return note("", "That run was not found.");
		}
		AdvisorRunDto dto = toRun(row, row.getSymbol());
		dto.setRunning(driving.contains(runId));
		List<AdvisorMessageDto> messages = new ArrayList<>();
		for (WealthAdvisorMessageEntity message : advisorDao.findMessages(runId)) {
			messages.add(message(message));
		}
		dto.setMessages(messages);
		return dto;
	}

	// Asks the agent for the next step again and again until the run ends. A step the agent says to wait for is waited for; a run it reports failed ends it; repeated trouble reaching it, or 30 minutes,
	// ends this pass (the saved steps stay, and a press on Run continues from them).
	private void drive(String runId, String base, String key) {
		long started = System.currentTimeMillis();
		int failures = 0;
		try {
			while (System.currentTimeMillis() - started < WealthServiceConstants.ADVISOR_MAX_MILLIS) {
				// The time given to a ranking does not count towards this run's 30 minutes.
				if (discover2 != null && discover2.needsTheAi()) {
					long from = System.currentTimeMillis();
					sleeper.accept(YIELD_MILLIS);
					started += System.currentTimeMillis() - from;
					continue;
				}
				try {
					JsonNode out = agent.advance(base, key, runId);
					failures = 0;
					if (out.path("done").asBoolean(false) || TERMINAL.contains(out.path("status").asText(""))) {
						return;
					}
					sleeper.accept(pause(out.path("retryAfterMs").asLong(DEFAULT_WAIT_MILLIS)));
				} catch (AgentFailure failure) {
					if (TERMINAL.contains(failure.getStatus()) || GIVE_UP.contains(failure.getCode()) || ++failures >= WealthServiceConstants.ADVISOR_MAX_FAILURES) {
						LOGGER.warn("The Stock Advisor run stopped: " + failure.getCode());
						return;
					}
					sleeper.accept(pause(failure.getRetryAfterMillis()));
				}
			}
			LOGGER.warn("The Stock Advisor run was still going after 30 minutes; this pass ended");
		} finally {
			driving.remove(runId);
		}
	}

	private static long pause(long wanted) {
		return Math.min(MAX_WAIT_MILLIS, Math.max(1000L, wanted <= 0 ? DEFAULT_WAIT_MILLIS : wanted));
	}

	private static void sleep(long millis) {
		try {
			Thread.sleep(millis);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("The Stock Advisor run was interrupted");
		}
	}

	// {address, secret} of the ai-agent connection when it is on and has a key.
	private Optional<String[]> agentConnection() {
		return connectionDao.findAll().stream().filter(row -> WealthServiceConstants.AI_AGENT_PROVIDER.equals(row.getProvider()) && row.isEnabled() && row.getCredentialEnc() != null)
				.findFirst().map((WealthConnectionEntity row) -> new String[] { row.getBaseUrl(), cipher.decrypt(row.getCredentialEnc()) });
	}

	private static String refusal(AgentFailure failure) {
		return switch (failure.getCode()) {
		case "NOT_HELD" -> "Nobody holds that stock now.";
		case "UNAUTHORIZED" -> "The AI agent refused the key. Check the ai-agent key in Connections.";
		case "UNREACHABLE" -> "The AI agent could not be reached. Try again in a minute.";
		case "BAD_REQUEST" -> "The request was not valid.";
		default -> "The AI agent could not start the run (" + failure.getCode() + ").";
		};
	}

	private static AdvisorRunDto note(String symbol, String text) {
		AdvisorRunDto dto = new AdvisorRunDto();
		dto.setSymbol(symbol);
		dto.setTotalSteps(WealthServiceConstants.ADVISOR_STEPS);
		dto.setNote(text);
		return dto;
	}

	private AdvisorStockDto stock(WealthAdvisorStockEntity row) {
		AdvisorStockDto dto = new AdvisorStockDto();
		dto.setSymbol(row.getSymbol());
		dto.setCompany(row.getCompany());
		dto.setRunId(row.getRunId());
		dto.setStatus(row.getStatus());
		dto.setStep(row.getStep() == null ? 0 : row.getStep());
		dto.setTotalSteps(WealthServiceConstants.ADVISOR_STEPS);
		dto.setRunAt(row.getRunAt());
		dto.setDecision(row.getDecision());
		dto.setSummary(row.getSummary());
		dto.setLastError(row.getLastError());
		dto.setRunning(row.getRunId() != null && driving.contains(row.getRunId()) || waiting.contains(row.getSymbol()));
		dto.setConfidence(row.getConfidence() == null ? null : row.getConfidence().setScale(0, RoundingMode.HALF_UP).intValue());
		dto.setBiggestRisk(row.getBiggestRisk());
		dto.setEvidenceTags(evidenceTags(row.getEvidenceGate()));
		return dto;
	}

	private AdvisorRunDto toRun(WealthAdvisorStockEntity row, String symbol) {
		AdvisorRunDto dto = new AdvisorRunDto();
		dto.setSymbol(row == null ? symbol : row.getSymbol());
		dto.setTotalSteps(WealthServiceConstants.ADVISOR_STEPS);
		if (row != null) {
			dto.setCompany(row.getCompany());
			dto.setRunId(row.getRunId());
			dto.setStatus(row.getStatus());
			dto.setStep(row.getStep() == null ? 0 : row.getStep());
			dto.setDecision(row.getDecision());
			dto.setSummary(row.getSummary());
			dto.setLastError(row.getLastError());
			dto.setConfidence(row.getConfidence() == null ? null : row.getConfidence().setScale(0, RoundingMode.HALF_UP).intValue());
			dto.setBiggestRisk(row.getBiggestRisk());
			dto.setEvidenceTags(evidenceTags(row.getEvidenceGate()));
		}
		return dto;
	}

	// The CIO's evidence_gate, saved as JSON ({required_evidence_types, verified_evidence_types, missing_evidence_types, action_gate}), turned into one tag per required
	// evidence type: present when it was verified and used in the debate, missing when the CIO flagged it as required but not yet verified. Null until a report with this field exists.
	private static List<AdvisorEvidenceTagDto> evidenceTags(String evidenceGateJson) {
		if (evidenceGateJson == null || evidenceGateJson.isBlank() || "null".equals(evidenceGateJson)) {
			return null;
		}
		try {
			JsonNode gate = MAPPER.readTree(evidenceGateJson);
			JsonNode required = gate.path("required_evidence_types");
			if (!required.isArray() || required.isEmpty()) {
				return null;
			}
			Set<String> missing = new java.util.HashSet<>();
			for (JsonNode node : gate.path("missing_evidence_types")) {
				missing.add(node.asText());
			}
			List<AdvisorEvidenceTagDto> tags = new ArrayList<>();
			for (JsonNode node : required) {
				AdvisorEvidenceTagDto tag = new AdvisorEvidenceTagDto();
				tag.setLabel(node.asText());
				tag.setPresent(!missing.contains(node.asText()));
				tags.add(tag);
			}
			return tags;
		} catch (Exception e) {
			return null;
		}
	}

	// The saved content is the whole answer of the agent as JSON text; the readable part is its "message".
	private static AdvisorMessageDto message(WealthAdvisorMessageEntity row) {
		AdvisorMessageDto dto = new AdvisorMessageDto();
		dto.setSequenceNo(row.getSequenceNo());
		dto.setRoundNo(row.getRoundNo());
		dto.setSpeaker(row.getSpeaker());
		dto.setMessageType(row.getMessageType());
		dto.setSummary(row.getSummary());
		dto.setPosition(row.getPosition());
		dto.setModel(row.getModel());
		dto.setCreatedAt(row.getCreatedAt());
		String content = row.getContent() == null ? "" : row.getContent();
		String text = content;
		if (content.startsWith("{")) {
			try {
				text = MAPPER.readTree(content).path("message").asText(content);
			} catch (Exception e) {
				text = content;
			}
		}
		dto.setText(text);
		return dto;
	}
}
