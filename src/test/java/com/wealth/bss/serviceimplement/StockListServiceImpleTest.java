package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthStockListDao;
import com.wealth.bss.config.ScripMasterClient;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.invest.StockDto;
import com.wealth.common.model.dto.invest.StockListDto;
import com.wealth.common.model.dto.invest.StockSearchRequestDto;

// The stock list: what is kept from Angel One's instrument master, how a search is cleaned, and when the daily refresh is due.
class StockListServiceImpleTest {

	private static final Instant NOW = Instant.parse("2026-12-03T05:00:00Z");

	private final IfWealthStockListDao dao = mock(IfWealthStockListDao.class);
	private final ScripMasterClient client = mock(ScripMasterClient.class);
	private Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

	private StockListServiceImple service() {
		return new StockListServiceImple(dao, client, clock);
	}

	private static StockSearchRequestDto request(String query, String exchange) {
		StockSearchRequestDto r = new StockSearchRequestDto();
		r.setQuery(query);
		r.setExchange(exchange);
		return r;
	}

	private static List<StockDto> many(int count) {
		List<StockDto> list = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			StockDto s = new StockDto();
			s.setExchange("NSE");
			s.setToken(String.valueOf(i + 1));
			s.setSymbol("S" + i + "-EQ");
			list.add(s);
		}
		return list;
	}

	@Test
	void keepsOnlyCashSharesOfNseAndBse() throws IOException {
		String master = "[" + "{\"token\":\"2885\",\"symbol\":\"RELIANCE-EQ\",\"name\":\"RELIANCE\",\"expiry\":\"\",\"strike\":\"-1.000000\",\"lotsize\":\"1\",\"instrumenttype\":\"\",\"exch_seg\":\"NSE\",\"tick_size\":\"5.000000\"},"
				+ "{\"token\":\"35003\",\"symbol\":\"RELIANCE26DEC26FUT\",\"name\":\"RELIANCE\",\"lotsize\":\"500\",\"instrumenttype\":\"FUTSTK\",\"exch_seg\":\"NFO\",\"tick_size\":\"5.000000\"},"
				+ "{\"token\":\"1234\",\"symbol\":\"NIFTY\",\"name\":\"NIFTY\",\"lotsize\":\"1\",\"instrumenttype\":\"AMXIDX\",\"exch_seg\":\"NSE\"},"
				+ "{\"token\":\"500325\",\"symbol\":\"RELIANCE\",\"name\":\"RELIANCE INDUSTRIES\",\"lotsize\":\"1\",\"instrumenttype\":\"\",\"exch_seg\":\"BSE\",\"tick_size\":\"1.000000\"},"
				+ "{\"token\":\"99\",\"symbol\":\"GOLDBEES-BE\",\"name\":\"GOLDBEES\",\"lotsize\":\"0\",\"instrumenttype\":\"\",\"exch_seg\":\"NSE\",\"tick_size\":\"x\"},"
				+ "{\"token\":\"abc\",\"symbol\":\"BAD-EQ\",\"name\":\"BAD\",\"instrumenttype\":\"\",\"exch_seg\":\"NSE\"},"
				+ "{\"token\":\"77\",\"symbol\":\"RELIANCE-W1\",\"name\":\"WARRANT\",\"instrumenttype\":\"\",\"exch_seg\":\"NSE\"}]";
		List<StockDto> kept = new ScripMasterClient().read(new ByteArrayInputStream(master.getBytes(StandardCharsets.UTF_8)));
		assertEquals(3, kept.size());
		assertEquals("NSE", kept.get(0).getExchange());
		assertEquals("RELIANCE-EQ", kept.get(0).getSymbol());
		assertEquals(Integer.valueOf(1), kept.get(0).getLotSize());
		assertEquals(new BigDecimal("0.0500"), kept.get(0).getTickSize());
		assertEquals("BSE", kept.get(1).getExchange());
		assertEquals("RELIANCE INDUSTRIES", kept.get(1).getName());
		assertNull(kept.get(2).getLotSize());
		assertNull(kept.get(2).getTickSize());
	}

	@Test
	void aMasterThatIsNotAListIsRefused() {
		assertThrows(IllegalStateException.class, () -> new ScripMasterClient().read(new ByteArrayInputStream("{\"a\":1}".getBytes(StandardCharsets.UTF_8))));
	}

	@Test
	void searchCleansTheTextAndAnswersWithTheTotal() {
		when(dao.search(eq(""), anyString(), anyString(), anyString(), anyInt())).thenReturn(many(2));
		when(dao.count()).thenReturn(4321L);
		when(dao.latestRefresh()).thenReturn(Timestamp.from(NOW));
		StockListDto answer = service().search(request("  rel_%ia;nce  ", " "));
		verify(dao).search("", "RELIANCE%", "% RELIANCE%", "RELIANCE", 50);
		assertEquals(2, answer.getStocks().size());
		assertEquals(4321L, answer.getTotal());
		assertEquals("2026-12-03T05:00:00Z", answer.getRefreshedAt());
	}

	@Test
	void anEmptySearchListsTheFirstSharesAndAnEmptyListHasNoRefreshTime() {
		when(dao.search(eq("BSE"), any(), any(), any(), anyInt())).thenReturn(List.of());
		StockListDto answer = service().search(request(null, "bse"));
		verify(dao).search("BSE", "%", "% %", "", 50);
		assertEquals("", answer.getRefreshedAt());
	}

	@Test
	void badSearchesAreRefused() {
		StockListServiceImple service = service();
		assertEquals(BaseError.INVALID_REQUEST, assertThrows(KarthiException.class, () -> service.search(request("x".repeat(41), null))).getMessage());
		assertEquals(BaseError.INVALID_REQUEST, assertThrows(KarthiException.class, () -> service.search(request("tcs", "NFO"))).getMessage());
		verify(dao, never()).search(any(), any(), any(), any(), anyInt());
	}

	@Test
	void refreshReplacesTheListOnlyWhenItLooksComplete() {
		when(client.download(any())).thenReturn(many(10));
		assertFalse(service().refresh());
		verify(dao, never()).replaceAll(any(), any());
		List<StockDto> full = many(1500);
		when(client.download(any())).thenReturn(full);
		when(dao.replaceAll(any(), any())).thenReturn(1500);
		assertTrue(service().refresh());
		ArgumentCaptor<Timestamp> stamp = ArgumentCaptor.forClass(Timestamp.class);
		verify(dao).replaceAll(eq(full), stamp.capture());
		assertEquals(NOW, stamp.getValue().toInstant());
	}

	@Test
	void aFailedDownloadKeepsTheOldList() {
		when(client.download(any())).thenThrow(new IllegalStateException("The stock list could not be read"));
		assertFalse(service().refresh());
		verify(dao, never()).replaceAll(any(), any());
	}

	@Test
	void theRefreshIsDueWhenTheListIsEmptyOrOldAndChecksOnceAnHour() {
		StockListServiceImple service = service();
		when(dao.latestRefresh()).thenReturn(null);
		List<BooleanSupplier> due = service.dueTasks();
		assertEquals(1, due.size());
		assertTrue(service.dueTasks().isEmpty());
		clock = Clock.fixed(NOW.plusSeconds(3 * 3600), ZoneOffset.UTC);
		StockListServiceImple later = service();
		when(dao.latestRefresh()).thenReturn(Timestamp.from(NOW.minusSeconds(21 * 3600)));
		assertEquals(1, later.dueTasks().size());
		StockListServiceImple fresh = service();
		when(dao.latestRefresh()).thenReturn(Timestamp.from(NOW));
		assertTrue(fresh.dueTasks().isEmpty());
	}
}
