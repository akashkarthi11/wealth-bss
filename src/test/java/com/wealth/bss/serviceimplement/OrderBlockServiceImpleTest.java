package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthOrderBlockDao;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.config.AngelOneClient.Bar;
import com.wealth.bss.config.YahooClient;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.invest.OrderBlockRequestDto;
import com.wealth.common.model.dto.invest.OrderBlockResultDto;
import com.wealth.common.model.dto.invest.OrderBlockZoneDto;

class OrderBlockServiceImpleTest {

	private static Bar bar(int i, double open, double high, double low, double close) {
		return new Bar("2026-12-" + String.format("%02d", 1 + i % 28) + "T09:15:00+05:30", BigDecimal.valueOf(open), BigDecimal.valueOf(high), BigDecimal.valueOf(low), BigDecimal.valueOf(close), 1000);
	}

	// A calm range, a swing high of 104 at candle 10, a bearish candle 99.2-100.8 at 20, then one strong candle closing at 105.5 (past 104). Calm candles after it stay above the block.
	private static List<Bar> rising() {
		List<Bar> bars = new ArrayList<>();
		for (int i = 0; i < 20; i++) {
			double high = i == 10 ? 104 : 101.5;
			bars.add(bar(i, 100.6, high, 100.0, 101.0));
		}
		bars.add(bar(20, 100.5, 100.8, 99.2, 99.5));
		bars.add(bar(21, 99.6, 106.0, 99.5, 105.5));
		for (int i = 22; i < 32; i++) {
			bars.add(bar(i, 105.0, 106.0, 104.0, 105.5));
		}
		return bars;
	}

	@Test
	void aBreakOfAnOldHighMakesABullishBlockOfTheLastDownCandle() {
		OrderBlockResultDto result = OrderBlockServiceImple.analyse("RELIANCE", "ONE_DAY", rising());
		assertEquals("bullish", result.getBias());
		assertEquals(1, result.getZones().stream().filter(z -> "bullish".equals(z.getType())).count());
		OrderBlockZoneDto zone = result.getZones().stream().filter(z -> "bullish".equals(z.getType())).findFirst().get();
		assertEquals("fresh", zone.getState());
		assertEquals(99.2, zone.getLow());
		assertEquals(100.8, zone.getHigh());
		assertEquals(105.5, result.getLastPrice());
	}

	@Test
	void priceComingBackIntoTheBlockMakesItMitigated() {
		List<Bar> bars = rising();
		bars.add(bar(32, 105.0, 105.5, 100.5, 102.0));
		OrderBlockZoneDto zone = OrderBlockServiceImple.analyse("RELIANCE", "ONE_DAY", bars).getZones().stream().filter(z -> "bullish".equals(z.getType())).findFirst().get();
		assertEquals("mitigated", zone.getState());
	}

	@Test
	void aCloseBelowTheBlockSpendsIt() {
		List<Bar> bars = rising();
		bars.add(bar(32, 105.0, 105.0, 98.0, 98.5));
		OrderBlockResultDto result = OrderBlockServiceImple.analyse("RELIANCE", "ONE_DAY", bars);
		assertFalse(result.getZones().stream().anyMatch(z -> "bullish".equals(z.getType())));
	}

	@Test
	void aMoveSmallerThanTheAverageRangeIsNotABlock() {
		List<Bar> bars = new ArrayList<>();
		for (int i = 0; i < 20; i++) {
			bars.add(bar(i, 100.6, i == 10 ? 101.6 : 101.5, 100.0, 101.0));
		}
		bars.add(bar(20, 101.0, 101.2, 100.4, 100.6));
		bars.add(bar(21, 100.6, 101.7, 100.5, 101.65));
		assertTrue(OrderBlockServiceImple.analyse("X", "ONE_DAY", bars).getZones().isEmpty());
	}

	@Test
	void tooFewCandlesGiveNoBlocksAndAnEmptyAnswerIsFine() {
		assertTrue(OrderBlockServiceImple.analyse("X", "ONE_DAY", rising().subList(0, 10)).getZones().isEmpty());
		OrderBlockResultDto none = OrderBlockServiceImple.analyse("X", "ONE_DAY", new ArrayList<>());
		assertEquals("none", none.getBias());
		assertTrue(none.getBars().isEmpty());
	}

	@Test
	void scanNeedsTheMenuAndAValidSymbol() {
		IfRequestContextService context = mock(IfRequestContextService.class);
		OrderBlockServiceImple service = new OrderBlockServiceImple(context, null, null, null, null, null);
		OrderBlockRequestDto bad = new OrderBlockRequestDto();
		bad.setSymbol("rel iance;drop");
		KarthiException refused = assertThrows(KarthiException.class, () -> service.scan(bad));
		assertEquals(BaseError.INVALID_REQUEST, refused.getMessage());
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireMenu(WealthServiceConstants.MENU_ORDER_BLOCKS);
		assertThrows(KarthiException.class, () -> service.scan(bad));
	}

	@Test
	void aWeakBusinessBlocksABuySignalButNeverASellReview() {
		String against = "{\"fundamentals\":{\"available\":true,\"fit\":\"against\"}}";
		String agrees = "{\"fundamentals\":{\"available\":true,\"fit\":\"agrees\"}}";
		assertEquals("BLOCK_BUY", OrderBlockServiceImple.signalWithEvent("BUY_CANDIDATE", against));
		assertEquals("BLOCK_BUY", OrderBlockServiceImple.signalWithEvent("WATCH", against));
		assertEquals("BLOCK_BUY", OrderBlockServiceImple.signalWithEvent("BUY_CONFIRMATION", against));
		assertEquals("SELL_REVIEW", OrderBlockServiceImple.signalWithEvent("SELL_REVIEW", against));
		assertEquals("BUY_CANDIDATE", OrderBlockServiceImple.signalWithEvent("BUY_CANDIDATE", agrees));
		assertEquals("BUY_CANDIDATE", OrderBlockServiceImple.signalWithEvent("BUY_CANDIDATE", null));
		assertEquals("BUY_CANDIDATE", OrderBlockServiceImple.signalWithEvent("BUY_CANDIDATE", "not json"));
		org.junit.jupiter.api.Assertions.assertNull(OrderBlockServiceImple.signalWithEvent(null, against));
	}


	private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

	// 2026-12-10 is a Thursday.
	private static ZonedDateTime at(String day, int hour, int minute) {
		return LocalDate.parse(day).atTime(hour, minute).atZone(INDIA);
	}

	private static Bar day(String day, double close) {
		return new Bar(day + "T00:00:00+05:30", BigDecimal.valueOf(close), BigDecimal.valueOf(close + 1), BigDecimal.valueOf(close - 1), BigDecimal.valueOf(close), 1000);
	}

	private static Bar quarter(String minute, double open, double high, double low, double close) {
		return new Bar(minute + ":00+05:30", BigDecimal.valueOf(open), BigDecimal.valueOf(high), BigDecimal.valueOf(low), BigDecimal.valueOf(close), 500);
	}

	private static List<Bar> weekdays(String from, String to, double close) {
		List<Bar> bars = new ArrayList<>();
		for (LocalDate date = LocalDate.parse(from); !date.isAfter(LocalDate.parse(to)); date = date.plusDays(1)) {
			if (date.getDayOfWeek().getValue() < 6) {
				bars.add(day(date.toString(), close));
			}
		}
		return bars;
	}

	private static OrderBlockServiceImple chart(IfWealthOrderBlockDao scans, YahooClient yahoo) {
		IfWealthConnectionDao connections = mock(IfWealthConnectionDao.class);
		WealthConnectionEntity row = new WealthConnectionEntity();
		row.setProvider(WealthServiceConstants.PRICE_SOURCE_YAHOO);
		row.setEnabled(true);
		row.setBaseUrl("https://yahoo.example.test");
		when(connections.findAll()).thenReturn(List.of(row));
		OrderBlockServiceImple service = new OrderBlockServiceImple(mock(IfRequestContextService.class), connections, null, null, null, scans);
		service.setYahoo(yahoo);
		return service;
	}

	@SuppressWarnings("unchecked")
	private static ArgumentCaptor<List<Bar>> bars() {
		return ArgumentCaptor.forClass(List.class);
	}

	@Test
	void newCandlesAreJoinedAfterTheStoredOnesAndTheSourcesFiguresWinForADayReadTwice() {
		List<Bar> stored = List.of(day("2026-12-07", 100), day("2026-12-08", 101), day("2026-12-09", 102));
		List<Bar> fresh = List.of(day("2026-12-09", 102.5), day("2026-12-10", 103));
		List<Bar> all = OrderBlockServiceImple.merge(stored, fresh);
		assertEquals(List.of("2026-12-07", "2026-12-08", "2026-12-09", "2026-12-10"), all.stream().map(b -> b.time().substring(0, 10)).toList());
		assertEquals(102.5, all.get(2).close().doubleValue());
		assertEquals(stored, OrderBlockServiceImple.merge(stored, List.of()));
	}

	@Test
	void aFinishedDayReadAgainFarFromTheStoredOneMeansTheHistoryWasRePriced() {
		List<Bar> stored = List.of(day("2026-12-07", 100), day("2026-12-08", 100), day("2026-12-09", 100));
		assertTrue(OrderBlockServiceImple.repriced(stored, List.of(day("2026-12-08", 50), day("2026-12-09", 50)), 4.0));
		assertFalse(OrderBlockServiceImple.repriced(stored, List.of(day("2026-12-08", 101), day("2026-12-09", 103)), 4.0), "an ordinary correction");
		assertFalse(OrderBlockServiceImple.repriced(stored, List.of(day("2026-12-09", 50), day("2026-12-10", 50)), 4.0), "the last stored day alone is not compared");
		assertFalse(OrderBlockServiceImple.repriced(List.of(), List.of(day("2026-12-09", 50)), 4.0));
	}

	@Test
	void onlyCandlesWhoseTimeIsOverAreStored() {
		List<Bar> days = List.of(day("2026-12-09", 100), day("2026-12-10", 101));
		assertEquals(1, OrderBlockServiceImple.finished(days, "ONE_DAY", at("2026-12-10", 10, 0)).size(), "today is still being made");
		assertEquals(1, OrderBlockServiceImple.finished(days, "ONE_DAY", at("2026-12-10", 15, 29)).size());
		assertEquals(2, OrderBlockServiceImple.finished(days, "ONE_DAY", at("2026-12-10", 15, 30)).size(), "the session has closed");
		List<Bar> quarters = List.of(quarter("2026-12-10T09:30", 1, 2, 1, 2), quarter("2026-12-10T09:45", 1, 2, 1, 2), quarter("2026-12-10T10:00", 1, 2, 1, 2));
		assertEquals(2, OrderBlockServiceImple.finished(quarters, "FIFTEEN_MINUTE", at("2026-12-10", 10, 7)).size(), "the 10:00 candle runs until 10:15");
		assertEquals(3, OrderBlockServiceImple.finished(quarters, "FIFTEEN_MINUTE", at("2026-12-10", 10, 15)).size());
		assertTrue(OrderBlockServiceImple.finished(List.of(new Bar("not a time", BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, 1)), "FIFTEEN_MINUTE", at("2026-12-10", 10, 15)).isEmpty());
	}

	@Test
	void theNewestFinishedCandleFollowsTheSession() {
		// during Thursday's session: Wednesday is the last finished day, and the candle before the running one the last finished 15-minute candle
		assertEquals(LocalDate.of(2026, 12, 9), OrderBlockServiceImple.lastFinishedDay(at("2026-12-10", 10, 7)));
		assertEquals(at("2026-12-10", 9, 45), OrderBlockServiceImple.lastFinishedQuarter(at("2026-12-10", 10, 7)));
		// in the first 15 minutes nothing of today is finished yet
		assertEquals(at("2026-12-09", 15, 15), OrderBlockServiceImple.lastFinishedQuarter(at("2026-12-10", 9, 20)));
		// after the close
		assertEquals(LocalDate.of(2026, 12, 10), OrderBlockServiceImple.lastFinishedDay(at("2026-12-10", 15, 30)));
		assertEquals(at("2026-12-10", 15, 15), OrderBlockServiceImple.lastFinishedQuarter(at("2026-12-10", 16, 0)));
		// a Saturday, and a Monday before the open: Friday
		assertEquals(LocalDate.of(2026, 12, 11), OrderBlockServiceImple.lastFinishedDay(at("2026-12-12", 11, 0)));
		assertEquals(LocalDate.of(2026, 12, 11), OrderBlockServiceImple.lastFinishedDay(at("2026-12-14", 9, 0)));
		assertEquals(at("2026-12-11", 15, 15), OrderBlockServiceImple.lastFinishedQuarter(at("2026-12-14", 9, 0)));

		assertTrue(OrderBlockServiceImple.current(List.of(day("2026-12-09", 100)), "ONE_DAY", at("2026-12-10", 10, 7)));
		assertFalse(OrderBlockServiceImple.current(List.of(day("2026-12-09", 100)), "ONE_DAY", at("2026-12-10", 15, 31)));
		assertTrue(OrderBlockServiceImple.current(List.of(quarter("2026-12-10T09:45", 1, 2, 1, 2)), "FIFTEEN_MINUTE", at("2026-12-10", 10, 7)));
		assertFalse(OrderBlockServiceImple.current(List.of(quarter("2026-12-10T09:30", 1, 2, 1, 2)), "FIFTEEN_MINUTE", at("2026-12-10", 10, 7)));
	}

	@Test
	void theChartReadsTheStoredCandlesAndAsksNoSourceWhenTheyReachTheLastFinishedCandle() {
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		when(scans.findCandles(eq("ITC"), eq("ONE_DAY"), any())).thenReturn(weekdays("2026-01-01", "2026-12-09", 100));
		when(scans.findCandles("ITC", "FIFTEEN_MINUTE", "2026-12-10T00:00:00+05:30"))
				.thenReturn(List.of(quarter("2026-12-10T09:15", 101, 103, 100.5, 102), quarter("2026-12-10T09:30", 102, 106, 101, 105), quarter("2026-12-10T09:45", 105, 105.5, 99, 104)));
		YahooClient yahoo = mock(YahooClient.class);

		List<Bar> shown = chart(scans, yahoo).candles("ITC", "ONE_DAY", at("2026-12-10", 10, 7), 200);

		verify(scans).findCandles("ITC", "ONE_DAY", "2022-01-05T00:00:00+05:30");
		verify(yahoo, never()).dailyBars(any(), any(), any(), any());
		assertEquals("2026-05-25T00:00:00+05:30", shown.get(0).time(), "only the days asked for");
		// today so far, made of today's stored 15-minute candles
		Bar today = shown.get(shown.size() - 1);
		assertEquals("2026-12-10T00:00:00+05:30", today.time());
		assertEquals(101.0, today.open().doubleValue());
		assertEquals(106.0, today.high().doubleValue());
		assertEquals(99.0, today.low().doubleValue());
		assertEquals(104.0, today.close().doubleValue());
		assertEquals(1500, today.volume());
		verify(scans, never()).saveCandles(any(), any(), any(), any());
	}

	@Test
	void whenTheStoredCandlesAreBehindYahooBringsTheMissingDaysAndTheFinishedOnesAreStored() {
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		when(scans.findCandles(eq("ITC"), eq("ONE_DAY"), any())).thenReturn(weekdays("2026-01-01", "2026-12-07", 100));
		YahooClient yahoo = mock(YahooClient.class);
		when(yahoo.dailyBars(any(), any(), any(), any())).thenReturn(weekdays("2026-11-30", "2026-12-10", 100));

		List<Bar> shown = chart(scans, yahoo).candles("ITC", "ONE_DAY", at("2026-12-10", 10, 7), 1800);

		verify(yahoo).dailyBars("https://yahoo.example.test", "ITC.NS", LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 10));
		assertEquals(weekdays("2026-01-01", "2026-12-10", 100).size(), shown.size());
		ArgumentCaptor<List<Bar>> saved = bars();
		verify(scans).saveCandles(eq("ITC"), eq("ONE_DAY"), eq("yahoo"), saved.capture());
		assertEquals("2026-12-09T00:00:00+05:30", saved.getValue().get(saved.getValue().size() - 1).time(), "today's unfinished candle is shown but not stored");
		verify(scans, never()).deleteCandles(any(), any());
	}

	@Test
	void aRePricedHistoryOnTheChartIsTakenWholeAndReplacesTheStoredOne() {
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		when(scans.findCandles(eq("ITC"), eq("ONE_DAY"), any())).thenReturn(weekdays("2026-01-01", "2026-12-07", 100));
		YahooClient yahoo = mock(YahooClient.class);
		when(yahoo.dailyBars(any(), any(), eq(LocalDate.of(2026, 11, 30)), any())).thenReturn(weekdays("2026-11-30", "2026-12-10", 50));
		when(yahoo.dailyBars(any(), any(), eq(LocalDate.of(2022, 1, 5)), any())).thenReturn(weekdays("2022-01-05", "2026-12-10", 50));

		List<Bar> shown = chart(scans, yahoo).candles("ITC", "ONE_DAY", at("2026-12-10", 10, 7), 1800);

		assertTrue(shown.stream().allMatch(b -> b.close().doubleValue() == 50));
		verify(scans).deleteCandles("ITC", "ONE_DAY");
		verify(scans).deleteCandles("ITC", "FIFTEEN_MINUTE");
		verify(scans).saveCandles(eq("ITC"), eq("ONE_DAY"), eq("yahoo"), any());
	}

	@Test
	void whenYahooGivesNothingTheStoredCandlesStand() {
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		when(scans.findCandles(eq("ITC"), eq("ONE_DAY"), any())).thenReturn(weekdays("2026-01-01", "2026-12-07", 100));
		YahooClient yahoo = mock(YahooClient.class);
		when(yahoo.dailyBars(any(), any(), any(), any())).thenThrow(new IllegalStateException("HTTP 429"));

		List<Bar> shown = chart(scans, yahoo).candles("ITC", "ONE_DAY", at("2026-12-10", 10, 7), 1800);

		assertEquals("2026-12-07T00:00:00+05:30", shown.get(shown.size() - 1).time());
		verify(scans, never()).saveCandles(any(), any(), any(), any());
	}

	@Test
	void theFifteenMinuteChartIsToppedUpFromTheLastStoredDayOnlyWhenACandleIsMissing() {
		IfWealthOrderBlockDao scans = mock(IfWealthOrderBlockDao.class);
		List<Bar> upToDate = List.of(quarter("2026-12-09T15:15", 100, 101, 99, 100), quarter("2026-12-10T09:15", 100, 101, 99, 100), quarter("2026-12-10T09:30", 100, 101, 99, 100), quarter("2026-12-10T09:45", 100, 101, 99, 100));
		when(scans.findCandles(eq("ITC"), eq("FIFTEEN_MINUTE"), any())).thenReturn(upToDate);
		when(scans.findCandles(eq("SBIN"), eq("FIFTEEN_MINUTE"), any())).thenReturn(upToDate.subList(0, 2));
		YahooClient yahoo = mock(YahooClient.class);
		when(yahoo.quarterBars(any(), eq("SBIN.NS"), any(), any()))
				.thenReturn(List.of(quarter("2026-12-10T09:15", 100, 101, 99, 100), quarter("2026-12-10T09:30", 100, 101, 99, 100), quarter("2026-12-10T09:45", 100, 101, 99, 100), quarter("2026-12-10T10:00", 100, 101, 99, 100)));
		OrderBlockServiceImple service = chart(scans, yahoo);

		assertEquals(upToDate, service.candles("ITC", "FIFTEEN_MINUTE", at("2026-12-10", 10, 7), 10));
		verify(yahoo, never()).quarterBars(any(), any(), any(), any());

		List<Bar> shown = service.candles("SBIN", "FIFTEEN_MINUTE", at("2026-12-10", 10, 7), 10);
		verify(yahoo).quarterBars("https://yahoo.example.test", "SBIN.NS", LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 10));
		assertEquals(5, shown.size());
		ArgumentCaptor<List<Bar>> saved = bars();
		verify(scans).saveCandles(eq("SBIN"), eq("FIFTEEN_MINUTE"), eq("yahoo"), saved.capture());
		assertEquals(3, saved.getValue().size(), "the candle running at 10:07 is shown but not stored");
	}
}
