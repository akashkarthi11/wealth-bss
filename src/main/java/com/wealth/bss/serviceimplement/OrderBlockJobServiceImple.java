package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthDiscoveryDao;
import com.wealth.bss.common.model.dao.IfWealthOrderBlockDao;
import com.wealth.bss.common.model.dao.IfWealthResearchSourceDao;
import com.wealth.bss.common.model.dao.IfWealthStockListDao;
import com.wealth.bss.common.model.dao.IfWealthUserConnectionDao;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.common.model.entity.WealthDiscoveryStockEntity;
import com.wealth.bss.common.model.entity.WealthOrderBlockScanEntity;
import com.wealth.bss.common.model.entity.WealthResearchSourceEntity;
import com.wealth.bss.common.model.entity.WealthUserConnectionEntity;
import com.wealth.bss.config.AiAgentClient;
import com.wealth.bss.config.AngelOneClient;
import com.wealth.bss.config.AngelOneClient.Bar;
import com.wealth.bss.config.AngelOneClient.Credentials;
import com.wealth.bss.config.NseFilingClient;
import com.wealth.bss.config.YahooClient;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusCacheService;
import com.wealth.bss.serviceinterface.IfDiscover2FinancialsService;
import com.wealth.bss.serviceinterface.IfOrderBlockJobService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.invest.OrderBlockBarDto;
import com.wealth.common.model.dto.invest.OrderBlockResultDto;
import com.wealth.common.model.dto.invest.OrderBlockZoneDto;
import com.wealth.common.model.dto.invest.StockDto;

@Service
public class OrderBlockJobServiceImple implements IfOrderBlockJobService {

	private static final KarthiLogger LOGGER = new KarthiLogger(OrderBlockJobServiceImple.class);
	private static final String DAILY = "ONE_DAY";
	private static final String INTRADAY = "FIFTEEN_MINUTE";
	private static final String KEY_API = "apiKey";
	private static final DateTimeFormatter ASK = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
	// Scans run from 09:30 to 16:15 India time on weekdays (the market is open to 15:30; the last scan sees the closing candles).
	static final int FIRST_MINUTE = 9 * 60 + 30;
	static final int LAST_MINUTE = 16 * 60 + 15;
	static final int SLOT_MINUTES = 15;
	// From here on the day's own candle is final at the sources: the first round after it reads the daily candles once more.
	static final int CLOSE_READ_MINUTE = 15 * 60 + 45;
	private static final int SLOT_LOCK_MINUTES = 14;
	private static final int FIRST_LOCK_HOURS = 20;
	private static final int DAILY_DAYS = 200;
	private static final int INTRADAY_DAYS = 10;
	// After this many shares in a row that Angel One refuses, the scan stops: a throttled Angel One stays shut for a while and more calls only prolong it.
	private static final int STOP_AFTER_FAILURES = 3;
	// A throttled Angel One opens again after a short wait: each time STOP_AFTER_FAILURES refusals come in a row the scan waits COOLDOWN_MILLIS and goes on, at most MAX_PAUSES times in a round.
	private static final int MAX_PAUSES = 6;
	private static final long COOLDOWN_MILLIS = 60_000;
	// The AI agent verifies the best VERIFY_TOP shares once a day from the last VERIFY_BARS daily candles (at least VERIFY_MIN_BARS), and stops after VERIFY_STOP_AFTER refusals in a row.
	private static final int VERIFY_TOP = 10;
	private static final int VERIFY_BARS = 260;
	private static final int VERIFY_MIN_BARS = 60;
	private static final int VERIFY_STOP_AFTER = 2;
	// Nifty 50 on NSE, and how many of its latest daily closes go to the agent (it needs 61 for the 60-day reading).
	private static final String INDEX_TOKEN = "99926000";
	private static final int INDEX_SEND = 120;
	// The score: up to 40 for the two directions agreeing, up to 20 for the block's state, up to 40 for how close the price is to it (none beyond FAR_PCT).
	static final int AGREE_BOTH = 40;
	static final int AGREE_ONE = 20;
	static final int STATE_FRESH = 20;
	static final int STATE_MITIGATED = 10;
	static final int NEAR_POINTS = 40;
	static final double FAR_PCT = 4.0;
	// The Nifty 50 is stored under Yahoo's name for it, which no share can have.
	static final String INDEX_SYMBOL = "^NSEI";
	// 15-minute candles are topped up every round for the shares held, those with a signal and the FRESH_TOP best scores; the rest take turns, each once in FRESH_SPREAD rounds.
	static final int FRESH_TOP = 60;
	static final int FRESH_SPREAD = 4;
	// Stored candles older than what a scan reads, plus this many days, are removed once a day.
	private static final int PRUNE_SLACK_DAYS = 5;
	// After this many refusals in a row from the candle sources, the rest of the round reads the stored candles only.
	static final int QUIET_AFTER_FAILURES = 5;

	private final IfWealthConnectionDao connectionDao;
	private final IfWealthUserConnectionDao userDao;
	private final SettingsCipher cipher;
	private final AngelOneClient angelOne;
	private final IfWealthDiscoveryDao discoveryDao;
	private final IfWealthStockListDao stockListDao;
	private final IfWealthOrderBlockDao scanDao;
	private final IfNexusCacheService nexusCache;
	private final String serviceKey;
	private final Clock clock;
	private final Executor worker;
	private final AtomicBoolean running = new AtomicBoolean(false);
	private final ObjectMapper mapper = new ObjectMapper();
	private AiAgentClient agent;
	private YahooClient yahoo;
	// Yahoo's address while a scan runs; null when Yahoo is not set up. Daily candles come from it when Angel One refuses or does not sign in.
	volatile String yahooBase;
	private IfDiscover2FinancialsService financials;
	private IfWealthResearchSourceDao sourceDao;
	// The Angel One token of each share and its daily candles (read once a day from the stored candles and topped up), kept in memory.
	private final Map<String, String> tokens = new ConcurrentHashMap<>();
	final Map<String, DailyKept> daily = new ConcurrentHashMap<>();
	// The Nifty 50 daily closes (asked once a day), sent with every check so the agent can measure a share's 60-day strength against the market.
	volatile IndexKept index;
	long cooldownMillis = COOLDOWN_MILLIS;
	// Set when Angel One refuses candles as too fast and Yahoo is there: the rest of that round asks Yahoo only, and the next round tries Angel One once again.
	boolean candlesRefused;
	// This round only: refusals in a row and whether the sources are left alone, whether the candle store failed (the round then works as if nothing were stored), and how many source calls were made.
	private int fetchFailures;
	boolean sourcesQuiet;
	private boolean storeDown;
	int sourceCalls;
	private LocalDate prunedOn;

	// Angel One as signed in for this round.
	record Angel(String baseUrl, Credentials login, String token) {
	}

	// What a source gave, and which source.
	record Fetched(List<Bar> bars, String source) {
	}

	// A share's daily candles; fresh is false when no source topped them up, so they are not kept for the day and the next round asks again.
	record Daily(List<Bar> bars, boolean fresh) {
	}

	record IndexKept(LocalDate day, List<BigDecimal> closes) {
	}

	// afterClose is true when the candles were read once the session was over, so the day's own candle is final.
	record DailyKept(LocalDate day, List<Bar> bars, OrderBlockResultDto weekly, boolean afterClose) {
		DailyKept(LocalDate day, List<Bar> bars, OrderBlockResultDto weekly) {
			this(day, bars, weekly, false);
		}

		// The newest day whose candle is final; null when there is none.
		String closedDay() {
			String today = day.toString();
			for (int i = bars.size() - 1; i >= 0; i--) {
				String time = bars.get(i).time();
				int order = time.length() < 10 ? 1 : time.substring(0, 10).compareTo(today);
				if (order < 0 || (order == 0 && afterClose)) {
					return time.substring(0, 10);
				}
			}
			return null;
		}
	}

	@Autowired
	public OrderBlockJobServiceImple(IfWealthConnectionDao connectionDao, IfWealthUserConnectionDao userDao, SettingsCipher cipher, AngelOneClient angelOne, IfWealthDiscoveryDao discoveryDao, IfWealthStockListDao stockListDao,
			IfWealthOrderBlockDao scanDao, IfNexusCacheService nexusCache, @Value("${WEALTH_SERVICE_KEY:}") String serviceKey) {
		this(connectionDao, userDao, cipher, angelOne, discoveryDao, stockListDao, scanDao, nexusCache, serviceKey, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)),
				Executors.newSingleThreadExecutor(runnable -> {
					Thread thread = new Thread(runnable, "order-block-scan");
					thread.setDaemon(true);
					return thread;
				}));
	}

	OrderBlockJobServiceImple(IfWealthConnectionDao connectionDao, IfWealthUserConnectionDao userDao, SettingsCipher cipher, AngelOneClient angelOne, IfWealthDiscoveryDao discoveryDao, IfWealthStockListDao stockListDao,
			IfWealthOrderBlockDao scanDao, IfNexusCacheService nexusCache, String serviceKey, Clock clock, Executor worker) {
		this.connectionDao = connectionDao;
		this.userDao = userDao;
		this.cipher = cipher;
		this.angelOne = angelOne;
		this.discoveryDao = discoveryDao;
		this.stockListDao = stockListDao;
		this.scanDao = scanDao;
		this.nexusCache = nexusCache;
		this.serviceKey = serviceKey == null ? "" : serviceKey;
		this.clock = clock;
		this.worker = worker;
	}

	// Optional: without Yahoo (tests) a refusal from Angel One is final for that share.
	@Autowired(required = false)
	void setYahoo(YahooClient yahoo) {
		this.yahoo = yahoo;
	}

	// Optional: without the AI agent client (tests) nothing is verified.
	@Autowired(required = false)
	void setAgent(AiAgentClient agent) {
		this.agent = agent;
	}

	// Optional: with the filed-results reader and the stored evidence the agent also reads the share's fundamentals; without them (tests) the check is technical only.
	@Autowired(required = false)
	void setFundamentals(IfDiscover2FinancialsService financials, IfWealthResearchSourceDao sourceDao) {
		this.financials = financials;
		this.sourceDao = sourceDao;
	}

	@Override
	public int runDue(String presentedKey) {
		if (serviceKey.isEmpty() || presentedKey == null
				|| !MessageDigest.isEqual(serviceKey.getBytes(StandardCharsets.UTF_8), presentedKey.getBytes(StandardCharsets.UTF_8))) {
			throw new KarthiException(BaseError.SERVICE_KEY_REJECTED);
		}
		ZonedDateTime time = ZonedDateTime.now(clock);
		int minute = time.getHour() * 60 + time.getMinute();
		boolean weekday = time.getDayOfWeek() != DayOfWeek.SATURDAY && time.getDayOfWeek() != DayOfWeek.SUNDAY;
		// One scan per 15-minute slot: the lock of the slot is taken once, so a restart or a second instance does not scan it again.
		if (weekday && minute >= FIRST_MINUTE && minute <= LAST_MINUTE
				&& nexusCache.tryLock(WealthServiceConstants.ORDER_BLOCK_LOCK_PREFIX + time.toLocalDate() + "-" + minute / SLOT_MINUTES, Duration.ofMinutes(SLOT_LOCK_MINUTES))) {
			worker.execute(this::runOnce);
			return 1;
		}
		// Nothing stored yet (first start, a weekend): one scan of the last session so the page is not empty.
		if (scanDao.count() == 0 && nexusCache.tryLock(WealthServiceConstants.ORDER_BLOCK_LOCK_PREFIX + time.toLocalDate() + "-first", Duration.ofHours(FIRST_LOCK_HOURS))) {
			worker.execute(this::runOnce);
			return 1;
		}
		return 0;
	}

	void runOnce() {
		if (!running.compareAndSet(false, true)) {
			LOGGER.info("Order block scan skipped, the previous one is still running");
			return;
		}
		try {
			scanAll();
		} catch (RuntimeException e) {
			LOGGER.warn("Order block scan stopped (" + e.getClass().getSimpleName() + ")");
		} finally {
			running.set(false);
		}
	}

	// One sign-in with the first enabled user login for Angel One (the provider row must be on and have its address), then for each share of the list: its daily and 15-minute candles from the stored ones,
	// asking a source only for what is newer. Each share is on its own.
	// The shares held come first, so a round cut short by refusals still covers them; then the index list without the ones already named.
	List<WealthDiscoveryStockEntity> scanOrder() {
		List<WealthDiscoveryStockEntity> order = new java.util.ArrayList<>(discoveryDao.findHeldShares());
		java.util.Set<String> named = new java.util.HashSet<>();
		order.forEach(stock -> named.add(stock.getSymbol()));
		discoveryDao.findIndexUniverse().stream().filter(stock -> !named.contains(stock.getSymbol())).forEach(order::add);
		return order;
	}

	private void scanAll() {
		List<WealthConnectionEntity> connections = connectionDao.findAll();
		WealthConnectionEntity row = connections.stream().filter(r -> WealthServiceConstants.BROKER_ANGEL_ONE.equals(r.getProvider())).findFirst().orElse(null);
		WealthConnectionEntity yahooRow = yahoo == null ? null : connections.stream().filter(r -> WealthServiceConstants.PRICE_SOURCE_YAHOO.equals(r.getProvider()) && r.isEnabled() && r.getBaseUrl() != null && !r.getBaseUrl().isBlank()).findFirst().orElse(null);
		yahooBase = yahooRow == null ? null : yahooRow.getBaseUrl();
		String baseUrl = null;
		Credentials login = null;
		String token = null;
		if (row == null || !row.isEnabled() || row.getBaseUrl() == null || row.getBaseUrl().isBlank()) {
			LOGGER.warn("Order block scan: Angel One is not set up");
		} else {
			login = firstLogin();
			if (login == null) {
				LOGGER.warn("Order block scan: no user has a complete Angel One login");
			} else {
				baseUrl = row.getBaseUrl();
				try {
					OrderBlockServiceImple.pace();
					token = angelOne.login(baseUrl, login);
				} catch (IllegalStateException e) {
					LOGGER.warn("Order block scan: Angel One did not sign in: " + e.getMessage());
				}
			}
		}
		if (token == null && yahooBase == null) {
			LOGGER.warn("Order block scan not started: no Angel One sign-in and no Yahoo");
			return;
		}
		if (token == null) {
			LOGGER.warn("Order block scan runs on Yahoo's candles alone");
		}
		List<WealthDiscoveryStockEntity> universe = scanOrder();
		ZonedDateTime now = ZonedDateTime.now(clock);
		Angel angel = token == null ? null : new Angel(baseUrl, login, token);
		int stored = 0;
		int failed = 0;
		int skipped = 0;
		int inARow = 0;
		int pauses = 0;
		candlesRefused = false;
		sourcesQuiet = false;
		storeDown = false;
		fetchFailures = 0;
		sourceCalls = 0;
		prune(now);
		Set<String> fresh = freshThisRound(universe, now);
		try {
			loadTopCandles(baseUrl, login, token, now);
		} catch (RuntimeException e) {
			LOGGER.warn("Order block candles of the top shares could not be read first (" + e.getClass().getSimpleName() + ")");
		}
		for (WealthDiscoveryStockEntity stock : universe) {
			try {
				DailyKept kept = dailyCandles(stock.getSymbol(), now, angel);
				List<Bar> quarters = quarterCandles(stock.getSymbol(), now, angel, fresh.contains(stock.getSymbol()));
				WealthOrderBlockScanEntity scan = summarise(stock.getSymbol(), stock.getName(), stock.getIndustry(), OrderBlockServiceImple.analyse(stock.getSymbol(), DAILY, kept.bars()),
						OrderBlockServiceImple.analyse(stock.getSymbol(), INTRADAY, quarters), kept.weekly(), kept.closedDay());
				inARow = 0;
				if (scan == null) {
					skipped++;
					continue;
				}
				scan.setActor(WealthServiceConstants.ACTOR_CRON);
				scanDao.upsert(scan);
				stored++;
			} catch (IllegalStateException e) {
				failed++;
				inARow++;
				if (inARow >= STOP_AFTER_FAILURES) {
					if (pauses >= MAX_PAUSES) {
						LOGGER.warn("Order block scan stopped after " + inARow + " refusals in a row and " + pauses + " pauses: " + e.getMessage());
						break;
					}
					pauses++;
					LOGGER.warn("Order block scan pauses " + cooldownMillis / 1000 + " s after " + inARow + " refusals in a row (" + pauses + "/" + MAX_PAUSES + "): " + e.getMessage());
					cooldown();
					inARow = 0;
					sourcesQuiet = false;
					fetchFailures = 0;
				}
			}
		}
		LOGGER.info("Order block scan done | shares=" + universe.size() + " stored=" + stored + " skipped=" + skipped + " failed=" + failed + " asked=" + sourceCalls);
		loadIndex(baseUrl, login, token, now);
		try {
			verifyTop(now);
		} catch (RuntimeException e) {
			LOGGER.warn("Order block verification stopped (" + e.getClass().getSimpleName() + ")");
		}
		try {
			resolveChecks();
		} catch (RuntimeException e) {
			LOGGER.warn("Order block outcomes could not be filled in (" + e.getClass().getSimpleName() + ")");
		}
	}


	// The AI agent checks the ten best-scored shares once a day: it picks indicators computed from the daily candles and gives a verdict inside the limits a replay of past blocks sets, with its rationale.
	// A failure never touches the scan; two refusals in a row stop it for this round.
	void verifyTop(ZonedDateTime now) {
		if (agent == null) {
			return;
		}
		WealthConnectionEntity row = connectionDao.findAll().stream().filter(r -> WealthServiceConstants.AI_AGENT_PROVIDER.equals(r.getProvider()) && r.isEnabled() && r.getCredentialEnc() != null
				&& r.getBaseUrl() != null && !r.getBaseUrl().isBlank()).findFirst().orElse(null);
		if (row == null) {
			return;
		}
		String secret = cipher.decrypt(row.getCredentialEnc());
		String today = now.toLocalDate().toString();
		int position = 0;
		int saved = 0;
		int inARow = 0;
		boolean nseAnswers = true;
		for (WealthOrderBlockScanEntity scan : scanDao.findAll()) {
			if (position++ >= VERIFY_TOP || inARow >= VERIFY_STOP_AFTER) {
				break;
			}
			DailyKept kept = daily.get(scan.getSymbol());
			if (today.equals(scan.getAiVerifiedOn()) || kept == null || kept.bars().size() < VERIFY_MIN_BARS) {
				continue;
			}
			try {
				ObjectNode request = verifyRequest(scan, kept.bars());
				nseAnswers = nseAnswers && refreshHistory(scan);
				ObjectNode fundamentals = fundamentals(scan.getSymbol());
				if (fundamentals != null) {
					request.set("fundamentals", fundamentals);
				}
				JsonNode answer = agent.verifyOrderBlock(row.getBaseUrl(), secret, request);
				String verdict = answer.path("verdict").asText("");
				if (verdict.isBlank()) {
					throw new AiAgentClient.AgentFailure("BAD_RESPONSE", 0);
				}
				ObjectNode detail = mapper.createObjectNode();
				detail.set("indicators", answer.path("indicators"));
				detail.set("risks", answer.path("risks"));
				// What a replay of past blocks found for setups like this one, and where this setup stops holding: worked out by the agent's code, not by the model.
				if (answer.path("tested").isObject()) {
					detail.set("tested", answer.path("tested"));
				}
				if (answer.path("levels").isObject()) {
					detail.set("levels", answer.path("levels"));
				}
				// What the filed results, the promoter holding and the coming events say about the business: also worked out by the agent's code from what was sent here.
				if (answer.path("fundamentals").isObject()) {
					detail.set("fundamentals", answer.path("fundamentals"));
				}
				// The chart patterns found on the candles (recent, good quality only) and their rating, worked out by the agent's code.
				if (answer.path("patterns").isObject()) {
					detail.set("patterns", answer.path("patterns"));
				}
				scanDao.saveVerdict(scan.getSymbol(), verdict, answer.path("confidence").asInt(0), answer.path("rationale").asText(""), detail.toString(), answer.path("model").asText(""), today);
				recordCheck(scan, answer, verdict, today);
				saved++;
				inARow = 0;
			} catch (AiAgentClient.AgentFailure e) {
				inARow++;
				LOGGER.warn("Order block verification refused: " + e.getCode());
			}
		}
		LOGGER.info("Order block verification done | verified=" + saved);
	}

	void cooldown() {
		try {
			Thread.sleep(cooldownMillis);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	// Before the long walk through the list, the daily candles of the best-scored shares still to be checked today are read first, so a round cut short still lets the check run. With Angel One
	// alone a refusal is retried once after a pause; with Yahoo behind it there is nothing to wait for.
	void loadTopCandles(String baseUrl, Credentials login, String token, ZonedDateTime now) {
		Angel angel = token == null ? null : new Angel(baseUrl, login, token);
		String today = now.toLocalDate().toString();
		int position = 0;
		int inARow = 0;
		for (WealthOrderBlockScanEntity scan : scanDao.findAll()) {
			if (position++ >= VERIFY_TOP || inARow >= VERIFY_STOP_AFTER) {
				break;
			}
			DailyKept kept = daily.get(scan.getSymbol());
			if (today.equals(scan.getAiVerifiedOn()) || (kept != null && kept.day().equals(now.toLocalDate()))) {
				continue;
			}
			boolean loaded = false;
			for (int attempt = 0; attempt < 2 && !loaded; attempt++) {
				try {
					dailyCandles(scan.getSymbol(), now, angel);
					loaded = true;
				} catch (IllegalStateException e) {
					if (yahooBase != null) {
						break;
					}
					if (attempt == 0) {
						LOGGER.warn("Order block candles of a top share refused, pausing | symbol=" + scan.getSymbol() + ": " + e.getMessage());
						cooldown();
					}
				}
			}
			inARow = loaded ? 0 : inARow + 1;
		}
	}

	// Keeps what was said and the price at that moment, so the result can be filled in 10 trading days later. Never stops a check.
	private void recordCheck(WealthOrderBlockScanEntity scan, JsonNode answer, String verdict, String today) {
		String bias = scan.getBiasDay();
		if (scan.getLastPrice() == null || !("bullish".equals(bias) || "bearish".equals(bias))) {
			return;
		}
		try {
			JsonNode fundamentals = answer.path("fundamentals");
			String business = fundamentals.path("available").asBoolean(false) ? fundamentals.path("business").asText(null) : null;
			String fit = fundamentals.path("available").asBoolean(false) ? fundamentals.path("fit").asText(null) : null;
			scanDao.recordCheck(scan.getSymbol(), today, bias, verdict, answer.path("confidence").asInt(0), answer.path("tested").path("group").asText(null), business, fit, scan.getLastPrice(),
					scan.getZoneLow(), scan.getZoneHigh());
		} catch (RuntimeException e) {
			LOGGER.warn("The order block check could not be kept for the outcome record | symbol=" + scan.getSymbol() + " (" + e.getClass().getSimpleName() + ")");
		}
	}

	// Fills in the result of every open check that is HORIZON trading days old, from the daily candles kept for the share: the close that many candles after the check day, and the best and worst
	// close on the way, all in the direction of the setup. A share with no kept candles, or too few after the check, waits for a later scan.
	void resolveChecks() {
		for (IfWealthOrderBlockDao.OpenCheck open : scanDao.findOpenChecks()) {
			DailyKept kept = daily.get(open.symbol());
			if (kept == null || open.basePrice() == null || open.basePrice().signum() <= 0) {
				continue;
			}
			List<Bar> bars = kept.bars();
			int start = -1;
			for (int i = 0; i < bars.size(); i++) {
				if (bars.get(i).time().substring(0, 10).compareTo(open.checkedOn()) <= 0) {
					start = i;
				} else {
					break;
				}
			}
			if (start < 0 || start + open.horizonDays() >= bars.size()) {
				continue;
			}
			double sign = "bearish".equals(open.bias()) ? -1 : 1;
			double base = open.basePrice().doubleValue();
			double best = -1e9;
			double worst = 1e9;
			double last = 0;
			for (int i = start + 1; i <= start + open.horizonDays(); i++) {
				last = sign * (bars.get(i).close().doubleValue() - base) / base * 100;
				best = Math.max(best, last);
				worst = Math.min(worst, last);
			}
			Bar end = bars.get(start + open.horizonDays());
			scanDao.resolveCheck(open.id(), end.time().substring(0, 10), end.close().setScale(2, RoundingMode.HALF_UP), pct(last), pct(best), pct(worst), last > 0);
		}
	}

	private static BigDecimal pct(double value) {
		return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
	}

	// The index's daily closes once a day, stored and topped up like a share's. When no source tops them up the stored ones serve this round and the next round asks again; with none at all the checks
	// go on without the strength reading.
	void loadIndex(String baseUrl, Credentials login, String token, ZonedDateTime now) {
		IndexKept kept = index;
		if (kept != null && kept.day().equals(now.toLocalDate())) {
			return;
		}
		try {
			Daily all = storedDaily(INDEX_SYMBOL, now, token == null ? null : new Angel(baseUrl, login, token));
			String since = now.minusDays(DAILY_DAYS).toLocalDate().toString();
			List<BigDecimal> closes = all.bars().stream().filter(bar -> bar.time().compareTo(since) >= 0).map(Bar::close).filter(close -> close != null && close.signum() > 0).toList();
			if (closes.size() > VERIFY_MIN_BARS) {
				index = new IndexKept(all.fresh() ? now.toLocalDate() : now.toLocalDate().minusDays(1), closes);
			}
		} catch (RuntimeException e) {
			LOGGER.warn("The index candles could not be read for the order block checks (" + e.getClass().getSimpleName() + ")");
		}
	}

	// The share's filed results are read from NSE once per new filing, so the agent has the quarters to compare. false when NSE is not answering: the rest of the round then uses what is stored.
	// A failure here never stops the check.
	private boolean refreshHistory(WealthOrderBlockScanEntity scan) {
		if (financials == null) {
			return true;
		}
		try {
			LOGGER.info("Filed results history before an order block check | symbol=" + scan.getSymbol() + " result=" + financials.collect(scan.getSymbol(), scan.getLastPrice()));
			return true;
		} catch (NseFilingClient.NotFound e) {
			return true;
		} catch (RuntimeException e) {
			LOGGER.warn("The filed results history could not be read before an order block check | symbol=" + scan.getSymbol() + " (" + e.getClass().getSimpleName() + ")");
			return !(e instanceof NseFilingClient.Unavailable);
		}
	}

	// What is stored for the share: the filed results history, the newest shareholding pattern and the board meetings NSE lists. null when nothing is stored or the read fails: the check is then technical only.
	ObjectNode fundamentals(String symbol) {
		if (sourceDao == null) {
			return null;
		}
		try {
			ObjectNode out = mapper.createObjectNode();
			ArrayNode meetings = mapper.createArrayNode();
			for (WealthResearchSourceEntity source : sourceDao.findPackSources(symbol)) {
				ObjectNode evidence = Discover2JobServiceImple.parseObject(source.getEvidence());
				String type = source.getSourceType();
				if (Discover2FinancialsServiceImple.TYPE.equals(type) && !out.has("history") && evidence.path("periods").isArray()) {
					ObjectNode history = out.putObject("history");
					history.put("basis", evidence.path("basis").asText(""));
					history.set("periods", evidence.path("periods"));
				} else if (WealthServiceConstants.SOURCE_TYPE_SHAREHOLDING.equals(type) && !out.has("shareholding") && evidence.path("last_quarters").isArray()) {
					ObjectNode holding = out.putObject("shareholding");
					holding.set("last_quarters", evidence.path("last_quarters"));
					if (evidence.path("promoter_shares_pledged").isBoolean()) {
						holding.put("promoter_shares_pledged", evidence.path("promoter_shares_pledged").asBoolean());
					}
				} else if (WealthServiceConstants.SOURCE_TYPE_BOARD_MEETING.equals(type) && !evidence.path("meeting_date").asText("").isBlank()) {
					ObjectNode meeting = meetings.addObject();
					meeting.put("meeting_date", evidence.path("meeting_date").asText(""));
					meeting.put("purpose", evidence.path("purpose").asText(""));
				}
			}
			if (!meetings.isEmpty()) {
				out.set("board_meetings", meetings);
			}
			return out.isEmpty() ? null : out;
		} catch (RuntimeException e) {
			LOGGER.warn("The stored fundamentals could not be read for an order block check | symbol=" + symbol + " (" + e.getClass().getSimpleName() + ")");
			return null;
		}
	}

	ObjectNode verifyRequest(WealthOrderBlockScanEntity scan, List<Bar> days) {
		ObjectNode request = mapper.createObjectNode();
		request.put("symbol", scan.getSymbol());
		request.put("name", scan.getName());
		request.put("sector", scan.getIndustry());
		ArrayNode bars = request.putArray("bars");
		for (Bar bar : days.subList(Math.max(0, days.size() - VERIFY_BARS), days.size())) {
			ObjectNode b = bars.addObject();
			b.put("time", bar.time());
			b.put("open", bar.open());
			b.put("high", bar.high());
			b.put("low", bar.low());
			b.put("close", bar.close());
			b.put("volume", bar.volume());
		}
		IndexKept market = index;
		if (market != null) {
			ArrayNode closes = request.putArray("indexCloses");
			for (BigDecimal close : market.closes().subList(Math.max(0, market.closes().size() - INDEX_SEND), market.closes().size())) {
				closes.add(close);
			}
		}
		ObjectNode facts = request.putObject("facts");
		facts.put("bias", scan.getBiasDay());
		facts.put("label", scan.getLabel());
		facts.put("zoneType", scan.getZoneType());
		facts.put("zoneState", scan.getZoneState());
		facts.put("weekBias", scan.getWeekBias());
		facts.put("score", scan.getScore());
		facts.put("zoneLow", scan.getZoneLow());
		facts.put("zoneHigh", scan.getZoneHigh());
		facts.put("zoneDistancePct", scan.getZoneDistancePct());
		facts.put("lastPrice", scan.getLastPrice());
		facts.put("changePct", scan.getChangePct());
		facts.put("atrPct", scan.getAtrPct());
		return request;
	}
	// The first enabled user connection whose saved login is complete; null when none.
	private Credentials firstLogin() {
		for (WealthUserConnectionEntity own : userDao.findByProvider(WealthServiceConstants.BROKER_ANGEL_ONE)) {
			if (own.getCredentialEnc() == null) {
				continue;
			}
			try {
				Map<String, String> values = angelOne.readExtra(cipher.decrypt(own.getCredentialEnc()));
				Credentials login = angelOne.credentials(values.get(KEY_API), values);
				if (login.complete()) {
					return login;
				}
			} catch (RuntimeException e) {
				// this user's saved login cannot be read: try the next one
			}
		}
		return null;
	}

	// The token of a NSE share from the stock list (Angel One's instrument master); Angel One's own search when the list has none.
	private String tokenOf(String baseUrl, Credentials login, String accessToken, String symbol) {
		String kept = tokens.get(symbol);
		if (kept != null) {
			return kept;
		}
		for (StockDto stock : stockListDao.search(WealthServiceConstants.EXCHANGE_NSE, symbol + "%", "% " + symbol + "%", symbol, 5)) {
			String listed = stock.getSymbol() == null ? "" : stock.getSymbol().toUpperCase();
			if (stock.getToken() != null && !stock.getToken().isBlank() && (listed.equals(symbol) || listed.equals(symbol + "-EQ"))) {
				tokens.put(symbol, stock.getToken());
				return stock.getToken();
			}
		}
		OrderBlockServiceImple.pace();
		String found = angelOne.shareToken(baseUrl, login, accessToken, WealthServiceConstants.EXCHANGE_NSE, symbol);
		if (found != null) {
			tokens.put(symbol, found);
		}
		return found;
	}

	// The shares whose 15-minute candles are topped up this round: those held, those with a signal, the FRESH_TOP best scores, and this round's turn of the rest.
	Set<String> freshThisRound(List<WealthDiscoveryStockEntity> universe, ZonedDateTime now) {
		Set<String> fresh = new HashSet<>();
		discoveryDao.findHeldShares().forEach(stock -> fresh.add(stock.getSymbol()));
		int position = 0;
		for (WealthOrderBlockScanEntity scan : scanDao.findAll()) {
			if (position++ < FRESH_TOP || scan.getSignal() != null) {
				fresh.add(scan.getSymbol());
			}
		}
		int turn = (now.getHour() * 60 + now.getMinute()) / SLOT_MINUTES % FRESH_SPREAD;
		universe.stream().map(WealthDiscoveryStockEntity::getSymbol).filter(symbol -> Math.floorMod(symbol.hashCode(), FRESH_SPREAD) == turn).forEach(fresh::add);
		return fresh;
	}

	// The share's daily candles for today's rounds: the last DAILY_DAYS days as they are, the whole stored run built into weekly candles for the long-term blocks. Kept in memory for the day once a source
	// topped them up, and read once more after the close. IllegalStateException when there are none at all, so the share counts as failed.
	DailyKept dailyCandles(String symbol, ZonedDateTime now, Angel angel) {
		boolean afterClose = now.getHour() * 60 + now.getMinute() >= CLOSE_READ_MINUTE;
		DailyKept kept = daily.get(symbol);
		if (kept != null && kept.day().equals(now.toLocalDate()) && (kept.afterClose() || !afterClose)) {
			return kept;
		}
		Daily all = storedDaily(symbol, now, angel);
		if (all.bars().isEmpty()) {
			throw new IllegalStateException("No daily candles for " + symbol);
		}
		String since = now.minusDays(DAILY_DAYS).toLocalDate().toString();
		List<Bar> recent = all.bars().stream().filter(bar -> bar.time().length() >= 10 && bar.time().substring(0, 10).compareTo(since) >= 0).toList();
		DailyKept fresh = new DailyKept(now.toLocalDate(), recent, OrderBlockServiceImple.analyse(symbol, OrderBlockServiceImple.WEEKLY, OrderBlockServiceImple.aggregate(all.bars(), false)), afterClose && all.fresh());
		if (all.fresh()) {
			daily.put(symbol, fresh);
		}
		return fresh;
	}

	// About five years of daily candles of one share (or the index): the stored ones, and from a source only the days after the last stored one (all of them the first time), which are then stored too.
	// With stored candles a refusal is not a failure: they stand.
	Daily storedDaily(String symbol, ZonedDateTime now, Angel angel) {
		LocalDate first = now.toLocalDate().minusDays(OrderBlockServiceImple.LONG_DAYS);
		List<Bar> stored = stored(symbol, DAILY, first);
		if (stored.isEmpty()) {
			Fetched whole = fetch(symbol, DAILY, first, now, angel);
			save(symbol, DAILY, whole, now);
			return new Daily(whole.bars(), true);
		}
		try {
			Fetched tail = fetch(symbol, DAILY, OrderBlockServiceImple.dayOf(stored.get(stored.size() - 1)).minusDays(OrderBlockServiceImple.OVERLAP_DAYS), now, angel);
			if (OrderBlockServiceImple.repriced(stored, tail.bars(), OrderBlockServiceImple.REPRICED_PCT)) {
				LOGGER.info("Order block candles were re-priced by the source, the history is taken again | symbol=" + symbol);
				Fetched whole = fetch(symbol, DAILY, first, now, angel);
				forget(symbol);
				save(symbol, DAILY, whole, now);
				return new Daily(whole.bars(), true);
			}
			save(symbol, DAILY, tail, now);
			return new Daily(OrderBlockServiceImple.merge(stored, tail.bars()), true);
		} catch (IllegalStateException e) {
			if (!sourcesQuiet) {
				LOGGER.warn("Order block daily candles not topped up, the stored ones stand | symbol=" + symbol + ": " + e.getMessage());
			}
			return new Daily(stored, false);
		}
	}

	// The share's 15-minute candles of the last INTRADAY_DAYS days: the stored ones, topped up from the last stored day on when it is the share's turn this round or nothing is stored. A refusal leaves
	// the stored ones (or none: the share is then scored from its daily candles alone).
	List<Bar> quarterCandles(String symbol, ZonedDateTime now, Angel angel, boolean topUp) {
		LocalDate first = now.toLocalDate().minusDays(INTRADAY_DAYS);
		List<Bar> stored = stored(symbol, INTRADAY, first);
		if (!topUp && !stored.isEmpty()) {
			return stored;
		}
		try {
			Fetched tail = fetch(symbol, INTRADAY, stored.isEmpty() ? first : OrderBlockServiceImple.dayOf(stored.get(stored.size() - 1)), now, angel);
			if (OrderBlockServiceImple.repriced(stored, tail.bars(), OrderBlockServiceImple.REPRICED_PCT)) {
				Fetched whole = fetch(symbol, INTRADAY, first, now, angel);
				forget(symbol);
				save(symbol, INTRADAY, whole, now);
				return whole.bars();
			}
			save(symbol, INTRADAY, tail, now);
			return OrderBlockServiceImple.merge(stored, tail.bars());
		} catch (IllegalStateException e) {
			if (!sourcesQuiet) {
				LOGGER.warn("Order block 15-minute candles not topped up | symbol=" + symbol + ": " + e.getMessage());
			}
			return stored;
		}
	}

	// Candles of one share (or the index) from a day to now, from the source that answers. After QUIET_AFTER_FAILURES refusals in a row the sources are left alone for the rest of the round.
	Fetched fetch(String symbol, String timeframe, LocalDate from, ZonedDateTime now, Angel angel) {
		if (sourcesQuiet) {
			throw new IllegalStateException("the candle sources are left alone for the rest of this round");
		}
		try {
			Fetched fetched = fetchOnce(symbol, timeframe, from, now, angel);
			fetchFailures = 0;
			return fetched;
		} catch (IllegalStateException e) {
			if (++fetchFailures >= QUIET_AFTER_FAILURES) {
				sourcesQuiet = true;
				LOGGER.warn("Order block scan: " + fetchFailures + " candle refusals in a row, the rest of this round reads the stored candles only");
			}
			throw e;
		}
	}

	// Angel One when it is signed in, lists the share and has not refused as too fast this round; else Yahoo. IllegalStateException when neither gives the candles.
	private Fetched fetchOnce(String symbol, String timeframe, LocalDate from, ZonedDateTime now, Angel angel) {
		boolean isIndex = INDEX_SYMBOL.equals(symbol);
		if (angel != null && !candlesRefused) {
			try {
				String symbolToken = isIndex ? INDEX_TOKEN : tokenOf(angel.baseUrl(), angel.login(), angel.token(), symbol);
				if (symbolToken != null) {
					OrderBlockServiceImple.pace();
					sourceCalls++;
					return new Fetched(angelOne.bars(angel.baseUrl(), angel.login(), angel.token(), WealthServiceConstants.EXCHANGE_NSE, symbolToken, timeframe, from.atTime(9, 15).format(ASK), now.format(ASK)),
							WealthServiceConstants.BROKER_ANGEL_ONE);
				}
			} catch (IllegalStateException e) {
				if (yahooBase == null) {
					throw e;
				}
				candlesRefused = AngelOneClient.slowedDown(e);
				LOGGER.warn("Order block candles from Angel One refused, using Yahoo" + (candlesRefused ? " for the rest of this round" : "") + " | symbol=" + symbol + ": " + e.getMessage());
			}
		}
		if (yahoo == null || yahooBase == null) {
			throw new IllegalStateException("No candle source for " + symbol);
		}
		OrderBlockServiceImple.pace();
		sourceCalls++;
		String name = isIndex ? INDEX_SYMBOL : symbol + WealthServiceConstants.YAHOO_SUFFIX_NSE;
		return new Fetched(DAILY.equals(timeframe) ? yahoo.dailyBars(yahooBase, name, from, now.toLocalDate()) : yahoo.quarterBars(yahooBase, name, from, now.toLocalDate()), WealthServiceConstants.PRICE_SOURCE_YAHOO);
	}

	// The stored candles from a day on. When the store cannot be read (the table is missing, the database is away) the round goes on as if nothing were stored, and the store is not asked again this round.
	private List<Bar> stored(String symbol, String timeframe, LocalDate from) {
		if (storeDown) {
			return List.of();
		}
		try {
			return scanDao.findCandles(symbol, timeframe, from + OrderBlockServiceImple.DAY_START);
		} catch (RuntimeException e) {
			storeDown = true;
			LOGGER.warn("Order block candles could not be read from the store, this round asks the sources for everything (" + e.getClass().getSimpleName() + ")");
			return List.of();
		}
	}

	// Stores the finished candles of what a source gave; the one still being made is used this round and stored once it is over. A failure to store never stops the scan.
	private void save(String symbol, String timeframe, Fetched fetched, ZonedDateTime now) {
		List<Bar> done = storeDown ? List.of() : OrderBlockServiceImple.finished(fetched.bars(), timeframe, now);
		if (done.isEmpty()) {
			return;
		}
		try {
			scanDao.saveCandles(symbol, timeframe, fetched.source(), done);
		} catch (RuntimeException e) {
			LOGGER.warn("Order block candles could not be stored | symbol=" + symbol + " (" + e.getClass().getSimpleName() + ")");
		}
	}

	// A re-priced share starts again: its stored daily and 15-minute candles go, and so do the ones kept in memory.
	private void forget(String symbol) {
		daily.remove(symbol);
		try {
			scanDao.deleteCandles(symbol, DAILY);
			scanDao.deleteCandles(symbol, INTRADAY);
		} catch (RuntimeException e) {
			LOGGER.warn("Order block candles could not be removed | symbol=" + symbol + " (" + e.getClass().getSimpleName() + ")");
		}
	}

	// Once a day the stored candles a scan no longer reads are removed.
	private void prune(ZonedDateTime now) {
		if (now.toLocalDate().equals(prunedOn)) {
			return;
		}
		try {
			int removed = scanDao.pruneCandles(INTRADAY, now.toLocalDate().minusDays(INTRADAY_DAYS + PRUNE_SLACK_DAYS) + OrderBlockServiceImple.DAY_START)
					+ scanDao.pruneCandles(DAILY, now.toLocalDate().minusDays(OrderBlockServiceImple.LONG_DAYS + PRUNE_SLACK_DAYS) + OrderBlockServiceImple.DAY_START);
			prunedOn = now.toLocalDate();
			if (removed > 0) {
				LOGGER.info("Order block candles too old to be read were removed | rows=" + removed);
			}
		} catch (RuntimeException e) {
			LOGGER.warn("Old order block candles could not be removed (" + e.getClass().getSimpleName() + ")");
		}
	}

	// The board row of one share from its daily and 15-minute results; null when neither has candles.
	// Label: both directions the same = that direction; one direction only = that direction; opposite or none = choppy. The nearest block is the closest unspent block of the label's
	// direction on the near side of the price. Support is the closest bullish block at or under the price, resistance the closest bearish block at or over it. Choppy rows score 0.
	static WealthOrderBlockScanEntity summarise(String symbol, String name, String industry, OrderBlockResultDto day, OrderBlockResultDto quarter) {
		return summarise(symbol, name, industry, day, quarter, null);
	}

	static WealthOrderBlockScanEntity summarise(String symbol, String name, String industry, OrderBlockResultDto day, OrderBlockResultDto quarter, OrderBlockResultDto weekly) {
		return summarise(symbol, name, industry, day, quarter, weekly, null);
	}

	// closedDay is the newest day whose daily candle is final. The price is the last 15-minute one while a session runs; once its day is over it is the daily close, the same figure the chart shows.
	static WealthOrderBlockScanEntity summarise(String symbol, String name, String industry, OrderBlockResultDto day, OrderBlockResultDto quarter, OrderBlockResultDto weekly, String closedDay) {
		List<OrderBlockBarDto> dayBars = day.getBars();
		List<OrderBlockBarDto> quarterBars = quarter.getBars();
		if (dayBars.isEmpty() && quarterBars.isEmpty()) {
			return null;
		}
		boolean useQuarter = !quarterBars.isEmpty();
		double price = useQuarter ? quarter.getLastPrice() : day.getLastPrice();
		String priceDay = (useQuarter ? quarterBars.get(quarterBars.size() - 1) : dayBars.get(dayBars.size() - 1)).getTime();
		priceDay = priceDay.length() >= 10 ? priceDay.substring(0, 10) : priceDay;
		if (closedDay != null && useQuarter && closedDay.compareTo(priceDay) >= 0) {
			for (int i = dayBars.size() - 1; i >= 0; i--) {
				if (dayBars.get(i).getTime().startsWith(closedDay)) {
					price = dayBars.get(i).getClose();
					priceDay = closedDay;
					break;
				}
			}
		}
		Double previous = null;
		for (int i = dayBars.size() - 1; i >= 0; i--) {
			String barDay = dayBars.get(i).getTime();
			if (barDay.length() >= 10 && barDay.substring(0, 10).compareTo(priceDay) < 0) {
				previous = dayBars.get(i).getClose();
				break;
			}
		}
		WealthOrderBlockScanEntity scan = new WealthOrderBlockScanEntity();
		scan.setSymbol(symbol);
		scan.setName(name == null ? "" : name);
		scan.setIndustry(industry == null ? "" : industry);
		scan.setLastPrice(money(price));
		scan.setChangePct(previous == null || previous <= 0 ? null : money((price - previous) / previous * 100));
		String biasDay = day.getBias();
		String biasQuarter = quarter.getBias();
		boolean dayHas = !"none".equals(biasDay);
		boolean quarterHas = !"none".equals(biasQuarter);
		String label = "choppy";
		int points = 0;
		if (dayHas && quarterHas && biasDay.equals(biasQuarter)) {
			label = biasDay;
			points = AGREE_BOTH;
		} else if (dayHas && !quarterHas) {
			label = biasDay;
			points = AGREE_ONE;
		} else if (!dayHas && quarterHas) {
			label = biasQuarter;
			points = AGREE_ONE;
		}
		scan.setBiasDay(biasDay);
		scan.setBias15m(biasQuarter);
		scan.setLabel(label);
		List<OrderBlockZoneDto> zones = new java.util.ArrayList<>(day.getZones());
		zones.addAll(quarter.getZones());
		OrderBlockZoneDto support = null;
		double supportGap = Double.MAX_VALUE;
		OrderBlockZoneDto resistance = null;
		double resistanceGap = Double.MAX_VALUE;
		for (OrderBlockZoneDto zone : zones) {
			if ("bullish".equals(zone.getType()) && zone.getLow() <= price && Math.max(0, price - zone.getHigh()) < supportGap) {
				support = zone;
				supportGap = Math.max(0, price - zone.getHigh());
			}
			if ("bearish".equals(zone.getType()) && zone.getHigh() >= price && Math.max(0, zone.getLow() - price) < resistanceGap) {
				resistance = zone;
				resistanceGap = Math.max(0, zone.getLow() - price);
			}
		}
		if (support != null) {
			scan.setSupportLow(money(support.getLow()));
			scan.setSupportHigh(money(support.getHigh()));
		}
		if (resistance != null) {
			scan.setResistanceLow(money(resistance.getLow()));
			scan.setResistanceHigh(money(resistance.getHigh()));
		}
		OrderBlockZoneDto nearest = "bullish".equals(label) ? support : "bearish".equals(label) ? resistance : null;
		if (nearest != null) {
			double gap = "bullish".equals(label) ? supportGap : resistanceGap;
			double distance = price > 0 ? gap / price * 100 : 0;
			scan.setZoneType(nearest.getType());
			scan.setZoneState(nearest.getState());
			scan.setZoneLow(money(nearest.getLow()));
			scan.setZoneHigh(money(nearest.getHigh()));
			scan.setZoneDistancePct(money(distance));
			points += "fresh".equals(nearest.getState()) ? STATE_FRESH : STATE_MITIGATED;
			points += (int) Math.round(Math.max(0, NEAR_POINTS * (1 - distance / FAR_PCT)));
		}
		scan.setScore("choppy".equals(label) ? 0 : Math.min(100, points));
		scan.setAtrPct(atrPct(dayBars, price));
		scan.setSignal(signalOf(label, scan.getScore(), dayBars, day.getZones()));
		longTerm(scan, weekly, price);
		return scan;
	}

	static final int SIGNAL_CANDIDATE_ABOVE = 65;
	static final int SIGNAL_WATCH_FROM = 55;
	static final int SIGNAL_RECENT_BARS = 60;
	static final int SIGNAL_VOLUME_BARS = 20;
	static final double SIGNAL_VOLUME_TIMES = 1.5;

	// The signal of the owner's table: SELL_REVIEW when the close is under a bullish block formed in the last 60 days (support broken); BUY_CONFIRMATION when the latest candle is a recovery up
	// on volume 1.5 times the 20-day average right after the price touched a bullish block and the share is not bearish; otherwise a bullish score above 65 is BUY_CANDIDATE and 55 to 65 is WATCH. null when none applies.
	static String signalOf(String label, int score, List<OrderBlockBarDto> bars, List<OrderBlockZoneDto> zones) {
		if (bars == null || bars.isEmpty()) {
			return null;
		}
		OrderBlockBarDto last = bars.get(bars.size() - 1);
		for (OrderBlockZoneDto zone : zones) {
			if ("bullish".equals(zone.getType()) && zone.getIndex() >= bars.size() - SIGNAL_RECENT_BARS && zone.getLow() > last.getClose()) {
				return "SELL_REVIEW";
			}
		}
		if (!"bearish".equals(label) && recoveredOnVolume(bars, zones)) {
			return "BUY_CONFIRMATION";
		}
		if ("bullish".equals(label) && score > SIGNAL_CANDIDATE_ABOVE) {
			return "BUY_CANDIDATE";
		}
		return "bullish".equals(label) && score >= SIGNAL_WATCH_FROM ? "WATCH" : null;
	}

	private static boolean recoveredOnVolume(List<OrderBlockBarDto> bars, List<OrderBlockZoneDto> zones) {
		int n = bars.size();
		if (n < SIGNAL_VOLUME_BARS + 2) {
			return false;
		}
		OrderBlockBarDto last = bars.get(n - 1);
		double previousClose = bars.get(n - 2).getClose();
		double volumes = 0;
		for (int i = n - 1 - SIGNAL_VOLUME_BARS; i < n - 1; i++) {
			volumes += bars.get(i).getVolume();
		}
		double average = volumes / SIGNAL_VOLUME_BARS;
		if (average <= 0 || last.getClose() <= last.getOpen() || last.getClose() <= previousClose || last.getVolume() < average * SIGNAL_VOLUME_TIMES) {
			return false;
		}
		double lowest = Double.MAX_VALUE;
		for (int i = n - 5; i < n; i++) {
			lowest = Math.min(lowest, bars.get(i).getLow());
		}
		for (OrderBlockZoneDto zone : zones) {
			if ("bullish".equals(zone.getType()) && lowest <= zone.getHigh() * 1.01 && lowest >= zone.getLow() * 0.99) {
				return true;
			}
		}
		return false;
	}

	// The long-term blocks from the weekly candles: the bias and the closest bullish block under the price (support) and bearish block over it (resistance). No score: a replay showed none predicts returns.
	static void longTerm(WealthOrderBlockScanEntity scan, OrderBlockResultDto weekly, double price) {
		if (weekly == null || weekly.getBars() == null || weekly.getBars().isEmpty()) {
			return;
		}
		scan.setWeekBias(weekly.getBias());
		OrderBlockZoneDto support = null;
		double supportGap = Double.MAX_VALUE;
		OrderBlockZoneDto resistance = null;
		double resistanceGap = Double.MAX_VALUE;
		for (OrderBlockZoneDto zone : weekly.getZones()) {
			if ("bullish".equals(zone.getType()) && zone.getLow() <= price && Math.max(0, price - zone.getHigh()) < supportGap) {
				support = zone;
				supportGap = Math.max(0, price - zone.getHigh());
			}
			if ("bearish".equals(zone.getType()) && zone.getHigh() >= price && Math.max(0, zone.getLow() - price) < resistanceGap) {
				resistance = zone;
				resistanceGap = Math.max(0, zone.getLow() - price);
			}
		}
		if (support != null) {
			scan.setWeekSupportLow(money(support.getLow()));
			scan.setWeekSupportHigh(money(support.getHigh()));
			scan.setWeekSupportState(support.getState());
			scan.setWeekSupportDistancePct(money(price > 0 ? supportGap / price * 100 : 0));
		}
		if (resistance != null) {
			scan.setWeekResistanceLow(money(resistance.getLow()));
			scan.setWeekResistanceHigh(money(resistance.getHigh()));
			scan.setWeekResistanceState(resistance.getState());
			scan.setWeekResistanceDistancePct(money(price > 0 ? resistanceGap / price * 100 : 0));
		}
	}

	// Average true range of the last 14 daily candles as a percent of the price; null with fewer than 15 candles.
	static BigDecimal atrPct(List<OrderBlockBarDto> bars, double price) {
		int n = bars.size();
		if (n < 15 || price <= 0) {
			return null;
		}
		double sum = 0;
		for (int i = n - 14; i < n; i++) {
			OrderBlockBarDto bar = bars.get(i);
			double before = bars.get(i - 1).getClose();
			sum += Math.max(bar.getHigh() - bar.getLow(), Math.max(Math.abs(bar.getHigh() - before), Math.abs(bar.getLow() - before)));
		}
		return money(sum / 14 / price * 100);
	}

	private static BigDecimal money(double value) {
		return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
	}
}
