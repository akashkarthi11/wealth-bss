package com.wealth.bss.serviceimplement;

import java.time.Clock;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthOrderBlockDao;
import com.wealth.bss.common.model.dao.IfWealthUserConnectionDao;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.common.model.entity.WealthOrderBlockScanEntity;
import com.wealth.bss.common.model.entity.WealthUserConnectionEntity;
import com.wealth.bss.config.AngelOneClient;
import com.wealth.bss.config.AngelOneClient.Bar;
import com.wealth.bss.config.AngelOneClient.Credentials;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfOrderBlockService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.invest.OrderBlockBarDto;
import com.wealth.common.model.dto.invest.OrderBlockBoardDto;
import com.wealth.common.model.dto.invest.OrderBlockBoardRowDto;
import com.wealth.common.model.dto.invest.OrderBlockRequestDto;
import com.wealth.common.model.dto.invest.OrderBlockResultDto;
import com.wealth.common.model.dto.invest.OrderBlockZoneDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class OrderBlockServiceImple implements IfOrderBlockService {

	private static final KarthiLogger LOGGER = new KarthiLogger(OrderBlockServiceImple.class);
	private static final Pattern SYMBOL = Pattern.compile("^[A-Z0-9&-]{1,30}$");
	private static final String DAILY = "ONE_DAY";
	private static final String INTRADAY = "FIFTEEN_MINUTE";
	static final String WEEKLY = "ONE_WEEK";
	static final String MONTHLY = "ONE_MONTH";
	private static final String KEY_API = "apiKey";
	private static final DateTimeFormatter ASK = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
	// The rules of the detection, one place to change them.
	static final int SWING = 5;
	static final int ATR_LENGTH = 14;
	static final double DISPLACEMENT = 1.5;
	static final int OB_LOOKBACK = 3;
	static final int MAX_ZONES = 6;
	static final int SHOW_BARS = 80;
	private static final int DAILY_DAYS = 200;
	private static final int INTRADAY_DAYS = 10;
	// Weekly and monthly candles are built from about five years of daily ones (Angel One has none of its own).
	static final int LONG_DAYS = 1800;
	// At least this long between two Angel One calls from here, well under its per-second limit.
	private static final long MIN_GAP_MILLIS = 500;

	private final IfRequestContextService requestContextService;
	private final IfWealthConnectionDao connectionDao;
	private final IfWealthUserConnectionDao userDao;
	private final SettingsCipher cipher;
	private final AngelOneClient angelOne;
	private final IfWealthOrderBlockDao scanDao;
	private final Clock clock = Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE));
	// One answer per share and interval, kept until the next candle of that interval starts: two users on one share cost one call.
	private final Map<String, Cached> cache = new ConcurrentHashMap<>();
	private static long lastCall;

	private record Cached(String slot, OrderBlockResultDto result) {
	}

	public OrderBlockServiceImple(IfRequestContextService requestContextService, IfWealthConnectionDao connectionDao, IfWealthUserConnectionDao userDao, SettingsCipher cipher,
			AngelOneClient angelOne, IfWealthOrderBlockDao scanDao) {
		this.requestContextService = requestContextService;
		this.connectionDao = connectionDao;
		this.userDao = userDao;
		this.cipher = cipher;
		this.angelOne = angelOne;
		this.scanDao = scanDao;
	}

	@Override
	public OrderBlockResultDto scan(OrderBlockRequestDto request) {
		String methodName = "scan";
		requestContextService.requireMenu(WealthServiceConstants.MENU_ORDER_BLOCKS);
		String symbol = request == null || request.getSymbol() == null ? "" : request.getSymbol().trim().toUpperCase(Locale.ROOT);
		if (!SYMBOL.matcher(symbol).matches()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String asked = request.getInterval() == null ? "" : request.getInterval().trim().toUpperCase(Locale.ROOT);
		String interval = INTRADAY.equals(asked) || WEEKLY.equals(asked) || MONTHLY.equals(asked) ? asked : DAILY;
		LOGGER.info(WealthServiceConstants.ENTERING + methodName + " | interval=" + interval);
		ZonedDateTime now = ZonedDateTime.now(clock);
		String slot = INTRADAY.equals(interval) ? now.toLocalDate() + "-" + (now.getHour() * 4 + now.getMinute() / 15) : now.toLocalDate().toString();
		String key = symbol + "|" + interval;
		Cached kept = cache.get(key);
		if (kept != null && kept.slot().equals(slot)) {
			return kept.result();
		}
		boolean longTerm = WEEKLY.equals(interval) || MONTHLY.equals(interval);
		List<Bar> bars = fetch(symbol, longTerm ? DAILY : interval, now, longTerm ? LONG_DAYS : -1);
		if (longTerm) {
			bars = aggregate(bars, MONTHLY.equals(interval));
		}
		OrderBlockResultDto result = analyse(symbol, interval, bars);
		cache.put(key, new Cached(slot, result));
		return result;
	}

	@Override
	public OrderBlockBoardDto board() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_ORDER_BLOCKS);
		OrderBlockBoardDto board = new OrderBlockBoardDto();
		List<OrderBlockBoardRowDto> rows = new ArrayList<>();
		String newest = "";
		for (WealthOrderBlockScanEntity scan : scanDao.findAll()) {
			OrderBlockBoardRowDto row = new OrderBlockBoardRowDto();
			row.setSymbol(scan.getSymbol());
			row.setName(scan.getName());
			row.setIndustry(scan.getIndustry());
			row.setLastPrice(number(scan.getLastPrice()));
			row.setChangePct(number(scan.getChangePct()));
			row.setBiasDay(scan.getBiasDay());
			row.setBias15m(scan.getBias15m());
			row.setLabel(scan.getLabel());
			row.setScore(scan.getScore());
			row.setZoneType(scan.getZoneType());
			row.setZoneState(scan.getZoneState());
			row.setZoneLow(number(scan.getZoneLow()));
			row.setZoneHigh(number(scan.getZoneHigh()));
			row.setZoneDistancePct(number(scan.getZoneDistancePct()));
			row.setSupportLow(number(scan.getSupportLow()));
			row.setSupportHigh(number(scan.getSupportHigh()));
			row.setResistanceLow(number(scan.getResistanceLow()));
			row.setResistanceHigh(number(scan.getResistanceHigh()));
			row.setAtrPct(number(scan.getAtrPct()));
			row.setSignal(signalWithEvent(scan.getSignal(), scan.getAiDetail()));
			row.setAiVerdict(scan.getAiVerdict());
			row.setAiConfidence(scan.getAiConfidence());
			row.setAiRationale(scan.getAiRationale());
			row.setAiDetail(scan.getAiDetail());
			row.setAiVerifiedOn(scan.getAiVerifiedOn());
			row.setWeekBias(scan.getWeekBias());
			row.setWeekSupportLow(number(scan.getWeekSupportLow()));
			row.setWeekSupportHigh(number(scan.getWeekSupportHigh()));
			row.setWeekSupportState(scan.getWeekSupportState());
			row.setWeekSupportDistancePct(number(scan.getWeekSupportDistancePct()));
			row.setWeekResistanceLow(number(scan.getWeekResistanceLow()));
			row.setWeekResistanceHigh(number(scan.getWeekResistanceHigh()));
			row.setWeekResistanceState(scan.getWeekResistanceState());
			row.setWeekResistanceDistancePct(number(scan.getWeekResistanceDistancePct()));
			String at = scan.getScannedAt() == null ? "" : scan.getScannedAt().toInstant().toString();
			row.setScannedAt(at);
			if (at.compareTo(newest) > 0) {
				newest = at;
			}
			rows.add(row);
		}
		board.setRows(rows);
		board.setScannedAt(newest);
		return board;
	}

	// BLOCK_BUY replaces a buy-side signal when the AI check's fundamentals read the business as against the setup (weak filed results, a pledge or a bad event); SELL_REVIEW stays.
	static String signalWithEvent(String signal, String aiDetail) {
		if (signal == null || "SELL_REVIEW".equals(signal) || aiDetail == null || aiDetail.isBlank()) {
			return signal;
		}
		try {
			com.fasterxml.jackson.databind.JsonNode fundamentals = new com.fasterxml.jackson.databind.ObjectMapper().readTree(aiDetail).path("fundamentals");
			return fundamentals.path("available").asBoolean(false) && "against".equals(fundamentals.path("fit").asText("")) ? "BLOCK_BUY" : signal;
		} catch (java.io.IOException e) {
			return signal;
		}
	}

	private static Double number(java.math.BigDecimal value) {
		return value == null ? null : value.doubleValue();
	}

	// One sign-in with the user's own Angel One login, the share's token, then one candle call. A refusal is a short message, never a secret.
	private List<Bar> fetch(String symbol, String interval, ZonedDateTime now, int longDays) {
		String userId = RequestHeaderUtil.getUserId();
		if (userId == null || userId.isBlank()) {
			throw new KarthiException(BaseError.PROVIDER_INVALID);
		}
		WealthConnectionEntity provider = connectionDao.findAll().stream().filter(r -> WealthServiceConstants.BROKER_ANGEL_ONE.equals(r.getProvider())).findFirst().orElse(null);
		if (provider == null || !provider.isEnabled() || provider.getBaseUrl() == null || provider.getBaseUrl().isBlank()) {
			throw new KarthiException(BaseError.PROVIDER_NOT_FOUND);
		}
		WealthUserConnectionEntity own = userDao.find(userId, WealthServiceConstants.BROKER_ANGEL_ONE);
		if (own == null) {
			throw new KarthiException(BaseError.CREDENTIALS_INCOMPLETE);
		}
		Map<String, String> values = angelOne.readExtra(cipher.decrypt(own.getCredentialEnc()));
		Credentials login = angelOne.credentials(values.get(KEY_API), values);
		if (!login.complete()) {
			throw new KarthiException(BaseError.CREDENTIALS_INCOMPLETE);
		}
		String baseUrl = provider.getBaseUrl();
		try {
			pace();
			String token = angelOne.login(baseUrl, login);
			pace();
			String symbolToken = angelOne.shareToken(baseUrl, login, token, WealthServiceConstants.EXCHANGE_NSE, symbol);
			if (symbolToken == null) {
				throw new KarthiException(BaseError.INVALID_REQUEST);
			}
			int days = longDays > 0 ? longDays : INTRADAY.equals(interval) ? INTRADAY_DAYS : DAILY_DAYS;
			String from = now.minusDays(days).withHour(9).withMinute(15).format(ASK);
			String to = now.format(ASK);
			pace();
			return angelOne.bars(baseUrl, login, token, WealthServiceConstants.EXCHANGE_NSE, symbolToken, interval, from, to);
		} catch (IllegalStateException e) {
			LOGGER.warn("Angel One candles failed for order blocks: " + e.getMessage());
			throw new KarthiException(BaseError.BROKER_FETCH_FAILED, e);
		}
	}


	// Daily candles (oldest first) into weekly (Monday to Sunday) or monthly ones: first open, highest high, lowest low, last close, summed volume; the time is the first day's.
	static List<Bar> aggregate(List<Bar> days, boolean monthly) {
		List<Bar> out = new ArrayList<>();
		String key = "";
		Bar open = null;
		java.math.BigDecimal high = null;
		java.math.BigDecimal low = null;
		java.math.BigDecimal close = null;
		long volume = 0;
		for (Bar day : days) {
			java.time.LocalDate date = java.time.LocalDate.parse(day.time().substring(0, 10));
			String period = monthly ? date.getYear() + "-" + date.getMonthValue() : date.minusDays(date.getDayOfWeek().getValue() - 1L).toString();
			if (!period.equals(key)) {
				if (open != null) {
					out.add(new Bar(open.time(), open.open(), high, low, close, volume));
				}
				key = period;
				open = day;
				high = day.high();
				low = day.low();
				volume = 0;
			}
			high = high.max(day.high());
			low = low.min(day.low());
			close = day.close();
			volume += day.volume();
		}
		if (open != null) {
			out.add(new Bar(open.time(), open.open(), high, low, close, volume));
		}
		return out;
	}
	// Shared with the scan job, so the chart and the job together stay under the per-second limit.
	static synchronized void pace() {
		long wait = lastCall + MIN_GAP_MILLIS - System.currentTimeMillis();
		if (wait > 0) {
			try {
				Thread.sleep(wait);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
		lastCall = System.currentTimeMillis();
	}

	// Finds the order blocks in the candles: a swing high or low (SWING candles each side) is broken by a close beyond it; the last opposite-colour candle at the start of that move is
	// the block, kept only when the move is at least DISPLACEMENT times the average range (ATR). Bias is the direction of the latest such break.
	static OrderBlockResultDto analyse(String symbol, String interval, List<Bar> bars) {
		OrderBlockResultDto result = new OrderBlockResultDto();
		result.setSymbol(symbol);
		result.setInterval(interval);
		result.setBias("none");
		int n = bars.size();
		int start = Math.max(0, n - SHOW_BARS);
		List<OrderBlockBarDto> shown = new ArrayList<>();
		for (int i = start; i < n; i++) {
			Bar bar = bars.get(i);
			OrderBlockBarDto dto = new OrderBlockBarDto();
			dto.setTime(bar.time());
			dto.setOpen(bar.open().doubleValue());
			dto.setHigh(bar.high().doubleValue());
			dto.setLow(bar.low().doubleValue());
			dto.setClose(bar.close().doubleValue());
			dto.setVolume(bar.volume());
			shown.add(dto);
		}
		result.setBars(shown);
		result.setZones(new ArrayList<>());
		if (n == 0) {
			return result;
		}
		result.setLastPrice(bars.get(n - 1).close().doubleValue());
		result.setAsOf(bars.get(n - 1).time());
		if (n < 2 * SWING + ATR_LENGTH) {
			return result;
		}
		double[] o = new double[n];
		double[] h = new double[n];
		double[] l = new double[n];
		double[] c = new double[n];
		for (int i = 0; i < n; i++) {
			Bar bar = bars.get(i);
			o[i] = bar.open().doubleValue();
			h[i] = bar.high().doubleValue();
			l[i] = bar.low().doubleValue();
			c[i] = bar.close().doubleValue();
		}
		double[] atr = averageRange(h, l, c);
		List<int[]> found = new ArrayList<>();
		List<Boolean> bullish = new ArrayList<>();
		int highAt = -1;
		int lowAt = -1;
		boolean highUsed = true;
		boolean lowUsed = true;
		String bias = "none";
		for (int i = 0; i < n; i++) {
			int j = i - SWING;
			if (j >= SWING) {
				if (isSwingHigh(h, j)) {
					highAt = j;
					highUsed = false;
				}
				if (isSwingLow(l, j)) {
					lowAt = j;
					lowUsed = false;
				}
			}
			if (highAt >= 0 && !highUsed && c[i] > h[highAt]) {
				highUsed = true;
				int low = indexOfLow(l, highAt, i);
				int block = lastColour(o, c, low, false);
				if (block >= 0 && maxOf(h, low, i) - l[low] >= DISPLACEMENT * atr[i]) {
					found.add(new int[] { block, i });
					bullish.add(true);
					bias = "bullish";
				}
			}
			if (lowAt >= 0 && !lowUsed && c[i] < l[lowAt]) {
				lowUsed = true;
				int high = indexOfHigh(h, lowAt, i);
				int block = lastColour(o, c, high, true);
				if (block >= 0 && h[high] - minOf(l, high, i) >= DISPLACEMENT * atr[i]) {
					found.add(new int[] { block, i });
					bullish.add(false);
					bias = "bearish";
				}
			}
		}
		result.setBias(bias);
		List<OrderBlockZoneDto> zones = new ArrayList<>();
		for (int z = 0; z < found.size(); z++) {
			boolean up = bullish.get(z);
			int block = found.get(z)[0];
			String state = stateOf(up, l[block], h[block], found.get(z)[1], h, l, c);
			if (state == null) {
				continue;
			}
			OrderBlockZoneDto zone = new OrderBlockZoneDto();
			zone.setType(up ? "bullish" : "bearish");
			zone.setState(state);
			zone.setLow(l[block]);
			zone.setHigh(h[block]);
			zone.setTime(bars.get(block).time());
			zone.setIndex(block - start);
			zones.add(zone);
		}
		zones.sort(Comparator.comparingInt(OrderBlockZoneDto::getIndex).reversed());
		result.setZones(new ArrayList<>(zones.subList(0, Math.min(MAX_ZONES, zones.size()))));
		return result;
	}

	// fresh: price has not come back; mitigated: touched; null: a close went through the far side, so the block is spent.
	private static String stateOf(boolean up, double zoneLow, double zoneHigh, int after, double[] h, double[] l, double[] c) {
		boolean touched = false;
		for (int m = after + 1; m < c.length; m++) {
			if (up ? c[m] < zoneLow : c[m] > zoneHigh) {
				return null;
			}
			if (up ? l[m] <= zoneHigh : h[m] >= zoneLow) {
				touched = true;
			}
		}
		return touched ? "mitigated" : "fresh";
	}

	// Average true range over the last ATR_LENGTH candles up to each one.
	private static double[] averageRange(double[] h, double[] l, double[] c) {
		int n = c.length;
		double[] range = new double[n];
		double[] atr = new double[n];
		for (int i = 0; i < n; i++) {
			range[i] = i == 0 ? h[i] - l[i] : Math.max(h[i] - l[i], Math.max(Math.abs(h[i] - c[i - 1]), Math.abs(l[i] - c[i - 1])));
			int from = Math.max(0, i - ATR_LENGTH + 1);
			double sum = 0;
			for (int k = from; k <= i; k++) {
				sum += range[k];
			}
			atr[i] = sum / (i - from + 1);
		}
		return atr;
	}

	private static boolean isSwingHigh(double[] h, int j) {
		for (int m = 1; m <= SWING; m++) {
			if (h[j] <= h[j - m] || h[j] < h[j + m]) {
				return false;
			}
		}
		return true;
	}

	private static boolean isSwingLow(double[] l, int j) {
		for (int m = 1; m <= SWING; m++) {
			if (l[j] >= l[j - m] || l[j] > l[j + m]) {
				return false;
			}
		}
		return true;
	}

	private static int indexOfLow(double[] l, int from, int to) {
		int at = from;
		for (int k = from; k <= to; k++) {
			if (l[k] < l[at]) {
				at = k;
			}
		}
		return at;
	}

	private static int indexOfHigh(double[] h, int from, int to) {
		int at = from;
		for (int k = from; k <= to; k++) {
			if (h[k] > h[at]) {
				at = k;
			}
		}
		return at;
	}

	private static double maxOf(double[] h, int from, int to) {
		double best = h[from];
		for (int k = from; k <= to; k++) {
			best = Math.max(best, h[k]);
		}
		return best;
	}

	private static double minOf(double[] l, int from, int to) {
		double best = l[from];
		for (int k = from; k <= to; k++) {
			best = Math.min(best, l[k]);
		}
		return best;
	}

	// The nearest candle of the wanted colour at or before the move's start, within OB_LOOKBACK candles; -1 when none.
	private static int lastColour(double[] o, double[] c, int at, boolean up) {
		for (int k = at; k >= Math.max(0, at - OB_LOOKBACK + 1); k--) {
			if (up ? c[k] > o[k] : c[k] < o[k]) {
				return k;
			}
		}
		return -1;
	}
}
