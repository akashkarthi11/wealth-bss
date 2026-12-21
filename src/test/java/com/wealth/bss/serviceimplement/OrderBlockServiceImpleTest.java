package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.wealth.bss.config.AngelOneClient.Bar;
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
}
