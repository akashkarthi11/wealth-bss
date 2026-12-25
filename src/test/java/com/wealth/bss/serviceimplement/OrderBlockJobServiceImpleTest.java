package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthDiscoveryDao;
import com.wealth.bss.common.model.dao.IfWealthOrderBlockDao;
import com.wealth.bss.common.model.dao.IfWealthStockListDao;
import com.wealth.bss.common.model.dao.IfWealthUserConnectionDao;
import com.wealth.bss.common.model.entity.WealthOrderBlockScanEntity;
import com.wealth.bss.nexus.service.IfNexusCacheService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.invest.OrderBlockBarDto;
import com.wealth.common.model.dto.invest.OrderBlockResultDto;
import com.wealth.common.model.dto.invest.OrderBlockZoneDto;

class OrderBlockJobServiceImpleTest {

	private static OrderBlockBarDto bar(String time, double close) {
		OrderBlockBarDto bar = new OrderBlockBarDto();
		bar.setTime(time);
		bar.setClose(close);
		return bar;
	}

	private static OrderBlockZoneDto zone(String type, String state, double low, double high) {
		OrderBlockZoneDto zone = new OrderBlockZoneDto();
		zone.setType(type);
		zone.setState(state);
		zone.setLow(low);
		zone.setHigh(high);
		return zone;
	}

	private static OrderBlockResultDto result(String interval, String bias, double price, List<OrderBlockBarDto> bars, OrderBlockZoneDto... zones) {
		OrderBlockResultDto result = new OrderBlockResultDto();
		result.setInterval(interval);
		result.setBias(bias);
		result.setLastPrice(price);
		result.setBars(bars);
		result.setZones(new ArrayList<>(List.of(zones)));
		return result;
	}

	private static List<OrderBlockBarDto> days() {
		return new ArrayList<>(List.of(bar("2026-12-09T00:00:00+05:30", 100), bar("2026-12-10T00:00:00+05:30", 105)));
	}

	private static List<OrderBlockBarDto> quarter() {
		return new ArrayList<>(List.of(bar("2026-12-10T10:00:00+05:30", 102)));
	}

	@Test
	void bothDirectionsAgreeingWithAFreshBlockNearThePriceScoresHigh() {
		OrderBlockResultDto day = result("ONE_DAY", "bullish", 105, days(), zone("bullish", "fresh", 99, 101));
		OrderBlockResultDto quarter = result("FIFTEEN_MINUTE", "bullish", 102, quarter());
		WealthOrderBlockScanEntity scan = OrderBlockJobServiceImple.summarise("RELIANCE", "Reliance", "Energy", day, quarter);
		assertEquals("bullish", scan.getLabel());
		// 40 for agreeing + 20 fresh + 30 for being 0.98% above the block (40 x (1 - 0.98 / 4))
		assertEquals(90, scan.getScore());
		assertEquals(new BigDecimal("99.00"), scan.getZoneLow());
		assertEquals(new BigDecimal("0.98"), scan.getZoneDistancePct());
		assertEquals(new BigDecimal("99.00"), scan.getSupportLow());
		assertEquals(new BigDecimal("102.00"), scan.getLastPrice());
		assertEquals(new BigDecimal("2.00"), scan.getChangePct());
	}

	@Test
	void onceTheDayIsOverThePriceIsTheDailyCloseTheChartShows() {
		OrderBlockResultDto day = result("ONE_DAY", "bullish", 105, days(), zone("bullish", "fresh", 99, 101));
		OrderBlockResultDto quarter = result("FIFTEEN_MINUTE", "bullish", 102, quarter());
		WealthOrderBlockScanEntity over = OrderBlockJobServiceImple.summarise("X", "X", "", day, quarter, null, "2026-12-10");
		assertEquals(new BigDecimal("105.00"), over.getLastPrice());
		assertEquals(new BigDecimal("5.00"), over.getChangePct());
		assertEquals(new BigDecimal("3.81"), over.getZoneDistancePct());
		WealthOrderBlockScanEntity running = OrderBlockJobServiceImple.summarise("X", "X", "", day, quarter, null, "2026-12-09");
		assertEquals(new BigDecimal("102.00"), running.getLastPrice());
	}

	@Test
	void aDayIsOnlyClosedWhenItIsPastOrWasReadAfterTheClose() {
		List<com.wealth.bss.config.AngelOneClient.Bar> bars = weekdays("2026-12-09", "2026-12-10", 100);
		java.time.LocalDate today = java.time.LocalDate.of(2026, 12, 10);
		assertEquals("2026-12-09", new OrderBlockJobServiceImple.DailyKept(today, bars, null).closedDay());
		assertEquals("2026-12-10", new OrderBlockJobServiceImple.DailyKept(today, bars, null, true).closedDay());
		assertEquals("2026-12-10", new OrderBlockJobServiceImple.DailyKept(today.plusDays(1), bars, null).closedDay());
		assertNull(new OrderBlockJobServiceImple.DailyKept(today, List.of(), null, true).closedDay());
	}

	@Test
	void oppositeDirectionsAreChoppyAndScoreNothing() {
		OrderBlockResultDto day = result("ONE_DAY", "bullish", 105, days(), zone("bullish", "fresh", 99, 101), zone("bearish", "fresh", 108, 110));
		OrderBlockResultDto quarter = result("FIFTEEN_MINUTE", "bearish", 102, quarter());
		WealthOrderBlockScanEntity scan = OrderBlockJobServiceImple.summarise("X", "X", "", day, quarter);
		assertEquals("choppy", scan.getLabel());
		assertEquals(0, scan.getScore());
		assertNull(scan.getZoneType());
		assertNotNull(scan.getSupportLow());
		assertEquals(new BigDecimal("108.00"), scan.getResistanceLow());
	}

	@Test
	void oneDirectionOnlyCountsLessAndATouchedBlockCountsLessThanAFreshOne() {
		OrderBlockResultDto day = result("ONE_DAY", "bearish", 105, days(), zone("bearish", "mitigated", 103, 104));
		OrderBlockResultDto quarter = result("FIFTEEN_MINUTE", "none", 102, quarter());
		WealthOrderBlockScanEntity scan = OrderBlockJobServiceImple.summarise("X", "X", "", day, quarter);
		assertEquals("bearish", scan.getLabel());
		// 20 for one direction + 10 touched + 30 for being 0.98% under the block
		assertEquals(60, scan.getScore());
		assertEquals("mitigated", scan.getZoneState());
	}

	@Test
	void aShareWithNoCandlesGivesNoRow() {
		assertNull(OrderBlockJobServiceImple.summarise("X", "X", "", result("ONE_DAY", "none", 0, new ArrayList<>()), result("FIFTEEN_MINUTE", "none", 0, new ArrayList<>())));
	}

	private static OrderBlockJobServiceImple job(String at, long stored, boolean lockFree, IfWealthConnectionDao connections) {
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		when(scans.count()).thenReturn(stored);
		IfNexusCacheService cache = mock(IfNexusCacheService.class);
		when(cache.tryLock(any(), any(Duration.class))).thenReturn(lockFree);
		Clock clock = Clock.fixed(Instant.parse(at), ZoneId.of("Asia/Kolkata"));
		return new OrderBlockJobServiceImple(connections, mock(IfWealthUserConnectionDao.class), null, null, mock(IfWealthDiscoveryDao.class), mock(IfWealthStockListDao.class), scans, cache, "key", clock, Runnable::run);
	}

	@Test
	void aWrongKeyIsRefused() {
		IfWealthConnectionDao connections = mock(IfWealthConnectionDao.class);
		OrderBlockJobServiceImple job = job("2026-12-10T04:30:00Z", 5, true, connections);
		assertEquals(BaseError.SERVICE_KEY_REJECTED, assertThrows(KarthiException.class, () -> job.runDue("wrong")).getMessage());
		assertThrows(KarthiException.class, () -> job.runDue(null));
	}

	@Test
	void aWeekdayInMarketHoursStartsAScanOncePerSlot() {
		IfWealthConnectionDao connections = mock(IfWealthConnectionDao.class);
		// 2026-12-10 is a Thursday; 04:30Z is 10:00 India time
		assertEquals(1, job("2026-12-10T04:30:00Z", 5, true, connections).runDue("key"));
		verify(connections).findAll();
		IfWealthConnectionDao taken = mock(IfWealthConnectionDao.class);
		assertEquals(0, job("2026-12-10T04:30:00Z", 5, false, taken).runDue("key"));
		verify(taken, never()).findAll();
	}

	@Test
	void outsideMarketHoursNothingRunsExceptTheFirstScanWhenNothingIsStored() {
		IfWealthConnectionDao connections = mock(IfWealthConnectionDao.class);
		// 17:00 India time on a Thursday, and a Saturday at 10:00
		assertEquals(0, job("2026-12-10T11:30:00Z", 5, true, connections).runDue("key"));
		assertEquals(0, job("2026-12-12T04:30:00Z", 5, true, connections).runDue("key"));
		verify(connections, never()).findAll();
		assertEquals(1, job("2026-12-12T04:30:00Z", 0, true, connections).runDue("key"));
		verify(connections).findAll();
	}

	@Test
	void withNoUsableUserLoginNothingIsScanned() {
		IfWealthConnectionDao connections = mock(IfWealthConnectionDao.class);
		com.wealth.bss.common.model.entity.WealthConnectionEntity provider = new com.wealth.bss.common.model.entity.WealthConnectionEntity();
		provider.setProvider("angel-one");
		provider.setEnabled(true);
		provider.setBaseUrl("https://example.test");
		when(connections.findAll()).thenReturn(List.of(provider));
		IfWealthUserConnectionDao users = mock(IfWealthUserConnectionDao.class);
		when(users.findByProvider("angel-one")).thenReturn(new ArrayList<>());
		IfWealthDiscoveryDao discovery = mock(IfWealthDiscoveryDao.class);
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		IfNexusCacheService cache = mock(IfNexusCacheService.class);
		when(cache.tryLock(any(), any(Duration.class))).thenReturn(true);
		Clock clock = Clock.fixed(Instant.parse("2026-12-10T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
		OrderBlockJobServiceImple job = new OrderBlockJobServiceImple(connections, users, null, null, discovery, mock(IfWealthStockListDao.class), scans, cache, "key", clock, Runnable::run);
		assertEquals(1, job.runDue("key"));
		verify(users).findByProvider("angel-one");
		verify(discovery, never()).findIndexUniverse();
		verify(scans, never()).upsert(any());
	}

	private static List<OrderBlockBarDto> ranged(int count) {
		List<OrderBlockBarDto> bars = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			OrderBlockBarDto bar = bar("2026-11-" + String.format("%02d", i + 1) + "T00:00:00+05:30", 100);
			bar.setHigh(102);
			bar.setLow(98);
			bars.add(bar);
		}
		return bars;
	}

	@Test
	void atrPctIsTheAverageRangeOfTheLastFourteenDaysAsAPercentOfThePrice() {
		assertEquals(0, new java.math.BigDecimal("4.00").compareTo(OrderBlockJobServiceImple.atrPct(ranged(20), 100)));
		WealthOrderBlockScanEntity scan = OrderBlockJobServiceImple.summarise("X", "X", "", result("ONE_DAY", "bullish", 100, ranged(20)), result("FIFTEEN_MINUTE", "none", 0, new ArrayList<>()));
		assertEquals(0, new java.math.BigDecimal("4.00").compareTo(scan.getAtrPct()));
	}

	@Test
	void atrPctIsNullWithTooFewCandlesOrNoPrice() {
		assertNull(OrderBlockJobServiceImple.atrPct(ranged(14), 100));
		assertNull(OrderBlockJobServiceImple.atrPct(ranged(20), 0));
	}

	private static com.wealth.bss.config.AngelOneClient.Bar dayBar(String day, double open, double high, double low, double close, long volume) {
		return new com.wealth.bss.config.AngelOneClient.Bar(day + "T00:00:00+05:30", java.math.BigDecimal.valueOf(open), java.math.BigDecimal.valueOf(high), java.math.BigDecimal.valueOf(low), java.math.BigDecimal.valueOf(close), volume);
	}

	@Test
	void dailyCandlesBecomeWeeklyAndMonthlyOnes() {
		List<com.wealth.bss.config.AngelOneClient.Bar> days = List.of(dayBar("2026-11-27", 10, 12, 9, 11, 5), dayBar("2026-11-30", 11, 15, 10, 14, 6), dayBar("2026-12-01", 14, 16, 13, 15, 7), dayBar("2026-12-02", 15, 17, 8, 9, 8));
		List<com.wealth.bss.config.AngelOneClient.Bar> weeks = OrderBlockServiceImple.aggregate(days, false);
		assertEquals(2, weeks.size());
		assertEquals(0, new java.math.BigDecimal("10").compareTo(weeks.get(0).open()));
		assertEquals(0, new java.math.BigDecimal("11").compareTo(weeks.get(0).close()));
		assertEquals(0, new java.math.BigDecimal("11").compareTo(weeks.get(1).open()));
		assertEquals(0, new java.math.BigDecimal("17").compareTo(weeks.get(1).high()));
		assertEquals(0, new java.math.BigDecimal("8").compareTo(weeks.get(1).low()));
		assertEquals(0, new java.math.BigDecimal("9").compareTo(weeks.get(1).close()));
		assertEquals(21, weeks.get(1).volume());
		List<com.wealth.bss.config.AngelOneClient.Bar> months = OrderBlockServiceImple.aggregate(days, true);
		assertEquals(2, months.size());
		assertEquals(11, months.get(0).volume());
	}

	@Test
	void longTermKeepsTheClosestSupportAndResistanceWithoutAScore() {
		OrderBlockResultDto weekly = result("ONE_WEEK", "bullish", 105, days(), zone("bullish", "fresh", 90, 95), zone("bullish", "mitigated", 99, 101), zone("bearish", "fresh", 110, 113));
		WealthOrderBlockScanEntity scan = new WealthOrderBlockScanEntity();
		OrderBlockJobServiceImple.longTerm(scan, weekly, 105);
		assertEquals("bullish", scan.getWeekBias());
		assertEquals(0, new java.math.BigDecimal("99.00").compareTo(scan.getWeekSupportLow()));
		assertEquals("mitigated", scan.getWeekSupportState());
		assertEquals(0, new java.math.BigDecimal("3.81").compareTo(scan.getWeekSupportDistancePct()));
		assertEquals(0, new java.math.BigDecimal("110.00").compareTo(scan.getWeekResistanceLow()));
		assertEquals(0, new java.math.BigDecimal("4.76").compareTo(scan.getWeekResistanceDistancePct()));
		WealthOrderBlockScanEntity none = new WealthOrderBlockScanEntity();
		OrderBlockJobServiceImple.longTerm(none, null, 105);
		assertNull(none.getWeekBias());
	}

	private static com.wealth.bss.common.model.entity.WealthConnectionEntity agentRow(com.wealth.bss.config.SettingsCipher cipher) {
		com.wealth.bss.common.model.entity.WealthConnectionEntity row = new com.wealth.bss.common.model.entity.WealthConnectionEntity();
		row.setProvider("ai-agent");
		row.setEnabled(true);
		row.setBaseUrl("https://agent.example.test");
		row.setCredentialEnc(cipher.encrypt("agent-secret"));
		return row;
	}

	private static WealthOrderBlockScanEntity scanOf(String symbol, int score, String verifiedOn) {
		WealthOrderBlockScanEntity scan = new WealthOrderBlockScanEntity();
		scan.setSymbol(symbol);
		scan.setName(symbol + " Ltd");
		scan.setBiasDay("bullish");
		scan.setLabel("bullish");
		scan.setScore(score);
		scan.setZoneType("support");
		scan.setZoneState("fresh");
		scan.setZoneLow(new BigDecimal("150.00"));
		scan.setZoneHigh(new BigDecimal("153.00"));
		scan.setAiVerifiedOn(verifiedOn);
		return scan;
	}

	private static List<com.wealth.bss.config.AngelOneClient.Bar> manyBars(int count) {
		List<com.wealth.bss.config.AngelOneClient.Bar> bars = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			bars.add(dayBar("2026-01-01", 100 + i, 102 + i, 99 + i, 101 + i, 1000));
		}
		return bars;
	}

	@Test
	void theTopSharesAreVerifiedOncePerDayAndTheVerdictIsSaved() throws Exception {
		com.wealth.bss.config.SettingsCipher cipher = new com.wealth.bss.config.SettingsCipher(java.util.Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes()));
		IfWealthConnectionDao connections = mock(IfWealthConnectionDao.class);
		when(connections.findAll()).thenReturn(List.of(agentRow(cipher)));
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		when(scans.findAll()).thenReturn(List.of(scanOf("AAA", 90, null), scanOf("BBB", 80, "2026-12-10"), scanOf("CCC", 70, null), scanOf("DDD", 60, null)));
		com.wealth.bss.config.AiAgentClient agent = mock(com.wealth.bss.config.AiAgentClient.class);
		com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
		when(agent.verifyOrderBlock(any(), any(), any())).thenReturn(mapper.readTree(
				"{\"ok\":true,\"verdict\":\"confirm\",\"confidence\":72,\"rationale\":\"Trend agrees.\",\"model\":\"m\",\"indicators\":[{\"name\":\"rsi14\",\"value\":55}],\"risks\":[\"gap\"],"
						+ "\"tested\":{\"group\":\"buy_strong\",\"text\":\"Past buy-side blocks rose in 52 to 57 of 100 cases.\"},\"levels\":{\"stop\":91.5,\"target\":120}}"));
		Clock clock = Clock.fixed(Instant.parse("2026-12-10T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
		OrderBlockJobServiceImple job = new OrderBlockJobServiceImple(connections, mock(IfWealthUserConnectionDao.class), cipher, null, mock(IfWealthDiscoveryDao.class), mock(IfWealthStockListDao.class), scans,
				mock(IfNexusCacheService.class), "key", clock, Runnable::run);
		job.setAgent(agent);
		job.daily.put("AAA", new OrderBlockJobServiceImple.DailyKept(java.time.LocalDate.of(2026, 12, 10), manyBars(300), null));
		job.daily.put("BBB", new OrderBlockJobServiceImple.DailyKept(java.time.LocalDate.of(2026, 12, 10), manyBars(300), null));
		job.daily.put("CCC", new OrderBlockJobServiceImple.DailyKept(java.time.LocalDate.of(2026, 12, 10), manyBars(30), null));

		job.verifyTop(java.time.ZonedDateTime.now(clock));

		// AAA is verified; BBB was verified today; CCC has too few candles; DDD has none kept
		verify(agent, org.mockito.Mockito.times(1)).verifyOrderBlock(org.mockito.ArgumentMatchers.eq("https://agent.example.test"), org.mockito.ArgumentMatchers.eq("agent-secret"), any());
		verify(scans).saveVerdict(org.mockito.ArgumentMatchers.eq("AAA"), org.mockito.ArgumentMatchers.eq("confirm"), org.mockito.ArgumentMatchers.eq(72), org.mockito.ArgumentMatchers.eq("Trend agrees."),
				org.mockito.ArgumentMatchers.contains("rsi14"), org.mockito.ArgumentMatchers.eq("m"), org.mockito.ArgumentMatchers.eq("2026-12-10"));
		// the past-test group and the levels the agent worked out are kept with the verdict
		verify(scans).saveVerdict(any(), any(), org.mockito.ArgumentMatchers.anyInt(), any(), org.mockito.ArgumentMatchers.contains("\"tested\":{\"group\":\"buy_strong\""), any(), any());
		verify(scans).saveVerdict(any(), any(), org.mockito.ArgumentMatchers.anyInt(), any(), org.mockito.ArgumentMatchers.contains("\"levels\":{\"stop\":91.5"), any(), any());
	}

	@Test
	void theTopSharesCandlesAreReadFirstAndARefusalIsRetriedAfterAPause() {
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		when(scans.findAll()).thenReturn(List.of(scanOf("AAA", 90, null), scanOf("BBB", 80, "2026-12-10")));
		com.wealth.bss.config.AngelOneClient angel = mock(com.wealth.bss.config.AngelOneClient.class);
		when(angel.shareToken(any(), any(), any(), any(), org.mockito.ArgumentMatchers.eq("AAA"))).thenReturn("111");
		when(angel.bars(any(), any(), any(), any(), org.mockito.ArgumentMatchers.eq("111"), any(), any(), any())).thenThrow(new IllegalStateException("slow down")).thenReturn(manyBars(300));
		Clock clock = Clock.fixed(Instant.parse("2026-12-10T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
		OrderBlockJobServiceImple job = new OrderBlockJobServiceImple(mock(IfWealthConnectionDao.class), mock(IfWealthUserConnectionDao.class), null, angel, mock(IfWealthDiscoveryDao.class), mock(IfWealthStockListDao.class), scans,
				mock(IfNexusCacheService.class), "key", clock, Runnable::run);
		job.cooldownMillis = 0;

		job.loadTopCandles("https://angel.example.test", null, "jwt", java.time.ZonedDateTime.now(clock));

		assertNotNull(job.daily.get("AAA"));
		assertNull(job.daily.get("BBB"));
		verify(angel, org.mockito.Mockito.times(2)).bars(any(), any(), any(), any(), any(), any(), any(), any());
	}

	@Test
	void whenAngelOneSaysTooFastAndYahooIsThereTheTopSharesAreLeftToYahooWithoutAPauseOrARetry() {
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		when(scans.findAll()).thenReturn(List.of(scanOf("AAA", 90, null), scanOf("BBB", 80, null)));
		com.wealth.bss.config.AngelOneClient angel = mock(com.wealth.bss.config.AngelOneClient.class);
		when(angel.shareToken(any(), any(), any(), any(), any())).thenReturn("111");
		when(angel.bars(any(), any(), any(), any(), any(), any(), any(), any())).thenThrow(new IllegalStateException("Angel One asked to slow down (HTTP 403)"));
		Clock clock = Clock.fixed(Instant.parse("2026-12-10T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
		OrderBlockJobServiceImple job = new OrderBlockJobServiceImple(mock(IfWealthConnectionDao.class), mock(IfWealthUserConnectionDao.class), null, angel, mock(IfWealthDiscoveryDao.class), mock(IfWealthStockListDao.class), scans,
				mock(IfNexusCacheService.class), "key", clock, Runnable::run);
		job.cooldownMillis = 600_000;
		job.yahooBase = "https://yahoo.example.test";

		job.loadTopCandles("https://angel.example.test", null, "jwt", java.time.ZonedDateTime.now(clock));

		assertEquals(true, job.candlesRefused);
		verify(angel, org.mockito.Mockito.times(1)).bars(any(), any(), any(), any(), any(), any(), any(), any());

		job.candlesRefused = false;
		job.yahooBase = null;
		job.cooldownMillis = 0;
		job.loadTopCandles("https://angel.example.test", null, "jwt", java.time.ZonedDateTime.now(clock));
		assertEquals(false, job.candlesRefused, "with no Yahoo the round keeps asking Angel One as before");
	}

	@Test
	void twoRefusalsInARowStopTheRoundAndNothingIsSaved() {
		com.wealth.bss.config.SettingsCipher cipher = new com.wealth.bss.config.SettingsCipher(java.util.Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes()));
		IfWealthConnectionDao connections = mock(IfWealthConnectionDao.class);
		when(connections.findAll()).thenReturn(List.of(agentRow(cipher)));
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		when(scans.findAll()).thenReturn(List.of(scanOf("AAA", 90, null), scanOf("BBB", 80, null), scanOf("CCC", 70, null)));
		com.wealth.bss.config.AiAgentClient agent = mock(com.wealth.bss.config.AiAgentClient.class);
		when(agent.verifyOrderBlock(any(), any(), any())).thenThrow(new com.wealth.bss.config.AiAgentClient.AgentFailure("AI_DEFERRED", 1000));
		Clock clock = Clock.fixed(Instant.parse("2026-12-10T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
		OrderBlockJobServiceImple job = new OrderBlockJobServiceImple(connections, mock(IfWealthUserConnectionDao.class), cipher, null, mock(IfWealthDiscoveryDao.class), mock(IfWealthStockListDao.class), scans,
				mock(IfNexusCacheService.class), "key", clock, Runnable::run);
		job.setAgent(agent);
		for (String symbol : List.of("AAA", "BBB", "CCC")) {
			job.daily.put(symbol, new OrderBlockJobServiceImple.DailyKept(java.time.LocalDate.of(2026, 12, 10), manyBars(300), null));
		}

		job.verifyTop(java.time.ZonedDateTime.now(clock));

		verify(agent, org.mockito.Mockito.times(2)).verifyOrderBlock(any(), any(), any());
		verify(scans, never()).saveVerdict(any(), any(), org.mockito.ArgumentMatchers.anyInt(), any(), any(), any(), any());
	}

	@Test
	void theRequestToTheAgentHoldsTheLast260CandlesAndTheSetupFacts() {
		OrderBlockJobServiceImple job = job("2026-12-10T04:30:00Z", 5, true, mock(IfWealthConnectionDao.class));
		com.fasterxml.jackson.databind.node.ObjectNode request = job.verifyRequest(scanOf("AAA", 90, null), manyBars(400));
		assertEquals("AAA", request.path("symbol").asText());
		assertEquals(260, request.path("bars").size());
		assertEquals(500.0, request.path("bars").get(259).path("close").asDouble(), 0.001, "the newest candle is last");
		assertEquals("bullish", request.path("facts").path("bias").asText());
		assertEquals(150.0, request.path("facts").path("zoneLow").asDouble(), 0.001);
	}

	private static com.wealth.bss.common.model.entity.WealthResearchSourceEntity stored(String type, String evidence) {
		com.wealth.bss.common.model.entity.WealthResearchSourceEntity row = new com.wealth.bss.common.model.entity.WealthResearchSourceEntity();
		row.setSourceType(type);
		row.setEvidence(evidence);
		return row;
	}

	private static final String AGENT_ANSWER = "{\"ok\":true,\"verdict\":\"caution\",\"confidence\":55,\"rationale\":\"Held.\",\"model\":\"m\",\"indicators\":[{\"name\":\"rsi14\",\"value\":55}],\"risks\":[\"gap\"],"
			+ "\"fundamentals\":{\"available\":true,\"business\":\"weak\",\"fit\":\"against\",\"text\":\"The business looks weak.\",\"facts\":[{\"name\":\"revenue_yoy\",\"value\":-10}],\"events\":[]},\"patterns\":{\"available\":true,\"rating\":{\"stars\":4,\"label\":\"strong\"},\"patterns\":[]}}";

	private static OrderBlockJobServiceImple verifier(IfWealthOrderBlockDao scans, com.wealth.bss.config.AiAgentClient agent, String... symbols) {
		com.wealth.bss.config.SettingsCipher cipher = new com.wealth.bss.config.SettingsCipher(java.util.Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes()));
		IfWealthConnectionDao connections = mock(IfWealthConnectionDao.class);
		when(connections.findAll()).thenReturn(List.of(agentRow(cipher)));
		Clock clock = Clock.fixed(Instant.parse("2026-12-10T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
		OrderBlockJobServiceImple job = new OrderBlockJobServiceImple(connections, mock(IfWealthUserConnectionDao.class), cipher, null, mock(IfWealthDiscoveryDao.class), mock(IfWealthStockListDao.class), scans,
				mock(IfNexusCacheService.class), "key", clock, Runnable::run);
		job.setAgent(agent);
		for (String symbol : symbols) {
			job.daily.put(symbol, new OrderBlockJobServiceImple.DailyKept(java.time.LocalDate.of(2026, 12, 10), manyBars(300), null));
		}
		return job;
	}

	@Test
	void theCheckSendsTheStoredFundamentalsAndKeepsTheAgentsReadingOfThem() throws Exception {
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		WealthOrderBlockScanEntity scan = scanOf("AAA", 90, null);
		scan.setLastPrice(new BigDecimal("412.50"));
		when(scans.findAll()).thenReturn(List.of(scan));
		com.wealth.bss.config.AiAgentClient agent = mock(com.wealth.bss.config.AiAgentClient.class);
		when(agent.verifyOrderBlock(any(), any(), any())).thenReturn(new com.fasterxml.jackson.databind.ObjectMapper().readTree(AGENT_ANSWER));
		com.wealth.bss.serviceinterface.IfDiscover2FinancialsService financials = mock(com.wealth.bss.serviceinterface.IfDiscover2FinancialsService.class);
		when(financials.collect(any(), any())).thenReturn("history stored, 9 filings");
		com.wealth.bss.common.model.dao.IfWealthResearchSourceDao sources = mock(com.wealth.bss.common.model.dao.IfWealthResearchSourceDao.class);
		// as the DAO returns them: by type, the newest of each type first
		when(sources.findPackSources("AAA")).thenReturn(List.of(
				stored("board_meeting", "{\"meeting_date\":\"2026-12-18\",\"purpose\":\"Financial Results\",\"company\":\"AAA Ltd\"}"),
				stored("board_meeting", "{\"meeting_date\":\"2026-11-02\",\"purpose\":\"Dividend\"}"),
				stored("board_meeting", "{\"purpose\":\"no day\"}"),
				stored("financial_history", "{\"basis\":\"Consolidated\",\"latest_period_end\":\"2026-09-30\",\"metrics\":{\"pe_ratio\":30},"
						+ "\"periods\":[{\"period_end\":\"2026-09-30\",\"months\":3,\"revenue_cr\":900,\"net_profit_cr\":25},{\"period_end\":\"2025-09-30\",\"months\":3,\"revenue_cr\":1000,\"net_profit_cr\":150}]}"),
				stored("financial_statement", "{\"revenue\":1}"),
				stored("shareholding_pattern", "{\"promoter_shares_pledged\":true,\"company\":\"AAA Ltd\",\"last_quarters\":[{\"period_end\":\"2026-09-30\",\"promoter_percent\":47.0},{\"period_end\":\"2026-06-30\",\"promoter_percent\":50.0}]}"),
				stored("shareholding_pattern", "{\"promoter_shares_pledged\":false,\"last_quarters\":[{\"period_end\":\"2026-06-30\",\"promoter_percent\":50.0}]}"),
				stored("technical_indicator", "not json")));
		OrderBlockJobServiceImple job = verifier(scans, agent, "AAA");
		job.setFundamentals(financials, sources);

		job.verifyTop(java.time.ZonedDateTime.now(Clock.fixed(Instant.parse("2026-12-10T04:30:00Z"), ZoneId.of("Asia/Kolkata"))));

		// the filed results are refreshed first, with the price of the scan
		verify(financials).collect("AAA", new BigDecimal("412.50"));
		org.mockito.ArgumentCaptor<com.fasterxml.jackson.databind.node.ObjectNode> sent = org.mockito.ArgumentCaptor.forClass(com.fasterxml.jackson.databind.node.ObjectNode.class);
		verify(agent).verifyOrderBlock(any(), any(), sent.capture());
		com.fasterxml.jackson.databind.JsonNode fundamentals = sent.getValue().path("fundamentals");
		assertEquals("Consolidated", fundamentals.path("history").path("basis").asText());
		assertEquals(2, fundamentals.path("history").path("periods").size());
		assertEquals(900, fundamentals.path("history").path("periods").get(0).path("revenue_cr").asInt());
		assertEquals(false, fundamentals.path("history").has("metrics"), "only the filed periods are sent; the agent works the figures out itself");
		assertEquals(2, fundamentals.path("shareholding").path("last_quarters").size(), "the newest shareholding pattern only");
		assertEquals(true, fundamentals.path("shareholding").path("promoter_shares_pledged").asBoolean());
		assertEquals(false, fundamentals.path("shareholding").has("company"));
		assertEquals(2, fundamentals.path("board_meetings").size(), "a meeting without a day is left out");
		assertEquals("2026-12-18", fundamentals.path("board_meetings").get(0).path("meeting_date").asText());
		assertEquals("Financial Results", fundamentals.path("board_meetings").get(0).path("purpose").asText());
		assertEquals(false, fundamentals.path("board_meetings").get(0).has("company"));
		assertEquals(412.5, sent.getValue().path("facts").path("lastPrice").asDouble(), 0.001);
		// the agent's reading of the fundamentals is kept with the verdict
		verify(scans).saveVerdict(org.mockito.ArgumentMatchers.eq("AAA"), org.mockito.ArgumentMatchers.eq("caution"), org.mockito.ArgumentMatchers.eq(55), org.mockito.ArgumentMatchers.eq("Held."),
				org.mockito.ArgumentMatchers.contains("\"fundamentals\":{\"available\":true,\"business\":\"weak\",\"fit\":\"against\""), org.mockito.ArgumentMatchers.eq("m"), org.mockito.ArgumentMatchers.eq("2026-12-10"));
		verify(scans).saveVerdict(any(), any(), org.mockito.ArgumentMatchers.anyInt(), any(), org.mockito.ArgumentMatchers.contains("\"patterns\":{\"available\":true,\"rating\":{\"stars\":4"), any(), any());
	}

	@Test
	void whenNseIsNotAnsweringTheChecksStillRunOnWhatIsStoredAndNseIsNotAskedAgainThisRound() throws Exception {
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		when(scans.findAll()).thenReturn(List.of(scanOf("AAA", 90, null), scanOf("BBB", 80, null), scanOf("CCC", 70, null), scanOf("DDD", 60, null)));
		com.wealth.bss.config.AiAgentClient agent = mock(com.wealth.bss.config.AiAgentClient.class);
		when(agent.verifyOrderBlock(any(), any(), any())).thenReturn(new com.fasterxml.jackson.databind.ObjectMapper().readTree(AGENT_ANSWER));
		com.wealth.bss.serviceinterface.IfDiscover2FinancialsService financials = mock(com.wealth.bss.serviceinterface.IfDiscover2FinancialsService.class);
		// AAA: one filing is gone but NSE answers; BBB: NSE refuses; CCC and DDD are then not asked for
		when(financials.collect(org.mockito.ArgumentMatchers.eq("AAA"), any())).thenThrow(new com.wealth.bss.config.NseFilingClient.NotFound("HTTP 404"));
		when(financials.collect(org.mockito.ArgumentMatchers.eq("BBB"), any())).thenThrow(new com.wealth.bss.config.NseFilingClient.Unavailable("HTTP 403"));
		com.wealth.bss.common.model.dao.IfWealthResearchSourceDao sources = mock(com.wealth.bss.common.model.dao.IfWealthResearchSourceDao.class);
		when(sources.findPackSources("AAA")).thenReturn(List.of());
		when(sources.findPackSources("BBB")).thenReturn(List.of(stored("shareholding_pattern", "{\"last_quarters\":[{\"period_end\":\"2026-09-30\",\"promoter_percent\":47.0}]}")));
		when(sources.findPackSources("CCC")).thenThrow(new IllegalStateException("database down"));
		when(sources.findPackSources("DDD")).thenReturn(List.of(stored("financial_history", "{\"basis\":\"Standalone\"}"), stored("shareholding_pattern", "")));
		OrderBlockJobServiceImple job = verifier(scans, agent, "AAA", "BBB", "CCC", "DDD");
		job.setFundamentals(financials, sources);

		job.verifyTop(java.time.ZonedDateTime.now(Clock.fixed(Instant.parse("2026-12-10T04:30:00Z"), ZoneId.of("Asia/Kolkata"))));

		verify(financials).collect(org.mockito.ArgumentMatchers.eq("AAA"), any());
		verify(financials).collect(org.mockito.ArgumentMatchers.eq("BBB"), any());
		verify(financials, never()).collect(org.mockito.ArgumentMatchers.eq("CCC"), any());
		verify(financials, never()).collect(org.mockito.ArgumentMatchers.eq("DDD"), any());
		org.mockito.ArgumentCaptor<com.fasterxml.jackson.databind.node.ObjectNode> sent = org.mockito.ArgumentCaptor.forClass(com.fasterxml.jackson.databind.node.ObjectNode.class);
		verify(agent, org.mockito.Mockito.times(4)).verifyOrderBlock(any(), any(), sent.capture());
		assertEquals(false, sent.getAllValues().get(0).has("fundamentals"), "nothing stored: a technical check");
		assertEquals(false, sent.getAllValues().get(1).path("fundamentals").has("history"));
		assertEquals(1, sent.getAllValues().get(1).path("fundamentals").path("shareholding").path("last_quarters").size());
		assertEquals(false, sent.getAllValues().get(1).path("fundamentals").path("shareholding").has("promoter_shares_pledged"), "a pledge declaration that was not read is not sent as a no");
		assertEquals(false, sent.getAllValues().get(2).has("fundamentals"), "a failed read never stops the check");
		assertEquals(false, sent.getAllValues().get(3).has("fundamentals"), "a history without periods and an empty pattern are nothing");
		verify(scans, org.mockito.Mockito.times(4)).saveVerdict(any(), any(), org.mockito.ArgumentMatchers.anyInt(), any(), any(), any(), any());
	}

	@Test
	void anAgentAnswerWithoutFundamentalsIsSavedAsBefore() throws Exception {
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		when(scans.findAll()).thenReturn(List.of(scanOf("AAA", 90, null)));
		com.wealth.bss.config.AiAgentClient agent = mock(com.wealth.bss.config.AiAgentClient.class);
		when(agent.verifyOrderBlock(any(), any(), any())).thenReturn(new com.fasterxml.jackson.databind.ObjectMapper().readTree("{\"verdict\":\"confirm\",\"confidence\":70,\"rationale\":\"Ok.\",\"model\":\"m\",\"indicators\":[],\"risks\":[]}"));
		OrderBlockJobServiceImple job = verifier(scans, agent, "AAA");

		job.verifyTop(java.time.ZonedDateTime.now(Clock.fixed(Instant.parse("2026-12-10T04:30:00Z"), ZoneId.of("Asia/Kolkata"))));

		verify(scans).saveVerdict(org.mockito.ArgumentMatchers.eq("AAA"), org.mockito.ArgumentMatchers.eq("confirm"), org.mockito.ArgumentMatchers.eq(70), org.mockito.ArgumentMatchers.eq("Ok."),
				org.mockito.ArgumentMatchers.eq("{\"indicators\":[],\"risks\":[]}"), org.mockito.ArgumentMatchers.eq("m"), org.mockito.ArgumentMatchers.eq("2026-12-10"));
		assertNull(job.fundamentals("AAA"), "no evidence reader: no fundamentals");
	}

	// days 1 to 20 of December 2026; the close of day d is 100 + d - 5, so the 5th closes at 100 and the 15th at 110
	private static List<com.wealth.bss.config.AngelOneClient.Bar> december() {
		List<com.wealth.bss.config.AngelOneClient.Bar> bars = new ArrayList<>();
		for (int d = 1; d <= 20; d++) {
			double close = 100 + d - 5;
			bars.add(dayBar(String.format("2026-12-%02d", d), close, close + 1, close - 1, close, 1000));
		}
		return bars;
	}

	private static IfWealthOrderBlockDao.OpenCheck open(String symbol, String day, String bias) {
		return new IfWealthOrderBlockDao.OpenCheck("id-" + symbol, symbol, day, bias, new BigDecimal("100.00"), 10);
	}

	@Test
	void aVerdictIsKeptForTheOutcomeRecord() throws Exception {
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		WealthOrderBlockScanEntity scan = scanOf("AAA", 90, null);
		scan.setLastPrice(new BigDecimal("412.50"));
		WealthOrderBlockScanEntity noPrice = scanOf("BBB", 80, null);
		when(scans.findAll()).thenReturn(List.of(scan, noPrice));
		com.wealth.bss.config.AiAgentClient agent = mock(com.wealth.bss.config.AiAgentClient.class);
		when(agent.verifyOrderBlock(any(), any(), any())).thenReturn(new com.fasterxml.jackson.databind.ObjectMapper().readTree(
				"{\"verdict\":\"caution\",\"confidence\":55,\"rationale\":\"Held.\",\"model\":\"m\",\"indicators\":[],\"risks\":[],\"tested\":{\"group\":\"buy_plain\",\"text\":\"t\"},"
						+ "\"fundamentals\":{\"available\":true,\"business\":\"weak\",\"fit\":\"against\"}}"));
		OrderBlockJobServiceImple job = verifier(scans, agent, "AAA", "BBB");

		job.verifyTop(java.time.ZonedDateTime.now(Clock.fixed(Instant.parse("2026-12-10T04:30:00Z"), ZoneId.of("Asia/Kolkata"))));

		verify(scans).recordCheck("AAA", "2026-12-10", "bullish", "caution", 55, "buy_plain", "weak", "against", new BigDecimal("412.50"), new BigDecimal("150.00"), new BigDecimal("153.00"));
		verify(scans, never()).recordCheck(org.mockito.ArgumentMatchers.eq("BBB"), any(), any(), any(), org.mockito.ArgumentMatchers.anyInt(), any(), any(), any(), any(), any(), any());
		verify(scans, org.mockito.Mockito.times(2)).saveVerdict(any(), any(), org.mockito.ArgumentMatchers.anyInt(), any(), any(), any(), any());
	}

	@Test
	void aFailureToKeepTheRecordNeverStopsTheCheck() throws Exception {
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		WealthOrderBlockScanEntity scan = scanOf("AAA", 90, null);
		scan.setLastPrice(new BigDecimal("412.50"));
		when(scans.findAll()).thenReturn(List.of(scan, scanOf("BBB", 80, null)));
		org.mockito.Mockito.doThrow(new IllegalStateException("table missing")).when(scans).recordCheck(any(), any(), any(), any(), org.mockito.ArgumentMatchers.anyInt(), any(), any(), any(), any(), any(), any());
		com.wealth.bss.config.AiAgentClient agent = mock(com.wealth.bss.config.AiAgentClient.class);
		when(agent.verifyOrderBlock(any(), any(), any())).thenReturn(new com.fasterxml.jackson.databind.ObjectMapper().readTree("{\"verdict\":\"confirm\",\"confidence\":70,\"rationale\":\"Ok.\",\"model\":\"m\"}"));
		OrderBlockJobServiceImple job = verifier(scans, agent, "AAA", "BBB");

		job.verifyTop(java.time.ZonedDateTime.now(Clock.fixed(Instant.parse("2026-12-10T04:30:00Z"), ZoneId.of("Asia/Kolkata"))));

		verify(scans, org.mockito.Mockito.times(2)).saveVerdict(any(), any(), org.mockito.ArgumentMatchers.anyInt(), any(), any(), any(), any());
	}

	@Test
	void theResultIsFilledInTenTradingDaysLaterInTheDirectionOfTheSetup() {
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		when(scans.findOpenChecks()).thenReturn(List.of(open("UP", "2026-12-05", "bullish"), open("DOWN", "2026-12-05", "bearish"), open("TOOSOON", "2026-12-15", "bullish"), open("NOCANDLES", "2026-12-05", "bullish")));
		OrderBlockJobServiceImple job = verifier(scans, mock(com.wealth.bss.config.AiAgentClient.class));
		for (String symbol : List.of("UP", "DOWN", "TOOSOON")) {
			job.daily.put(symbol, new OrderBlockJobServiceImple.DailyKept(java.time.LocalDate.of(2026, 12, 20), december(), null));
		}

		job.resolveChecks();

		// bought at 100 on the 5th: the 15th closes at 110, the best close on the way is 110 (+10), the worst 101 (+1)
		verify(scans).resolveCheck("id-UP", "2026-12-15", new BigDecimal("110.00"), new BigDecimal("10.00"), new BigDecimal("10.00"), new BigDecimal("1.00"), true);
		// the same prices for a sell-side block are a loss
		verify(scans).resolveCheck("id-DOWN", "2026-12-15", new BigDecimal("110.00"), new BigDecimal("-10.00"), new BigDecimal("-1.00"), new BigDecimal("-10.00"), false);
		// the 15th has only 5 candles after it, and a share with no kept candles waits for a later scan
		verify(scans, org.mockito.Mockito.times(2)).resolveCheck(any(), any(), any(), any(), any(), any(), org.mockito.ArgumentMatchers.anyBoolean());
	}

	@Test
	void theIndexCandlesAreAskedOncePerDayAndGoWithTheRequest() {
		com.wealth.bss.config.AngelOneClient angel = mock(com.wealth.bss.config.AngelOneClient.class);
		List<com.wealth.bss.config.AngelOneClient.Bar> nifty = new ArrayList<>();
		for (int d = 0; d < 150; d++) {
			nifty.add(dayBar("2026-06-01", 100 + d, 101 + d, 99 + d, 100 + d, 0));
		}
		when(angel.bars(any(), any(), any(), org.mockito.ArgumentMatchers.eq("NSE"), org.mockito.ArgumentMatchers.eq("99926000"), org.mockito.ArgumentMatchers.eq("ONE_DAY"), any(), any())).thenReturn(nifty);
		Clock clock = Clock.fixed(Instant.parse("2026-12-10T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
		OrderBlockJobServiceImple job = new OrderBlockJobServiceImple(mock(IfWealthConnectionDao.class), mock(IfWealthUserConnectionDao.class), null, angel, mock(IfWealthDiscoveryDao.class), mock(IfWealthStockListDao.class),
				mock(IfWealthOrderBlockDao.class), mock(IfNexusCacheService.class), "key", clock, Runnable::run);
		java.time.ZonedDateTime now = java.time.ZonedDateTime.now(clock);

		job.loadIndex("u", null, "t", now);
		job.loadIndex("u", null, "t", now);

		verify(angel, org.mockito.Mockito.times(1)).bars(any(), any(), any(), any(), any(), any(), any(), any());
		com.fasterxml.jackson.databind.node.ObjectNode request = job.verifyRequest(scanOf("AAA", 90, null), manyBars(100));
		assertEquals(120, request.path("indexCloses").size(), "the latest 120 closes");
		assertEquals(249.0, request.path("indexCloses").get(119).asDouble(), 0.001, "the newest is last");
	}

	@Test
	void whenAngelOneRefusesTheIndexTheChecksGoOnWithoutIt() {
		com.wealth.bss.config.AngelOneClient angel = mock(com.wealth.bss.config.AngelOneClient.class);
		when(angel.bars(any(), any(), any(), any(), any(), any(), any(), any())).thenThrow(new IllegalStateException("HTTP 403"));
		Clock clock = Clock.fixed(Instant.parse("2026-12-10T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
		OrderBlockJobServiceImple job = new OrderBlockJobServiceImple(mock(IfWealthConnectionDao.class), mock(IfWealthUserConnectionDao.class), null, angel, mock(IfWealthDiscoveryDao.class), mock(IfWealthStockListDao.class),
				mock(IfWealthOrderBlockDao.class), mock(IfNexusCacheService.class), "key", clock, Runnable::run);

		job.loadIndex("u", null, "t", java.time.ZonedDateTime.now(clock));

		assertNull(job.index);
		assertEquals(false, job.verifyRequest(scanOf("AAA", 90, null), manyBars(100)).has("indexCloses"));
	}

	@Test
	void whenAngelOneGivesNothingTheDailyCandlesComeFromYahooAndAreKeptForTheDay() {
		com.wealth.bss.config.YahooClient yahoo = mock(com.wealth.bss.config.YahooClient.class);
		List<com.wealth.bss.config.AngelOneClient.Bar> bars = new ArrayList<>();
		java.time.LocalDate day = java.time.LocalDate.of(2026, 1, 1);
		for (int i = 0; i < 300; i++) {
			bars.add(dayBar(day.plusDays(i).toString(), 100 + i, 102 + i, 99 + i, 101 + i, 1000));
		}
		when(yahoo.dailyBars(any(), eq("ITC.NS"), any(), any())).thenReturn(bars);
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		OrderBlockJobServiceImple job = yahooJob(scans, yahoo, mock(IfWealthDiscoveryDao.class), TEN);
		java.time.ZonedDateTime now = java.time.ZonedDateTime.now(TEN);

		OrderBlockJobServiceImple.DailyKept kept = job.dailyCandles("ITC", now, null);
		assertNotNull(kept.weekly());
		assertEquals(false, kept.bars().isEmpty());
		assertNotNull(job.daily.get("ITC"));
		// nothing was stored, so all five years are asked and what came is stored
		verify(yahoo).dailyBars("https://yahoo.example.test", "ITC.NS", java.time.LocalDate.of(2022, 1, 5), java.time.LocalDate.of(2026, 12, 10));
		verify(scans).saveCandles("ITC", "ONE_DAY", "yahoo", bars);
		job.dailyCandles("ITC", now, null);
		verify(yahoo, org.mockito.Mockito.times(1)).dailyBars(any(), any(), any(), any());

		when(yahoo.dailyBars(any(), eq("NONE.NS"), any(), any())).thenReturn(new ArrayList<>());
		assertThrows(IllegalStateException.class, () -> job.dailyCandles("NONE", now, null));
	}

	// 2026-12-10 is a Thursday; 04:30Z is 10:00 India time
	private static final Clock TEN = Clock.fixed(Instant.parse("2026-12-10T04:30:00Z"), ZoneId.of("Asia/Kolkata"));

	// One daily candle for each weekday from a day to a day (both in), all at one price.
	private static List<com.wealth.bss.config.AngelOneClient.Bar> weekdays(String from, String to, double close) {
		List<com.wealth.bss.config.AngelOneClient.Bar> bars = new ArrayList<>();
		for (java.time.LocalDate day = java.time.LocalDate.parse(from); !day.isAfter(java.time.LocalDate.parse(to)); day = day.plusDays(1)) {
			if (day.getDayOfWeek().getValue() < 6) {
				bars.add(dayBar(day.toString(), close, close + 1, close - 1, close, 1000));
			}
		}
		return bars;
	}

	private static com.wealth.bss.config.AngelOneClient.Bar quarterBar(String minute, double close) {
		return new com.wealth.bss.config.AngelOneClient.Bar(minute + ":00+05:30", BigDecimal.valueOf(close), BigDecimal.valueOf(close + 1), BigDecimal.valueOf(close - 1), BigDecimal.valueOf(close), 500);
	}

	private static List<com.wealth.bss.config.AngelOneClient.Bar> storedQuarters() {
		return List.of(quarterBar("2026-12-09T15:00", 100), quarterBar("2026-12-09T15:15", 100), quarterBar("2026-12-10T09:15", 101), quarterBar("2026-12-10T09:30", 102));
	}

	private static OrderBlockJobServiceImple yahooJob(IfWealthOrderBlockDao scans, com.wealth.bss.config.YahooClient yahoo, IfWealthDiscoveryDao discovery, Clock clock) {
		OrderBlockJobServiceImple job = new OrderBlockJobServiceImple(mock(IfWealthConnectionDao.class), mock(IfWealthUserConnectionDao.class), null, null, discovery, mock(IfWealthStockListDao.class), scans,
				mock(IfNexusCacheService.class), "key", clock, Runnable::run);
		job.setYahoo(yahoo);
		job.yahooBase = "https://yahoo.example.test";
		return job;
	}

	@SuppressWarnings("unchecked")
	private static org.mockito.ArgumentCaptor<List<com.wealth.bss.config.AngelOneClient.Bar>> bars() {
		return org.mockito.ArgumentCaptor.forClass(List.class);
	}

	@Test
	void storedDailyCandlesAreToppedUpFromTheLastStoredDayAndOnlyFinishedDaysAreStored() {
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		when(scans.findCandles(eq("ITC"), eq("ONE_DAY"), any())).thenReturn(weekdays("2026-06-01", "2026-12-08", 100));
		com.wealth.bss.config.YahooClient yahoo = mock(com.wealth.bss.config.YahooClient.class);
		// at 10:00 on the 10th the 9th is over and the 10th is still being made
		when(yahoo.dailyBars(any(), eq("ITC.NS"), any(), any())).thenReturn(weekdays("2026-12-01", "2026-12-10", 100));
		OrderBlockJobServiceImple job = yahooJob(scans, yahoo, mock(IfWealthDiscoveryDao.class), TEN);
		java.time.ZonedDateTime now = java.time.ZonedDateTime.now(TEN);

		OrderBlockJobServiceImple.DailyKept kept = job.dailyCandles("ITC", now, null);

		verify(scans).findCandles("ITC", "ONE_DAY", "2022-01-05T00:00:00+05:30");
		// asked from a week before the last stored day, so a re-priced history would show
		verify(yahoo).dailyBars("https://yahoo.example.test", "ITC.NS", java.time.LocalDate.of(2026, 12, 1), java.time.LocalDate.of(2026, 12, 10));
		org.mockito.ArgumentCaptor<List<com.wealth.bss.config.AngelOneClient.Bar>> saved = bars();
		verify(scans).saveCandles(eq("ITC"), eq("ONE_DAY"), eq("yahoo"), saved.capture());
		assertEquals("2026-12-09T00:00:00+05:30", saved.getValue().get(saved.getValue().size() - 1).time(), "today's unfinished candle is not stored");
		assertEquals("2026-12-10T00:00:00+05:30", kept.bars().get(kept.bars().size() - 1).time(), "but this round uses it");
		assertEquals(weekdays("2026-06-01", "2026-12-10", 100).size(), kept.bars().size(), "a day read twice is there once");
		assertNotNull(kept.weekly());
		verify(scans, never()).deleteCandles(any(), any());

		job.dailyCandles("ITC", now, null);
		verify(yahoo, org.mockito.Mockito.times(1)).dailyBars(any(), any(), any(), any());
	}

	@Test
	void afterTheCloseTheDailyCandlesAreReadOnceMoreSoTheDayHasItsFinalClose() {
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		when(scans.findCandles(eq("ITC"), eq("ONE_DAY"), any())).thenReturn(weekdays("2026-06-01", "2026-12-09", 100));
		com.wealth.bss.config.YahooClient yahoo = mock(com.wealth.bss.config.YahooClient.class);
		when(yahoo.dailyBars(any(), eq("ITC.NS"), any(), any())).thenReturn(weekdays("2026-12-02", "2026-12-10", 101)).thenThrow(new IllegalStateException("slow down")).thenReturn(weekdays("2026-12-02", "2026-12-10", 102));
		OrderBlockJobServiceImple job = yahooJob(scans, yahoo, mock(IfWealthDiscoveryDao.class), TEN);
		java.time.ZonedDateTime morning = java.time.ZonedDateTime.now(TEN);

		assertEquals("2026-12-09", job.dailyCandles("ITC", morning, null).closedDay());
		job.dailyCandles("ITC", morning.withHour(15).withMinute(44), null);
		verify(yahoo, org.mockito.Mockito.times(1)).dailyBars(any(), any(), any(), any());

		// a refusal leaves the stored days, and the next round asks again
		assertEquals("2026-12-09", job.dailyCandles("ITC", morning.withHour(15).withMinute(45), null).closedDay());
		OrderBlockJobServiceImple.DailyKept kept = job.dailyCandles("ITC", morning.withHour(16).withMinute(0), null);
		assertEquals("2026-12-10", kept.closedDay());
		assertEquals(0, new BigDecimal("102").compareTo(kept.bars().get(kept.bars().size() - 1).close()));
		job.dailyCandles("ITC", morning.withHour(16).withMinute(15), null);
		verify(yahoo, org.mockito.Mockito.times(3)).dailyBars(any(), any(), any(), any());
	}

	@Test
	void aRePricedHistoryIsTakenWholeAgainAndTheOldCandlesAreRemoved() {
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		when(scans.findCandles(eq("ITC"), eq("ONE_DAY"), any())).thenReturn(weekdays("2026-06-01", "2026-12-08", 100));
		com.wealth.bss.config.YahooClient yahoo = mock(com.wealth.bss.config.YahooClient.class);
		// after a 1-for-1 bonus the source writes every past day at half the price
		when(yahoo.dailyBars(any(), eq("ITC.NS"), eq(java.time.LocalDate.of(2026, 12, 1)), any())).thenReturn(weekdays("2026-12-01", "2026-12-10", 50));
		when(yahoo.dailyBars(any(), eq("ITC.NS"), eq(java.time.LocalDate.of(2022, 1, 5)), any())).thenReturn(weekdays("2022-01-05", "2026-12-10", 50));
		OrderBlockJobServiceImple job = yahooJob(scans, yahoo, mock(IfWealthDiscoveryDao.class), TEN);

		OrderBlockJobServiceImple.DailyKept kept = job.dailyCandles("ITC", java.time.ZonedDateTime.now(TEN), null);

		verify(scans).deleteCandles("ITC", "ONE_DAY");
		verify(scans).deleteCandles("ITC", "FIFTEEN_MINUTE");
		org.mockito.ArgumentCaptor<List<com.wealth.bss.config.AngelOneClient.Bar>> saved = bars();
		verify(scans).saveCandles(eq("ITC"), eq("ONE_DAY"), eq("yahoo"), saved.capture());
		assertEquals("2022-01-05T00:00:00+05:30", saved.getValue().get(0).time());
		assertEquals("2026-12-09T00:00:00+05:30", saved.getValue().get(saved.getValue().size() - 1).time());
		assertEquals(true, kept.bars().stream().allMatch(bar -> bar.close().doubleValue() == 50), "none of the old prices is left");
	}

	@Test
	void whenNoSourceAnswersTheStoredDailyCandlesStandAndTheNextRoundAsksAgain() {
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		when(scans.findCandles(eq("ITC"), eq("ONE_DAY"), any())).thenReturn(weekdays("2026-06-01", "2026-12-08", 100));
		com.wealth.bss.config.YahooClient yahoo = mock(com.wealth.bss.config.YahooClient.class);
		when(yahoo.dailyBars(any(), any(), any(), any())).thenThrow(new IllegalStateException("HTTP 429"));
		OrderBlockJobServiceImple job = yahooJob(scans, yahoo, mock(IfWealthDiscoveryDao.class), TEN);
		java.time.ZonedDateTime now = java.time.ZonedDateTime.now(TEN);

		OrderBlockJobServiceImple.DailyKept kept = job.dailyCandles("ITC", now, null);

		assertEquals("2026-12-08T00:00:00+05:30", kept.bars().get(kept.bars().size() - 1).time());
		assertNull(job.daily.get("ITC"), "not kept for the day");
		verify(scans, never()).saveCandles(any(), any(), any(), any());
		job.dailyCandles("ITC", now, null);
		verify(yahoo, org.mockito.Mockito.times(2)).dailyBars(any(), any(), any(), any());
	}

	@Test
	void fifteenMinuteCandlesComeFromTheStoreAndASourceIsAskedOnlyOnTheSharesTurn() {
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		when(scans.findCandles(eq("ITC"), eq("FIFTEEN_MINUTE"), any())).thenReturn(storedQuarters());
		com.wealth.bss.config.YahooClient yahoo = mock(com.wealth.bss.config.YahooClient.class);
		when(yahoo.quarterBars(any(), eq("ITC.NS"), any(), any()))
				.thenReturn(List.of(quarterBar("2026-12-10T09:15", 101), quarterBar("2026-12-10T09:30", 102), quarterBar("2026-12-10T09:45", 103), quarterBar("2026-12-10T10:00", 104)));
		OrderBlockJobServiceImple job = yahooJob(scans, yahoo, mock(IfWealthDiscoveryDao.class), TEN);
		java.time.ZonedDateTime now = java.time.ZonedDateTime.now(TEN);

		assertEquals(storedQuarters(), job.quarterCandles("ITC", now, null, false));
		verify(scans).findCandles("ITC", "FIFTEEN_MINUTE", "2026-11-30T00:00:00+05:30");
		verify(yahoo, never()).quarterBars(any(), any(), any(), any());

		List<com.wealth.bss.config.AngelOneClient.Bar> topped = job.quarterCandles("ITC", now, null, true);
		verify(yahoo).quarterBars("https://yahoo.example.test", "ITC.NS", java.time.LocalDate.of(2026, 12, 10), java.time.LocalDate.of(2026, 12, 10));
		assertEquals(6, topped.size());
		assertEquals("2026-12-10T10:00:00+05:30", topped.get(5).time());
		org.mockito.ArgumentCaptor<List<com.wealth.bss.config.AngelOneClient.Bar>> saved = bars();
		verify(scans).saveCandles(eq("ITC"), eq("FIFTEEN_MINUTE"), eq("yahoo"), saved.capture());
		assertEquals(3, saved.getValue().size());
		assertEquals("2026-12-10T09:45:00+05:30", saved.getValue().get(2).time(), "the candle still being made at 10:00 is not stored");

		// with nothing stored the ten days are asked whatever the turn
		job.quarterCandles("NEW", now, null, false);
		verify(yahoo).quarterBars("https://yahoo.example.test", "NEW.NS", java.time.LocalDate.of(2026, 11, 30), java.time.LocalDate.of(2026, 12, 10));
	}

	@Test
	void afterFiveRefusalsInARowTheSourcesAreLeftAloneAndTheStoredCandlesServe() {
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		when(scans.findCandles(any(), eq("FIFTEEN_MINUTE"), any())).thenReturn(storedQuarters());
		com.wealth.bss.config.YahooClient yahoo = mock(com.wealth.bss.config.YahooClient.class);
		when(yahoo.quarterBars(any(), any(), any(), any())).thenThrow(new IllegalStateException("HTTP 429"));
		OrderBlockJobServiceImple job = yahooJob(scans, yahoo, mock(IfWealthDiscoveryDao.class), TEN);
		java.time.ZonedDateTime now = java.time.ZonedDateTime.now(TEN);

		for (int i = 0; i < 8; i++) {
			assertEquals(storedQuarters(), job.quarterCandles("S" + i, now, null, true));
		}

		verify(yahoo, org.mockito.Mockito.times(OrderBlockJobServiceImple.QUIET_AFTER_FAILURES)).quarterBars(any(), any(), any(), any());
		assertEquals(true, job.sourcesQuiet);
	}

	@Test
	void whenTheStoreCannotBeReadTheRoundAsksTheSourcesAndLeavesTheStoreAlone() {
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		when(scans.findCandles(any(), any(), any())).thenThrow(new RuntimeException("relation does not exist"));
		com.wealth.bss.config.YahooClient yahoo = mock(com.wealth.bss.config.YahooClient.class);
		when(yahoo.dailyBars(any(), any(), any(), any())).thenReturn(weekdays("2026-06-01", "2026-12-10", 100));
		OrderBlockJobServiceImple job = yahooJob(scans, yahoo, mock(IfWealthDiscoveryDao.class), TEN);
		java.time.ZonedDateTime now = java.time.ZonedDateTime.now(TEN);

		assertEquals(false, job.dailyCandles("ITC", now, null).bars().isEmpty());
		assertEquals(false, job.dailyCandles("SBIN", now, null).bars().isEmpty());

		verify(scans, org.mockito.Mockito.times(1)).findCandles(any(), any(), any());
		verify(scans, never()).saveCandles(any(), any(), any(), any());
	}

	@Test
	void heldSharesSignalsAndTheBestScoresAreToppedUpEveryRoundAndTheRestTakeTurns() {
		IfWealthDiscoveryDao discovery = mock(IfWealthDiscoveryDao.class);
		when(discovery.findHeldShares()).thenReturn(List.of(stockOf("HELD")));
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		List<WealthOrderBlockScanEntity> board = new ArrayList<>();
		for (int i = 0; i <= OrderBlockJobServiceImple.FRESH_TOP; i++) {
			board.add(scanOf("S" + i, 99 - i, null));
		}
		WealthOrderBlockScanEntity signal = scanOf("SIG", 5, null);
		signal.setSignal("WATCH");
		board.add(signal);
		when(scans.findAll()).thenReturn(board);
		List<com.wealth.bss.common.model.entity.WealthDiscoveryStockEntity> universe = new ArrayList<>();
		for (int i = 0; i < 40; i++) {
			universe.add(stockOf("U" + i));
		}
		java.util.Set<String> seen = new java.util.HashSet<>();
		int turns = 0;
		for (String at : List.of("2026-12-10T04:30:00Z", "2026-12-10T04:45:00Z", "2026-12-10T05:00:00Z", "2026-12-10T05:15:00Z")) {
			Clock clock = Clock.fixed(Instant.parse(at), ZoneId.of("Asia/Kolkata"));
			java.util.Set<String> fresh = yahooJob(scans, mock(com.wealth.bss.config.YahooClient.class), discovery, clock).freshThisRound(universe, java.time.ZonedDateTime.now(clock));
			assertEquals(true, fresh.containsAll(List.of("HELD", "S0", "S" + (OrderBlockJobServiceImple.FRESH_TOP - 1), "SIG")), "every round");
			assertEquals(false, fresh.contains("S" + OrderBlockJobServiceImple.FRESH_TOP), "past the best scores, without a signal");
			for (com.wealth.bss.common.model.entity.WealthDiscoveryStockEntity stock : universe) {
				if (fresh.contains(stock.getSymbol())) {
					turns++;
					seen.add(stock.getSymbol());
				}
			}
		}
		assertEquals(40, seen.size(), "every other share has a turn in four rounds");
		assertEquals(40, turns, "and only one");
	}

	@Test
	void aRoundReadsTheStoredCandlesAndAsksASourceOnlyForWhatIsNewer() {
		IfWealthConnectionDao connections = mock(IfWealthConnectionDao.class);
		com.wealth.bss.common.model.entity.WealthConnectionEntity yahooRow = new com.wealth.bss.common.model.entity.WealthConnectionEntity();
		yahooRow.setProvider("yahoo");
		yahooRow.setEnabled(true);
		yahooRow.setBaseUrl("https://yahoo.example.test");
		when(connections.findAll()).thenReturn(List.of(yahooRow));
		IfWealthDiscoveryDao discovery = mock(IfWealthDiscoveryDao.class);
		when(discovery.findHeldShares()).thenReturn(List.of(stockOf("ITC")));
		when(discovery.findIndexUniverse()).thenReturn(List.of(stockOf("ITC"), stockOf("SBIN")));
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		for (String symbol : List.of("ITC", "SBIN")) {
			when(scans.findCandles(eq(symbol), eq("ONE_DAY"), any())).thenReturn(weekdays("2026-06-01", "2026-12-08", 100));
			when(scans.findCandles(eq(symbol), eq("FIFTEEN_MINUTE"), any())).thenReturn(storedQuarters());
		}
		com.wealth.bss.config.YahooClient yahoo = mock(com.wealth.bss.config.YahooClient.class);
		when(yahoo.dailyBars(any(), org.mockito.ArgumentMatchers.endsWith(".NS"), any(), any())).thenReturn(weekdays("2026-12-01", "2026-12-10", 100));
		when(yahoo.quarterBars(any(), any(), any(), any())).thenReturn(List.of(quarterBar("2026-12-10T09:30", 102), quarterBar("2026-12-10T09:45", 103)));
		OrderBlockJobServiceImple job = new OrderBlockJobServiceImple(connections, mock(IfWealthUserConnectionDao.class), null, null, discovery, mock(IfWealthStockListDao.class), scans,
				mock(IfNexusCacheService.class), "key", TEN, Runnable::run);
		job.setYahoo(yahoo);
		// SBIN is not held, has no signal and no score yet: its 15-minute candles are asked only on its turn (the 10:00 round is turn 0)
		int sbinTurn = Math.floorMod("SBIN".hashCode(), OrderBlockJobServiceImple.FRESH_SPREAD) == 0 ? 1 : 0;

		job.runOnce();

		verify(scans, org.mockito.Mockito.times(2)).upsert(any());
		verify(yahoo, org.mockito.Mockito.times(1)).dailyBars(any(), eq("ITC.NS"), any(), any());
		verify(yahoo, org.mockito.Mockito.times(1)).dailyBars(any(), eq("SBIN.NS"), any(), any());
		verify(yahoo, org.mockito.Mockito.times(1)).quarterBars(any(), eq("ITC.NS"), any(), any());
		verify(yahoo, org.mockito.Mockito.times(sbinTurn)).quarterBars(any(), eq("SBIN.NS"), any(), any());
		verify(scans, org.mockito.Mockito.times(2)).pruneCandles(any(), any());

		// the next round of the same day: the daily candles are kept, only the held share's 15-minute candles are asked again
		job.runOnce();

		verify(scans, org.mockito.Mockito.times(4)).upsert(any());
		verify(yahoo, org.mockito.Mockito.times(1)).dailyBars(any(), eq("ITC.NS"), any(), any());
		verify(yahoo, org.mockito.Mockito.times(1)).dailyBars(any(), eq("SBIN.NS"), any(), any());
		verify(yahoo, org.mockito.Mockito.times(2)).quarterBars(any(), eq("ITC.NS"), any(), any());
		verify(scans, org.mockito.Mockito.times(2)).pruneCandles(any(), any());
	}

	private static List<OrderBlockBarDto> candles(int count, double open, double close, long volume) {
		List<OrderBlockBarDto> bars = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			OrderBlockBarDto bar = bar("2026-11-" + String.format("%02d", i % 28 + 1) + "T00:00:00+05:30", close);
			bar.setOpen(open);
			bar.setHigh(Math.max(open, close) + 1);
			bar.setLow(Math.min(open, close) - 1);
			bar.setVolume(volume);
			bars.add(bar);
		}
		return bars;
	}

	@Test
	void aBullishScoreAbove65IsABuyCandidateAnd55To65IsWatch() {
		List<OrderBlockBarDto> bars = candles(30, 100, 100, 1000);
		assertEquals("BUY_CANDIDATE", OrderBlockJobServiceImple.signalOf("bullish", 66, bars, new ArrayList<>()));
		assertEquals("WATCH", OrderBlockJobServiceImple.signalOf("bullish", 65, bars, new ArrayList<>()));
		assertEquals("WATCH", OrderBlockJobServiceImple.signalOf("bullish", 55, bars, new ArrayList<>()));
		assertNull(OrderBlockJobServiceImple.signalOf("bullish", 54, bars, new ArrayList<>()));
		assertNull(OrderBlockJobServiceImple.signalOf("bearish", 90, bars, new ArrayList<>()));
		assertNull(OrderBlockJobServiceImple.signalOf("choppy", 0, bars, new ArrayList<>()));
	}

	@Test
	void aCloseUnderARecentBullishBlockIsASellReviewWhateverTheScore() {
		List<OrderBlockBarDto> bars = candles(30, 100, 100, 1000);
		OrderBlockZoneDto broken = zone("bullish", "mitigated", 120, 125);
		broken.setIndex(20);
		assertEquals("SELL_REVIEW", OrderBlockJobServiceImple.signalOf("bullish", 90, bars, new ArrayList<>(List.of(broken))));
		OrderBlockZoneDto old = zone("bullish", "mitigated", 120, 125);
		old.setIndex(-40);
		assertEquals("BUY_CANDIDATE", OrderBlockJobServiceImple.signalOf("bullish", 90, bars, new ArrayList<>(List.of(old))));
	}

	@Test
	void anUpCandleOnHeavyVolumeAfterTouchingABullishBlockConfirmsTheBuy() {
		List<OrderBlockBarDto> bars = candles(29, 100, 100, 1000);
		OrderBlockBarDto last = bar("2026-12-09T00:00:00+05:30", 103);
		last.setOpen(100);
		last.setHigh(104);
		last.setLow(99);
		last.setVolume(2000);
		bars.add(last);
		OrderBlockZoneDto touched = zone("bullish", "mitigated", 97, 100);
		touched.setIndex(10);
		assertEquals("BUY_CONFIRMATION", OrderBlockJobServiceImple.signalOf("bullish", 50, bars, new ArrayList<>(List.of(touched))));
		last.setVolume(1200);
		assertNull(OrderBlockJobServiceImple.signalOf("bullish", 50, bars, new ArrayList<>(List.of(touched))), "volume not heavy enough");
	}

	@Test
	void theSharesHeldAreScannedFirstAndNotRepeatedFromTheIndexList() {
		IfWealthDiscoveryDao discovery = mock(IfWealthDiscoveryDao.class);
		when(discovery.findHeldShares()).thenReturn(List.of(stockOf("ITC"), stockOf("ZZZ")));
		when(discovery.findIndexUniverse()).thenReturn(List.of(stockOf("AAA"), stockOf("ITC"), stockOf("BBB")));
		OrderBlockJobServiceImple job = new OrderBlockJobServiceImple(mock(IfWealthConnectionDao.class), mock(IfWealthUserConnectionDao.class), null, null, discovery, mock(IfWealthStockListDao.class),
				mock(IfWealthOrderBlockDao.class), mock(IfNexusCacheService.class), "key", Clock.systemUTC(), Runnable::run);
		assertEquals(List.of("ITC", "ZZZ", "AAA", "BBB"), job.scanOrder().stream().map(com.wealth.bss.common.model.entity.WealthDiscoveryStockEntity::getSymbol).toList());
	}

	private static com.wealth.bss.common.model.entity.WealthDiscoveryStockEntity stockOf(String symbol) {
		com.wealth.bss.common.model.entity.WealthDiscoveryStockEntity stock = new com.wealth.bss.common.model.entity.WealthDiscoveryStockEntity();
		stock.setSymbol(symbol);
		return stock;
	}
}
