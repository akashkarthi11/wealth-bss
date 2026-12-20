package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthTaxDao;
import com.wealth.bss.common.model.entity.WealthTaxRuleEntity;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.tax.TaxIncomeLineDto;
import com.wealth.common.model.dto.tax.TaxInputsDto;
import com.wealth.common.model.dto.tax.TaxRequestDto;
import com.wealth.common.model.dto.tax.TaxSummaryDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class TaxServiceImpleTest {

	private static final String USER = "11111111-1111-1111-1111-111111111111";
	private static final String NEW = "{\"slabs\":[[400000,0],[800000,5],[1200000,10],[1600000,15],[2000000,20],[2400000,25],[null,30]],\"standardDeduction\":75000,\"rebateLimit\":1200000,"
			+ "\"rebateMax\":60000,\"marginalRelief\":true,\"cessPercent\":4,\"surcharge\":[[5000000,10]],\"stcgEquity\":20,\"ltcgEquity\":12.5,\"ltcgEquityExempt\":125000,\"ltcgOther\":12.5}";
	private static final String OLD = "{\"slabs\":[[250000,0],[500000,5],[1000000,20],[null,30]],\"standardDeduction\":50000,\"rebateLimit\":500000,\"rebateMax\":12500,"
			+ "\"marginalRelief\":false,\"cessPercent\":4,\"surcharge\":[[5000000,10]],\"stcgEquity\":20,\"ltcgEquity\":12.5,\"ltcgEquityExempt\":125000,\"ltcgOther\":12.5}";

	private IfWealthTaxDao dao;
	private TaxServiceImple service;

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthTaxDao.class);
		service = new TaxServiceImple(dao);
		RequestHeaderUtil.setUserId(USER);
		when(dao.findRules(2026)).thenReturn(List.of(rule("new", NEW, false), rule("old", OLD, false)));
		when(dao.findBondInterest(any(), any(), any())).thenReturn(line("Bond interest", "0", 0));
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static WealthTaxRuleEntity rule(String regime, String json, boolean verified) {
		WealthTaxRuleEntity row = new WealthTaxRuleEntity();
		row.setRegime(regime);
		row.setRules(json);
		row.setVerified(verified);
		return row;
	}

	private static TaxIncomeLineDto line(String label, String amount, int count) {
		TaxIncomeLineDto row = new TaxIncomeLineDto();
		row.setLabel(label);
		row.setAmount(new BigDecimal(amount));
		row.setCount(count);
		return row;
	}

	private static TaxRequestDto request(int year) {
		TaxRequestDto request = new TaxRequestDto();
		request.setTaxYear(year);
		return request;
	}

	@Test
	void sortsCreditsAndUsesTakeHomeWhenNoGrossIsEntered() {
		when(dao.findIncomeByCategory(any(), any(), any())).thenReturn(List.of(line("Salary", "900000", 12), line("Bonus", "90000", 1), line("Savings interest", "1000", 4), line("Dividend", "500", 2),
				line("Bank SMS", "20000", 5), line("Cashback", "300", 3)));
		TaxSummaryDto summary = service.summary(request(2026));
		assertEquals("2026-27", summary.getLabel());
		assertEquals("2026-04-01", summary.getFromDay());
		assertEquals("2027-03-31", summary.getToDay());
		assertTrue(summary.isSalaryEstimate());
		assertFalse(summary.isRatesVerified());
		assertEquals(20000, summary.getUnsortedAmount().intValue());
		assertEquals(5, summary.getUnsortedCount());
		// income counted: salary + bonus 9,90,000 + interest 1,000 + dividend 500 = 9,91,500 gross
		assertEquals(0, new BigDecimal("991500.00").compareTo(summary.getNewRegime().getGrossIncome()));
		assertEquals("new", summary.getBetterRegime());
	}

	@Test
	void aTypedGrossAndTdsAreUsedAndReduceWhatIsPayable() {
		when(dao.findIncomeByCategory(any(), any(), any())).thenReturn(List.of(line("Salary", "900000", 12)));
		TaxInputsDto inputs = new TaxInputsDto();
		inputs.setGrossSalary(new BigDecimal("1575000"));
		inputs.setTdsSalary(new BigDecimal("100000"));
		when(dao.findInputs(USER, 2026)).thenReturn(inputs);
		TaxSummaryDto summary = service.summary(request(2026));
		assertFalse(summary.isSalaryEstimate());
		// taxable 15,00,000: tax 1,09,200; 1,00,000 already cut
		assertEquals(0, new BigDecimal("109200.00").compareTo(summary.getNewRegime().getTotalTax()));
		assertEquals(0, new BigDecimal("9200.00").compareTo(summary.getNewRegime().getPayable()));
		assertTrue(summary.getAdvance().isEmpty());
	}

	@Test
	void aYearThatIsNotOfferedIsRefused() {
		assertThrows(KarthiException.class, () -> service.summary(request(1999)));
		assertThrows(KarthiException.class, () -> service.summary(null));
	}

	@Test
	void aNegativeAmountIsRefusedAndNothingIsSaved() {
		TaxInputsDto inputs = new TaxInputsDto();
		inputs.setTaxYear(2026);
		inputs.setStcgEquity(new BigDecimal("-1"));
		assertThrows(KarthiException.class, () -> service.saveInputs(inputs));
		verify(dao, never()).saveInputs(any(), any());
	}

	@Test
	void savingStoresTheFiguresAndReturnsTheNewSummary() {
		when(dao.findIncomeByCategory(any(), any(), any())).thenReturn(List.of());
		TaxInputsDto inputs = new TaxInputsDto();
		inputs.setTaxYear(2026);
		inputs.setGrossSalary(new BigDecimal("600000"));
		TaxSummaryDto summary = service.saveInputs(inputs);
		verify(dao).saveInputs(USER, inputs);
		assertEquals(2026, summary.getTaxYear());
		assertEquals(LocalDate.of(2026, 4, 1).toString(), summary.getFromDay());
	}

	private static com.wealth.common.model.dto.tax.TaxHoldingDto holding(String assetClass, String currency, String invested, String value, String boughtOn) {
		com.wealth.common.model.dto.tax.TaxHoldingDto h = new com.wealth.common.model.dto.tax.TaxHoldingDto();
		h.setSymbol("X");
		h.setAssetClass(assetClass);
		h.setCurrency(currency);
		h.setAccountCurrency(currency);
		h.setInvestedValue(invested == null ? null : new BigDecimal(invested));
		h.setCurrentValue(value == null ? null : new BigDecimal(value));
		h.setBoughtOn(boughtOn);
		return h;
	}

	@Test
	void investmentsAreListedWithGainsAndOnlyRupeesAreAdded() {
		String longAgo = LocalDate.now().minusMonths(18).toString();
		String recent = LocalDate.now().minusMonths(3).toString();
		when(dao.findHoldings(USER)).thenReturn(List.of(holding("indian_equity", "INR", "1000", "1500", longAgo), holding("indian_equity", "INR", "2000", "1800", recent),
				holding("indian_mutual_fund", "INR", "500", null, null), holding("us_equity", "USD", "100", "130", null)));
		com.wealth.common.model.dto.tax.TaxInvestmentsDto inv = service.summary(request(2026)).getInvestments();
		assertEquals(0, new BigDecimal("3000").compareTo(inv.getInvested()));
		assertEquals(0, new BigDecimal("3300").compareTo(inv.getCurrentValue()));
		assertEquals(0, new BigDecimal("300").compareTo(inv.getGain()));
		assertEquals(1, inv.getForeignCount());
		assertEquals(1, inv.getUnpricedCount());
		assertEquals("long", inv.getHoldings().get(0).getTerm());
		assertEquals("short", inv.getHoldings().get(1).getTerm());
		assertEquals("unknown", inv.getHoldings().get(2).getTerm());
		assertEquals(0, new BigDecimal("30").compareTo(inv.getHoldings().get(3).getGain()));
		assertEquals(2, inv.getUnknownTermCount());
	}

	private static com.wealth.common.model.dto.tax.TaxHoldingDateDto dated(String day) {
		com.wealth.common.model.dto.tax.TaxHoldingDateDto r = new com.wealth.common.model.dto.tax.TaxHoldingDateDto();
		r.setTaxYear(2026);
		r.setAccountId("11111111-1111-1111-1111-111111111111");
		r.setInstrumentId("22222222-2222-2222-2222-222222222222");
		r.setBoughtOn(day);
		return r;
	}

	@Test
	void aBuyDateIsSavedForTheCallersOwnHoldingOnly() {
		when(dao.saveBoughtOn(any(), any(), any(), any())).thenReturn(true);
		service.saveHoldingDate(dated("2025-01-10"));
		verify(dao).saveBoughtOn(USER, "11111111-1111-1111-1111-111111111111", "22222222-2222-2222-2222-222222222222", LocalDate.of(2025, 1, 10));
		service.saveHoldingDate(dated(""));
		verify(dao).saveBoughtOn(USER, "11111111-1111-1111-1111-111111111111", "22222222-2222-2222-2222-222222222222", null);
		when(dao.saveBoughtOn(any(), any(), any(), any())).thenReturn(false);
		assertThrows(KarthiException.class, () -> service.saveHoldingDate(dated("2025-01-10")));
	}

	@Test
	void aBadBuyDateIsRefused() {
		assertThrows(KarthiException.class, () -> service.saveHoldingDate(dated("next week")));
		assertThrows(KarthiException.class, () -> service.saveHoldingDate(dated(LocalDate.now().plusDays(5).toString())));
		assertThrows(KarthiException.class, () -> service.saveHoldingDate(dated("1980-01-01")));
		com.wealth.common.model.dto.tax.TaxHoldingDateDto bad = dated("2025-01-10");
		bad.setAccountId("x");
		assertThrows(KarthiException.class, () -> service.saveHoldingDate(bad));
		verify(dao, never()).saveBoughtOn(any(), any(), any(), any());
	}

	@Test
	void foreignSharesBecomeLongTermAfterTwentyFourMonths() {
		com.wealth.common.model.dto.tax.TaxHoldingDto us = holding("us_equity", "USD", "100", "130", LocalDate.now().minusMonths(18).toString());
		com.wealth.common.model.dto.tax.TaxHoldingDto old = holding("us_equity", "USD", "100", "130", LocalDate.now().minusMonths(30).toString());
		when(dao.findHoldings(USER)).thenReturn(List.of(us, old));
		com.wealth.common.model.dto.tax.TaxInvestmentsDto inv = service.summary(request(2026)).getInvestments();
		assertEquals("short", inv.getHoldings().get(0).getTerm());
		assertEquals("long", inv.getHoldings().get(1).getTerm());
		assertEquals(LocalDate.now().minusMonths(18).plusMonths(24).toString(), inv.getHoldings().get(0).getLongTermFrom());
	}
}
