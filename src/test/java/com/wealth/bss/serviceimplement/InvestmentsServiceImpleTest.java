package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthAccountDao;
import com.wealth.bss.common.model.dao.IfWealthInvestmentDao;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.bss.common.model.entity.WealthHoldingDetailEntity;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.common.model.dto.CachedValueDto;
import com.wealth.common.model.dto.invest.HoldingDto;
import com.wealth.common.model.dto.invest.InvestmentsDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class InvestmentsServiceImpleTest {

	private IfWealthInvestmentDao dao;
	private IfNexusReadService nexus;
	private IfWealthAccountDao accounts;
	private IfRequestContextService context;
	private InvestmentsServiceImple service;

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthInvestmentDao.class);
		nexus = mock(IfNexusReadService.class);
		nexusPassesThrough(nexus);
		accounts = mock(IfWealthAccountDao.class);
		context = mock(IfRequestContextService.class);
		service = new InvestmentsServiceImple(dao, nexus, accounts, context);
		RequestHeaderUtil.setUserId("2a7014a8-9cf0-4d39-bed2-c83a83eddf0c");
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	// The nexus is not under test here: it hands the loader's result straight back, stamped with a read time.
	@SuppressWarnings({ "unchecked", "rawtypes" })
	private void nexusPassesThrough(IfNexusReadService nexus) {
		org.mockito.stubbing.Answer<Object> answer = invocation -> {
			CachedValueDto cached = new CachedValueDto();
			cached.setData(((java.util.function.Supplier) invocation.getArgument(2)).get());
			cached.setFetchedAt(java.sql.Timestamp.valueOf("2026-11-27 10:00:00"));
			return cached;
		};
		when(nexus.read(any(), any(Class.class), any(java.util.function.Supplier.class))).thenAnswer(answer);
		when(nexus.hardRefresh(any(), any(Class.class), any(java.util.function.Supplier.class))).thenAnswer(answer);
	}

	@Test
	void theCashOfEachBrokerIsKeptApart() {
		com.wealth.bss.common.model.entity.WealthAccountBalanceEntity angel = cash("a1", "Angel One", "22.83", "2026-12-25 09:15:00");
		com.wealth.bss.common.model.entity.WealthAccountBalanceEntity upstox = cash("u1", "Upstox", "-708.00", "2026-12-10 12:00:00");
		when(dao.findHoldingDetailsByUser(any())).thenReturn(List.of());
		when(dao.findHoldingAccountCashByUser(any())).thenReturn(List.of(angel, upstox));

		InvestmentsDto result = service.list();

		assertEquals(2, result.getBrokerCash().size());
		assertEquals("Angel One", result.getBrokerCash().get(0).getBroker());
		assertEquals(new BigDecimal("22.83"), result.getBrokerCash().get(0).getAmount());
		assertEquals("Upstox", result.getBrokerCash().get(1).getBroker());
		assertEquals(new BigDecimal("-708.00"), result.getBrokerCash().get(1).getAmount());
		assertEquals(java.sql.Timestamp.valueOf("2026-12-10 12:00:00"), result.getBrokerCash().get(1).getAsOf());
	}

	private com.wealth.bss.common.model.entity.WealthAccountBalanceEntity cash(String accountId, String broker, String amount, String asOf) {
		com.wealth.bss.common.model.entity.WealthAccountBalanceEntity row = new com.wealth.bss.common.model.entity.WealthAccountBalanceEntity();
		row.setAccountId(accountId);
		row.setBankName(broker);
		row.setBalance(new BigDecimal(amount));
		row.setAsOf(java.sql.Timestamp.valueOf(asOf));
		return row;
	}

	@Test
	void theListComesThroughTheNexusStampedAndTheRefreshButtonAsksForAHardRefresh() {
		when(dao.findHoldingDetailsByUser(any())).thenReturn(List.of());

		InvestmentsDto result = service.list();
		service.refresh();

		verify(nexus).read(org.mockito.ArgumentMatchers.eq("investments"), org.mockito.ArgumentMatchers.eq(InvestmentsDto.class), any());
		verify(nexus).hardRefresh(org.mockito.ArgumentMatchers.eq("investments"), org.mockito.ArgumentMatchers.eq(InvestmentsDto.class), any());
		assertEquals(Timestamp.valueOf("2026-11-27 10:00:00"), result.getFetchedAt());
		assertEquals(false, result.isStale());
	}

	private WealthHoldingDetailEntity row(String symbol, String currency, String quantity, String invested, String price) {
		WealthHoldingDetailEntity e = new WealthHoldingDetailEntity();
		e.setAccountId("acc");
		e.setBankName("Angel One");
		e.setAccountName("Demat");
		e.setAccountCurrency("INR");
		e.setSymbol(symbol);
		e.setName(symbol);
		e.setCurrency(currency);
		e.setUnit("share");
		e.setAssetClass("indian_equity");
		e.setQuantity(new BigDecimal(quantity));
		e.setInvestedValue(invested == null ? null : new BigDecimal(invested));
		e.setPrice(price == null ? null : new BigDecimal(price));
		e.setPriceAsOf(Timestamp.valueOf("2026-11-26 18:30:00"));
		e.setStatus("active");
		return e;
	}

	@Test
	void eachHoldingGetsAnAveragePriceValueAndGainAndTheTotalsCoverPricedRupeeHoldings() {
		when(dao.findHoldingDetailsByUser(any())).thenReturn(List.of(row("AAA", "INR", "10", "1000", "120"), row("BBB", "INR", "4", "400", "90"), row("CCC", "INR", "5", "250", null)));

		InvestmentsDto result = service.list();

		HoldingDto a = result.getHoldings().get(0);
		assertEquals(0, new BigDecimal("100.0000").compareTo(a.getAveragePrice()));
		assertEquals(0, new BigDecimal("1200.00").compareTo(a.getCurrentValue()));
		assertEquals(0, new BigDecimal("200.00").compareTo(a.getGain()));
		assertEquals(0, new BigDecimal("20.00").compareTo(a.getGainPercent()));
		assertEquals(0, new BigDecimal("-40.00").compareTo(result.getHoldings().get(1).getGain()));
		HoldingDto c = result.getHoldings().get(2);
		assertNull(c.getCurrentValue());
		assertNull(c.getGain());
		assertEquals(3, result.getHoldingCount());
		assertEquals(1, result.getUnpricedCount());
		assertEquals(0, new BigDecimal("1400").compareTo(result.getInvested()));
		assertEquals(0, new BigDecimal("1560.00").compareTo(result.getCurrentValue()));
		assertEquals(0, new BigDecimal("160.00").compareTo(result.getGain()));
		assertEquals(0, new BigDecimal("11.43").compareTo(result.getGainPercent()));
	}

	@Test
	void aForeignHoldingShowsNoGainAndIsValuedInRupeesInTheTotalValueOnly() {
		WealthHoldingDetailEntity usd = row("NVDA", "USD", "2", "500", "150");
		usd.setFxToInr(new BigDecimal("80"));
		when(dao.findHoldingDetailsByUser(any())).thenReturn(List.of(usd));

		InvestmentsDto result = service.list();

		assertEquals(0, new BigDecimal("300.00").compareTo(result.getHoldings().get(0).getCurrentValue()));
		assertNull(result.getHoldings().get(0).getGain());
		assertEquals(0, new BigDecimal("24000.00").compareTo(result.getCurrentValue()));
		assertEquals(0, BigDecimal.ZERO.compareTo(result.getInvested()));
		assertNull(result.getGainPercent());
	}

	@Test
	void aPricedHoldingWithoutAnInvestedAmountCountsInTheValueButNotInTheGain() {
		when(dao.findHoldingDetailsByUser(any())).thenReturn(List.of(row("AAA", "INR", "10", "1000", "120"), row("DDD", "INR", "3", null, "100")));

		InvestmentsDto result = service.list();

		assertEquals(0, new BigDecimal("1500.00").compareTo(result.getCurrentValue()));
		assertEquals(0, new BigDecimal("1000").compareTo(result.getInvested()));
		assertEquals(0, new BigDecimal("200.00").compareTo(result.getGain()));
	}

	@Test
	void noHoldingsGiveEmptyTotals() {
		when(dao.findHoldingDetailsByUser(any())).thenReturn(List.of());

		InvestmentsDto result = service.list();

		assertEquals(0, result.getHoldingCount());
		assertEquals(0, BigDecimal.ZERO.compareTo(result.getInvested()));
		assertNull(result.getGainPercent());
	}

	// ---- a holding added by hand (admin) ----

	private static final String ACCOUNT_ID = "11111111-2222-3333-4444-555555555555";

	private void account(String subtype, String status, String currency) {
		com.wealth.bss.common.model.entity.WealthAccountSubtypeEntity type = new com.wealth.bss.common.model.entity.WealthAccountSubtypeEntity();
		type.setCode(subtype);
		type.setValuation("holdings");
		com.wealth.bss.common.model.entity.WealthAccountSubtypeEntity savings = new com.wealth.bss.common.model.entity.WealthAccountSubtypeEntity();
		savings.setCode("savings");
		savings.setValuation("balance");
		org.mockito.Mockito.when(accounts.findAllSubtypes()).thenReturn(java.util.List.of(type, savings));
		com.wealth.bss.common.model.entity.WealthAccountEntity entity = new com.wealth.bss.common.model.entity.WealthAccountEntity();
		entity.setId(ACCOUNT_ID);
		entity.setSubtypeCode(subtype);
		entity.setStatus(status);
		entity.setCurrency(currency);
		org.mockito.Mockito.when(accounts.findById(org.mockito.ArgumentMatchers.any())).thenReturn(entity);
		org.mockito.Mockito.when(dao.saveHolding(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenReturn("inst-1");
	}

	private com.wealth.common.model.dto.invest.HoldingSaveRequestDto holdingOf(String assetClass, String name, String unit, String quantity) {
		com.wealth.common.model.dto.invest.HoldingSaveRequestDto request = new com.wealth.common.model.dto.invest.HoldingSaveRequestDto();
		request.setAccountId(ACCOUNT_ID);
		request.setAssetClass(assetClass);
		request.setName(name);
		request.setUnit(unit);
		request.setQuantity(new BigDecimal(quantity));
		request.setInvestedValue(new BigDecimal("5000"));
		request.setPrice(new BigDecimal("612.45"));
		return request;
	}

	@Test
	void anAdminAddsAMutualFundByHandAndItsPriceIsSavedAsAManualPrice() {
		account("mutual_fund", "active", "INR");
		WealthHoldingDetailEntity row = new WealthHoldingDetailEntity();
		row.setAccountId(ACCOUNT_ID);
		row.setInstrumentId("inst-1");
		row.setQuantity(new BigDecimal("10"));
		row.setPrice(new BigDecimal("612.45"));
		row.setCurrency("INR");
		org.mockito.Mockito.when(dao.findHoldingDetailsByUser(org.mockito.ArgumentMatchers.any())).thenReturn(java.util.List.of(row));

		var saved = service.saveHolding(holdingOf("indian_mutual_fund", "Parag Parikh Flexi Cap", "unit", "10"));

		org.mockito.Mockito.verify(dao).saveHolding(org.mockito.ArgumentMatchers.eq("owner"), org.mockito.ArgumentMatchers.eq(ACCOUNT_ID), org.mockito.ArgumentMatchers.eq("manual"),
				org.mockito.ArgumentMatchers.argThat(h -> "PARAG-PARIKH-FLEXI-CAP".equals(h.getInstrument().getSymbol()) && "indian_mutual_fund".equals(h.getInstrument().getAssetClass())
						&& "unit".equals(h.getInstrument().getUnit()) && "INR".equals(h.getInstrument().getCurrency()) && new BigDecimal("612.45").equals(h.getLastPrice())
						&& new BigDecimal("10").equals(h.getQuantity())));
		org.mockito.Mockito.verify(nexus).evict("investments", "2a7014a8-9cf0-4d39-bed2-c83a83eddf0c");
		org.mockito.Mockito.verify(nexus).evict("accounts-overview", "2a7014a8-9cf0-4d39-bed2-c83a83eddf0c");
		org.junit.jupiter.api.Assertions.assertEquals(0, new BigDecimal("6124.50").compareTo(saved.getCurrentValue()));
	}

	@Test
	void digitalGoldIsHeldInGramsAndTheAssetClassMustFitTheAccountType() {
		account("digital_gold", "active", "INR");
		service.saveHolding(holdingOf("precious_metal", "Gold", "g", "2.5"));
		org.mockito.Mockito.verify(dao).saveHolding(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
				org.mockito.ArgumentMatchers.argThat(h -> "GOLD".equals(h.getInstrument().getSymbol()) && "g".equals(h.getInstrument().getUnit())));

		org.junit.jupiter.api.Assertions.assertEquals(BaseError.HOLDING_ACCOUNT_INVALID, org.junit.jupiter.api.Assertions
				.assertThrows(KarthiException.class, () -> service.saveHolding(holdingOf("indian_mutual_fund", "A fund", "unit", "1"))).getMessage());
	}

	@Test
	void theAccountMustBeTheCallersActiveHoldingsAccount() {
		account("savings", "active", "INR");
		org.junit.jupiter.api.Assertions.assertEquals(BaseError.HOLDING_ACCOUNT_INVALID, org.junit.jupiter.api.Assertions
				.assertThrows(KarthiException.class, () -> service.saveHolding(holdingOf("precious_metal", "Gold", "g", "1"))).getMessage());
		account("digital_gold", "closed", "INR");
		org.junit.jupiter.api.Assertions.assertEquals(BaseError.HOLDING_ACCOUNT_INVALID, org.junit.jupiter.api.Assertions
				.assertThrows(KarthiException.class, () -> service.saveHolding(holdingOf("precious_metal", "Gold", "g", "1"))).getMessage());
		org.mockito.Mockito.when(accounts.findById(org.mockito.ArgumentMatchers.any())).thenReturn(null);
		org.junit.jupiter.api.Assertions.assertEquals(BaseError.HOLDING_ACCOUNT_INVALID, org.junit.jupiter.api.Assertions
				.assertThrows(KarthiException.class, () -> service.saveHolding(holdingOf("precious_metal", "Gold", "g", "1"))).getMessage());
		org.mockito.Mockito.verify(dao, org.mockito.Mockito.never()).saveHolding(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
				org.mockito.ArgumentMatchers.any());
	}

	@Test
	void theNameUnitQuantityPriceAndDateAreChecked() {
		account("digital_gold", "active", "INR");
		for (var bad : java.util.List.of(holdingOf("precious_metal", " ", "g", "1"), holdingOf("precious_metal", "Gold", "kg", "1"), holdingOf("precious_metal", "Gold", "g", "0"),
				holdingOf("precious_metal", "x".repeat(81), "g", "1"))) {
			org.junit.jupiter.api.Assertions.assertEquals(BaseError.HOLDING_INVALID, org.junit.jupiter.api.Assertions.assertThrows(KarthiException.class, () -> service.saveHolding(bad)).getMessage());
		}
		var noPrice = holdingOf("precious_metal", "Gold", "g", "1");
		noPrice.setPrice(BigDecimal.ZERO);
		var future = holdingOf("precious_metal", "Gold", "g", "1");
		future.setAsOf(new java.sql.Timestamp(System.currentTimeMillis() + 3_600_000L));
		for (var bad : java.util.List.of(noPrice, future)) {
			org.junit.jupiter.api.Assertions.assertEquals(BaseError.HOLDING_INVALID, org.junit.jupiter.api.Assertions.assertThrows(KarthiException.class, () -> service.saveHolding(bad)).getMessage());
		}
		org.mockito.Mockito.verify(dao, org.mockito.Mockito.never()).saveHolding(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
				org.mockito.ArgumentMatchers.any());
	}

	@Test
	void aNonAdminSavesAHoldingInTheirOwnInvestmentAccount() {
		account("digital_gold", "active", "INR");
		org.mockito.Mockito.doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireAdmin();

		service.saveHolding(holdingOf("precious_metal", "Gold", "g", "1"));

		org.mockito.Mockito.verify(dao).saveHolding(org.mockito.ArgumentMatchers.eq("owner"), org.mockito.ArgumentMatchers.eq(ACCOUNT_ID), org.mockito.ArgumentMatchers.eq("manual"),
				org.mockito.ArgumentMatchers.any());
		org.mockito.Mockito.verify(context, org.mockito.Mockito.never()).requireAdmin();
	}

	// ---- closing a holding (any signed-in user, own account) ----

	private static final String INSTRUMENT_ID = "99999999-8888-7777-6666-555555555555";

	private com.wealth.common.model.dto.invest.HoldingCloseRequestDto closeOf(String accountId, String instrumentId) {
		com.wealth.common.model.dto.invest.HoldingCloseRequestDto request = new com.wealth.common.model.dto.invest.HoldingCloseRequestDto();
		request.setAccountId(accountId);
		request.setInstrumentId(instrumentId);
		return request;
	}

	private void activeHolding(String priceSource) {
		WealthHoldingDetailEntity row = new WealthHoldingDetailEntity();
		row.setAccountId(ACCOUNT_ID);
		row.setInstrumentId(INSTRUMENT_ID);
		row.setQuantity(new BigDecimal("1"));
		when(dao.findHoldingDetailsByUser(any())).thenReturn(List.of(row));
		when(dao.findInstrumentPriceSource(INSTRUMENT_ID)).thenReturn(priceSource);
		when(dao.closeHolding(any(), any(), any())).thenReturn(1);
	}

	@Test
	void aNonAdminClosesTheirOwnManualHoldingAndGetsTheRefreshedListAndTheCachesAreDropped() {
		account("digital_gold", "active", "INR");
		activeHolding("manual");
		org.mockito.Mockito.doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireAdmin();

		InvestmentsDto result = service.closeHolding(closeOf(ACCOUNT_ID, INSTRUMENT_ID));

		verify(dao).closeHolding("owner", ACCOUNT_ID, INSTRUMENT_ID);
		verify(nexus).evict("investments", "2a7014a8-9cf0-4d39-bed2-c83a83eddf0c");
		verify(nexus).evict("accounts-overview", "2a7014a8-9cf0-4d39-bed2-c83a83eddf0c");
		verify(nexus).hardRefresh(org.mockito.ArgumentMatchers.eq("investments"), org.mockito.ArgumentMatchers.eq(InvestmentsDto.class), any());
		org.junit.jupiter.api.Assertions.assertNotNull(result);
	}

	@Test
	void aHoldingOfAnotherUsersOrANonInvestmentOrClosedAccountIsRefused() {
		activeHolding("manual");
		when(accounts.findById(any())).thenReturn(null);
		assertEquals(BaseError.HOLDING_ACCOUNT_INVALID, org.junit.jupiter.api.Assertions.assertThrows(KarthiException.class, () -> service.closeHolding(closeOf(ACCOUNT_ID, INSTRUMENT_ID))).getMessage());
		account("savings", "active", "INR");
		com.wealth.bss.common.model.entity.WealthAccountSubtypeEntity balance = new com.wealth.bss.common.model.entity.WealthAccountSubtypeEntity();
		balance.setCode("savings");
		balance.setValuation("balance");
		org.mockito.Mockito.when(accounts.findAllSubtypes()).thenReturn(java.util.List.of(balance));
		assertEquals(BaseError.HOLDING_ACCOUNT_INVALID, org.junit.jupiter.api.Assertions.assertThrows(KarthiException.class, () -> service.closeHolding(closeOf(ACCOUNT_ID, INSTRUMENT_ID))).getMessage());
		account("digital_gold", "closed", "INR");
		assertEquals(BaseError.HOLDING_ACCOUNT_INVALID, org.junit.jupiter.api.Assertions.assertThrows(KarthiException.class, () -> service.closeHolding(closeOf(ACCOUNT_ID, INSTRUMENT_ID))).getMessage());
		verify(dao, org.mockito.Mockito.never()).closeHolding(any(), any(), any());
	}

	@Test
	void aBrokerPricedOrMissingHoldingIsRefusedAndNothingIsClosed() {
		account("digital_gold", "active", "INR");
		activeHolding("angel-one");
		assertEquals(BaseError.HOLDING_INVALID, org.junit.jupiter.api.Assertions.assertThrows(KarthiException.class, () -> service.closeHolding(closeOf(ACCOUNT_ID, INSTRUMENT_ID))).getMessage());
		when(dao.findHoldingDetailsByUser(any())).thenReturn(List.of());
		when(dao.findInstrumentPriceSource(INSTRUMENT_ID)).thenReturn("manual");
		assertEquals(BaseError.HOLDING_INVALID, org.junit.jupiter.api.Assertions.assertThrows(KarthiException.class, () -> service.closeHolding(closeOf(ACCOUNT_ID, INSTRUMENT_ID))).getMessage());
		verify(dao, org.mockito.Mockito.never()).closeHolding(any(), any(), any());
	}

	@Test
	void badIdsAreRefusedBeforeAnythingIsRead() {
		for (var bad : java.util.List.of(closeOf("nope", INSTRUMENT_ID), closeOf(ACCOUNT_ID, "nope"), closeOf(null, INSTRUMENT_ID), closeOf(ACCOUNT_ID, null))) {
			assertEquals(BaseError.INVALID_REQUEST, org.junit.jupiter.api.Assertions.assertThrows(KarthiException.class, () -> service.closeHolding(bad)).getMessage());
		}
		org.junit.jupiter.api.Assertions.assertThrows(KarthiException.class, () -> service.closeHolding(null));
		verify(accounts, org.mockito.Mockito.never()).findById(any());
		verify(dao, org.mockito.Mockito.never()).closeHolding(any(), any(), any());
	}

	@Test
	void thePriceHistoryListsEveryHeldStockWithItsStoredClosesTheSourceAndTheMinimum() {
		com.wealth.bss.common.model.entity.WealthPriceHistoryRowEntity hal = new com.wealth.bss.common.model.entity.WealthPriceHistoryRowEntity();
		hal.setSymbol("HAL");
		hal.setName("HAL");
		hal.setExchange("NSE");
		hal.setDays(285);
		hal.setFirstAsOf(java.sql.Timestamp.valueOf("2025-10-07 15:30:00"));
		hal.setLastAsOf(java.sql.Timestamp.valueOf("2026-11-27 15:30:00"));
		hal.setOtherRows(11);
		hal.setOtherLastAsOf(java.sql.Timestamp.valueOf("2026-11-30 10:27:00"));
		com.wealth.bss.common.model.entity.WealthPriceHistoryRowEntity bel = new com.wealth.bss.common.model.entity.WealthPriceHistoryRowEntity();
		bel.setSymbol("BEL");
		bel.setName("BEL");
		when(dao.findPriceHistoryAll("angel-one-eod")).thenReturn(java.util.List.of(hal, bel));

		com.wealth.common.model.dto.invest.PriceHistoryDto result = service.priceHistory();

		org.junit.jupiter.api.Assertions.assertEquals("angel-one-eod", result.getSource());
		org.junit.jupiter.api.Assertions.assertTrue(result.isEveryone(), "an admin sees every stock anyone holds");
		org.junit.jupiter.api.Assertions.assertEquals(200, result.getMinDays());
		org.junit.jupiter.api.Assertions.assertEquals(2, result.getStocks().size());
		org.junit.jupiter.api.Assertions.assertEquals("HAL", result.getStocks().get(0).getSymbol());
		org.junit.jupiter.api.Assertions.assertEquals(285, result.getStocks().get(0).getDays());
		org.junit.jupiter.api.Assertions.assertEquals(java.sql.Timestamp.valueOf("2025-10-07 15:30:00"), result.getStocks().get(0).getFirstDay());
		org.junit.jupiter.api.Assertions.assertEquals(java.sql.Timestamp.valueOf("2026-11-27 15:30:00"), result.getStocks().get(0).getLastDay());
		org.junit.jupiter.api.Assertions.assertEquals(11, result.getStocks().get(0).getOtherRows());
		org.junit.jupiter.api.Assertions.assertEquals(0, result.getStocks().get(1).getDays(), "a stock with no closes stays in the list");
		org.junit.jupiter.api.Assertions.assertNull(result.getStocks().get(1).getFirstDay());
		org.junit.jupiter.api.Assertions.assertNull(result.getStocks().get(1).getLastDay());
	}

	@Test
	void aUserWhoIsNotAnAdminSeesTheSameListOfEveryStockAnyoneHoldsAndIsOnlyToldTheyCannotFetch() {
		org.mockito.Mockito.doThrow(new com.wealth.common.generic.KarthiException(com.wealth.common.generic.BaseError.PROVIDER_INVALID)).when(context).requireAdmin();
		when(dao.findPriceHistoryAll("angel-one-eod")).thenReturn(java.util.List.of(historyRow("HAL", "NSE"), historyRow("ITC", "NSE")));

		com.wealth.common.model.dto.invest.PriceHistoryDto result = service.priceHistory();

		org.junit.jupiter.api.Assertions.assertFalse(result.isEveryone(), "the flag only says the caller is not an admin");
		org.junit.jupiter.api.Assertions.assertEquals(2, result.getStocks().size());
		org.junit.jupiter.api.Assertions.assertEquals("HAL", result.getStocks().get(0).getSymbol());
		org.mockito.Mockito.verify(dao, org.mockito.Mockito.never()).findPriceHistoryByUser(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
	}

	private static com.wealth.bss.common.model.entity.WealthPriceHistoryRowEntity historyRow(String symbol, String exchange) {
		com.wealth.bss.common.model.entity.WealthPriceHistoryRowEntity row = new com.wealth.bss.common.model.entity.WealthPriceHistoryRowEntity();
		row.setSymbol(symbol);
		row.setName(symbol + " Ltd");
		row.setExchange(exchange);
		return row;
	}

	private static com.wealth.bss.common.model.entity.WealthInstrumentEntity instrument(String id, String symbol, String exchange) {
		com.wealth.bss.common.model.entity.WealthInstrumentEntity item = new com.wealth.bss.common.model.entity.WealthInstrumentEntity();
		item.setId(id);
		item.setSymbol(symbol);
		item.setExchange(exchange);
		return item;
	}

	private static com.wealth.bss.common.model.entity.WealthDailyCloseEntity close(String day, String price) {
		com.wealth.bss.common.model.entity.WealthDailyCloseEntity close = new com.wealth.bss.common.model.entity.WealthDailyCloseEntity();
		close.setAsOf(java.sql.Timestamp.valueOf(day + " 00:00:00"));
		close.setPrice(new java.math.BigDecimal(price));
		return close;
	}

	private static com.wealth.common.model.dto.invest.PriceChartRequestDto ask(String symbol) {
		com.wealth.common.model.dto.invest.PriceChartRequestDto request = new com.wealth.common.model.dto.invest.PriceChartRequestDto();
		request.setSymbol(symbol);
		return request;
	}

	@Test
	void theChartOfAStockOnTheListGivesItsStoredClosesOldestFirst() {
		when(dao.findPriceHistoryAll("angel-one-eod")).thenReturn(java.util.List.of(historyRow("HAL", "NSE"), historyRow("BEL", "NSE")));
		when(dao.findHeldInstruments()).thenReturn(java.util.List.of(instrument("i-bel", "BEL", "NSE"), instrument("i-hal", "HAL", "NSE")));
		when(dao.findDailyCloses("i-hal", "angel-one-eod")).thenReturn(java.util.List.of(close("2026-11-26", "4301.50"), close("2026-11-27", "4350.25")));

		com.wealth.common.model.dto.invest.PriceChartDto result = service.priceCloses(ask(" hal "));

		org.junit.jupiter.api.Assertions.assertEquals("HAL", result.getSymbol());
		org.junit.jupiter.api.Assertions.assertEquals("HAL Ltd", result.getName());
		org.junit.jupiter.api.Assertions.assertEquals(2, result.getCloses().size());
		org.junit.jupiter.api.Assertions.assertEquals(new java.math.BigDecimal("4301.50"), result.getCloses().get(0).getClose());
		org.junit.jupiter.api.Assertions.assertEquals(java.sql.Timestamp.valueOf("2026-11-27 00:00:00"), result.getCloses().get(1).getDay());
	}

	@Test
	void aStockNobodyHoldsIsRefusedAndItsClosesAreNeverRead() {
		when(dao.findPriceHistoryAll("angel-one-eod")).thenReturn(java.util.List.of(historyRow("ITC", "NSE")));

		com.wealth.common.generic.KarthiException refused = org.junit.jupiter.api.Assertions.assertThrows(com.wealth.common.generic.KarthiException.class, () -> service.priceCloses(ask("HAL")));

		org.junit.jupiter.api.Assertions.assertEquals(com.wealth.common.generic.BaseError.INVALID_REQUEST, refused.getMessage());
		org.mockito.Mockito.verify(dao, org.mockito.Mockito.never()).findDailyCloses(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
	}

	@Test
	void aUserWhoIsNotAnAdminCanChartAnyStockOnTheCommonList() {
		org.mockito.Mockito.doThrow(new com.wealth.common.generic.KarthiException(com.wealth.common.generic.BaseError.PROVIDER_INVALID)).when(context).requireAdmin();
		when(dao.findPriceHistoryAll("angel-one-eod")).thenReturn(java.util.List.of(historyRow("HAL", "NSE")));
		when(dao.findHeldInstruments()).thenReturn(java.util.List.of(instrument("i-hal", "HAL", "NSE")));
		when(dao.findDailyCloses("i-hal", "angel-one-eod")).thenReturn(java.util.List.of(close("2026-11-27", "4350.25")));

		com.wealth.common.model.dto.invest.PriceChartDto result = service.priceCloses(ask("HAL"));

		org.junit.jupiter.api.Assertions.assertEquals(1, result.getCloses().size());
		org.mockito.Mockito.verify(dao, org.mockito.Mockito.never()).findPriceHistoryByUser(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
	}

	@Test
	void aMissingOrTooLongSymbolIsRefusedBeforeAnythingIsRead() {
		for (String bad : new String[] { null, "", "   ", "X".repeat(41) }) {
			com.wealth.common.generic.KarthiException refused = org.junit.jupiter.api.Assertions.assertThrows(com.wealth.common.generic.KarthiException.class, () -> service.priceCloses(ask(bad)));
			org.junit.jupiter.api.Assertions.assertEquals(com.wealth.common.generic.BaseError.INVALID_REQUEST, refused.getMessage());
		}
		org.junit.jupiter.api.Assertions.assertThrows(com.wealth.common.generic.KarthiException.class, () -> service.priceCloses(null));
		org.mockito.Mockito.verify(dao, org.mockito.Mockito.never()).findPriceHistoryAll(org.mockito.ArgumentMatchers.any());
	}

	@Test
	void theCloseOfTheSameSymbolOnAnotherExchangeIsNotMixedIn() {
		when(dao.findPriceHistoryAll("angel-one-eod")).thenReturn(java.util.List.of(historyRow("HAL", "BSE")));
		when(dao.findHeldInstruments()).thenReturn(java.util.List.of(instrument("i-nse", "HAL", "NSE"), instrument("i-bse", "HAL", "BSE")));
		when(dao.findDailyCloses("i-bse", "angel-one-eod")).thenReturn(java.util.List.of(close("2026-11-27", "4350.25")));

		com.wealth.common.model.dto.invest.PriceChartDto result = service.priceCloses(ask("HAL"));

		org.junit.jupiter.api.Assertions.assertEquals(1, result.getCloses().size());
		org.mockito.Mockito.verify(dao, org.mockito.Mockito.never()).findDailyCloses(org.mockito.ArgumentMatchers.eq("i-nse"), org.mockito.ArgumentMatchers.any());
	}
}
