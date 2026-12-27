package com.wealth.bss.serviceimplement;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthInterestDao;
import com.wealth.bss.common.model.entity.WealthBankRateEntity;
import com.wealth.bss.common.model.entity.WealthInterestRateAccountEntity;
import com.wealth.bss.common.model.entity.WealthInterestRateEntity;
import com.wealth.bss.common.model.entity.WealthInterestSetupEntity;
import com.wealth.bss.config.BankRateClient;
import com.wealth.bss.config.BankRateClient.Published;
import com.wealth.bss.config.InterestEngine;
import com.wealth.bss.nexus.service.IfNexusReadService;

class InterestRateServiceImpleTest {

	private static final String USER = "11111111-1111-1111-1111-111111111111";
	private static final String HDFC_PAGE = "https://www.hdfc.bank.in/savings-account/savings-interest-rate";
	// 5 Dec 2026, 02:00 India time.
	private static final Clock NOW = Clock.fixed(Instant.parse("2026-12-04T20:30:00Z"), InterestEngine.IST);

	private IfWealthInterestDao dao;
	private BankRateClient pages;
	private IfNexusReadService read;
	private InterestRateServiceImple service;

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthInterestDao.class);
		pages = mock(BankRateClient.class);
		read = mock(IfNexusReadService.class);
		service = new InterestRateServiceImple(dao, pages, read, NOW);
		when(pages.banks()).thenReturn(List.of("HDFC Bank"));
		when(pages.read("HDFC Bank")).thenReturn(new Published("HDFC Bank", HDFC_PAGE, new BigDecimal("0.02500000"), "quarterly", "Across All Account Balances 2.50%"));
		when(dao.findOpenBankRates()).thenReturn(List.of());
		when(dao.findSavingsForRates()).thenReturn(List.of());
		when(dao.createSource(any())).thenReturn(true);
	}

	private static WealthBankRateEntity bankRate(String id, String bank, String rate, String from, String kind, String upTo) {
		WealthBankRateEntity row = new WealthBankRateEntity();
		row.setId(id);
		row.setBankName(bank);
		row.setBalanceFrom(BigDecimal.ZERO);
		row.setBalanceTo(upTo == null ? null : new BigDecimal(upTo));
		row.setAnnualRate(new BigDecimal(rate));
		row.setCreditFrequency("quarterly");
		row.setEffectiveFrom(from);
		row.setSourceKind(kind);
		row.setSourceUrl("bank_page".equals(kind) ? HDFC_PAGE : "https://bankofindia.bank.in/interest-rate/saving-bank-deposit-rate");
		row.setEvidence("the words read");
		return row;
	}

	private static WealthInterestRateAccountEntity account(String id, String bank, String balance, boolean linked, boolean own) {
		WealthInterestRateAccountEntity a = new WealthInterestRateAccountEntity();
		a.setAccountId(id);
		a.setUserId(USER);
		a.setBankName(bank);
		a.setBalance(balance == null ? null : new BigDecimal(balance));
		a.setLinked(linked);
		a.setOwnProduct(own);
		a.setProductKey(linked ? "my-" + id : null);
		a.setProductId(linked ? "product-" + id : null);
		return a;
	}

	private static WealthInterestRateEntity openRate(String rate, String from) {
		WealthInterestRateEntity r = new WealthInterestRateEntity();
		r.setId("rate-1");
		r.setAnnualRate(new BigDecimal(rate));
		r.setEffectiveFrom(from);
		return r;
	}

	@Test
	void thePublicPagesAreConfirmedHiddenOrLeftAndNeverTouchAnAccount() {
		when(dao.findPublicRatePages()).thenReturn(List.of(new IfWealthInterestDao.RatePage("A", "https://a", List.of("x")), new IfWealthInterestDao.RatePage("B", "https://b", List.of("x")),
				new IfWealthInterestDao.RatePage("C", "https://c", List.of("x"))));
		when(pages.states("A", "https://a", List.of("x"))).thenReturn(true);
		when(pages.states("B", "https://b", List.of("x"))).thenReturn(false);
		when(pages.states("C", "https://c", List.of("x"))).thenThrow(new IllegalStateException("HTTP 403"));

		String note = service.refresh();

		assertTrue(note.endsWith("Public page: 1 confirmed, rate changed and hidden: B, not read: C."), note);
		verify(dao).markPublicRate("A", true);
		verify(dao).markPublicRate("B", false);
		verify(dao, never()).markPublicRate(eq("C"), anyBoolean());
		verify(dao, never()).createSource(any());
	}

	@Test
	void aFailureOfThePublicPagesDoesNotFailTheJob() {
		when(dao.findPublicRatePages()).thenThrow(new IllegalStateException("db"));

		assertTrue(service.refresh().startsWith("Bank rates: 1 page read"));
	}

	@Test
	void theFirstNightStoresWhatTheBanksPageSaysFromTodayAndSetsUpTheAccountThatHasNoInterestYet() {
		when(dao.findOpenBankRates()).thenReturn(List.of(), List.of(bankRate("b1", "HDFC Bank", "0.025", "2026-12-05", "bank_page", null)));
		when(dao.findSavingsForRates()).thenReturn(List.of(account("acc-1", "HDFC Bank", "23.39", false, false)));

		String note = service.refresh();

		ArgumentCaptor<WealthBankRateEntity> stored = ArgumentCaptor.forClass(WealthBankRateEntity.class);
		verify(dao).saveBankRate(isNull(), stored.capture());
		assertEquals("HDFC Bank", stored.getValue().getBankName());
		assertEquals(new BigDecimal("0.02500000"), stored.getValue().getAnnualRate());
		assertEquals("quarterly", stored.getValue().getCreditFrequency());
		assertEquals("2026-12-05", stored.getValue().getEffectiveFrom());
		assertEquals(HDFC_PAGE, stored.getValue().getSourceUrl());
		assertEquals("Across All Account Balances 2.50%", stored.getValue().getEvidence());
		ArgumentCaptor<WealthInterestSetupEntity> setup = ArgumentCaptor.forClass(WealthInterestSetupEntity.class);
		verify(dao).createSource(setup.capture());
		assertEquals("cron", setup.getValue().getActor());
		assertEquals(USER, setup.getValue().getUserId());
		assertEquals("acc-1", setup.getValue().getAccountId());
		assertEquals("my-acc-1", setup.getValue().getProductKey());
		assertEquals(new BigDecimal("0.025"), setup.getValue().getAnnualRate());
		assertEquals("quarterly", setup.getValue().getCreditFrequency());
		assertEquals("2026-10-01", setup.getValue().getCreditAnchor(), "the quarter that holds today, so the interest is paid with December");
		assertEquals("2026-12-05", setup.getValue().getRateFrom(), "never from before the day the bank's rate applies");
		assertEquals("day", setup.getValue().getRecordMode());
		assertEquals(60, setup.getValue().getBalanceMaxAgeDays());
		assertEquals(HDFC_PAGE, setup.getValue().getRateSource());
		assertEquals("the words read", setup.getValue().getRateEvidence());
		verify(read).evict("interest-view", USER);
		assertEquals("Bank rates: 1 page read, 1 changed, 1 account set up, 0 account rates updated.", note);
	}

	@Test
	void aPageThatSaysTheSameOnlyMovesTheTimeItWasChecked() {
		when(dao.findOpenBankRates()).thenReturn(List.of(bankRate("b1", "HDFC Bank", "0.025", "2026-12-01", "bank_page", null)));
		when(dao.findSavingsForRates()).thenReturn(List.of(account("acc-1", "HDFC Bank", "23.39", true, true)));
		when(dao.findOpenRate("my-acc-1")).thenReturn(openRate("0.025", "2026-12-01"));

		String note = service.refresh();

		verify(dao).touchBankRate("b1");
		verify(dao, never()).saveBankRate(any(), any());
		verify(dao, never()).changeRate(any());
		verify(dao, never()).createSource(any());
		assertEquals("Bank rates: 1 page read, 0 changed, 0 accounts set up, 0 account rates updated.", note);
	}

	@Test
	void aChangedRateEndsTheStoredPeriodStartsANewOneFromTodayAndTheAccountFollows() {
		when(pages.read("HDFC Bank")).thenReturn(new Published("HDFC Bank", HDFC_PAGE, new BigDecimal("0.02750000"), "quarterly", "Across All Account Balances 2.75%"));
		when(dao.findOpenBankRates()).thenReturn(List.of(bankRate("b1", "HDFC Bank", "0.025", "2026-12-01", "bank_page", null)),
				List.of(bankRate("b2", "HDFC Bank", "0.0275", "2026-12-05", "bank_page", null)));
		when(dao.findSavingsForRates()).thenReturn(List.of(account("acc-1", "HDFC Bank", "23.39", true, true)));
		when(dao.findOpenRate("my-acc-1")).thenReturn(openRate("0.025", "2026-12-01"));

		String note = service.refresh();

		ArgumentCaptor<WealthBankRateEntity> stored = ArgumentCaptor.forClass(WealthBankRateEntity.class);
		verify(dao).saveBankRate(eq("b1"), stored.capture());
		assertEquals(new BigDecimal("0.02750000"), stored.getValue().getAnnualRate());
		assertEquals("2026-12-05", stored.getValue().getEffectiveFrom());
		ArgumentCaptor<WealthInterestSetupEntity> change = ArgumentCaptor.forClass(WealthInterestSetupEntity.class);
		verify(dao).changeRate(change.capture());
		assertEquals("my-acc-1", change.getValue().getProductKey());
		assertEquals("product-acc-1", change.getValue().getProductId());
		assertEquals(new BigDecimal("0.0275"), change.getValue().getAnnualRate());
		assertEquals("2026-12-05", change.getValue().getRateFrom());
		assertEquals("rate-1", change.getValue().getOpenRateId());
		assertEquals(" [closed: the bank's page showed 2.75% on 2026-12-05]", change.getValue().getCloseNote());
		assertEquals(HDFC_PAGE, change.getValue().getRateSource());
		assertEquals("Bank rates: 1 page read, 1 changed, 0 accounts set up, 1 account rate updated.", note);
	}

	@Test
	void aRateEnteredOnceSetsUpAnAccountButNeverReplacesWhatAnAccountAlreadyHas() {
		when(pages.banks()).thenReturn(List.of());
		when(dao.findOpenBankRates()).thenReturn(List.of(bankRate("b9", "Bank of India", "0.025", "2026-05-01", "entered", "100000")));
		when(dao.findSavingsForRates()).thenReturn(List.of(account("acc-new", "bank of india", "254.99", false, false), account("acc-old", "Bank of India", "500", true, true)));
		when(dao.findOpenRate("my-acc-old")).thenReturn(openRate("0.04", "2026-09-01"));

		String note = service.refresh();

		ArgumentCaptor<WealthInterestSetupEntity> setup = ArgumentCaptor.forClass(WealthInterestSetupEntity.class);
		verify(dao).createSource(setup.capture());
		assertEquals("acc-new", setup.getValue().getAccountId());
		assertEquals("2026-09-06", setup.getValue().getRateFrom(), "the last 90 days, as the Interest screen does for a new account");
		verify(dao, never()).changeRate(any());
		assertEquals("Bank rates: 0 pages read, 0 changed, 1 account set up, 0 account rates updated.", note);
	}

	@Test
	void aPageThatCannotBeReadChangesNothingAndTheAccountsStillFollowWhatIsStored() {
		when(pages.read("HDFC Bank")).thenThrow(new IllegalStateException("The rate page refused the request (HTTP 403)"));
		when(dao.findOpenBankRates()).thenReturn(List.of(bankRate("b1", "HDFC Bank", "0.025", "2026-12-01", "bank_page", null)));
		when(dao.findSavingsForRates()).thenReturn(List.of(account("acc-1", "HDFC Bank", null, false, false)));

		String note = service.refresh();

		verify(dao, never()).saveBankRate(any(), any());
		verify(dao, never()).touchBankRate(anyString());
		verify(dao).createSource(any());
		assertEquals("Bank rates: 0 pages read (not HDFC Bank), 0 changed, 1 account set up, 0 account rates updated.", note);
	}

	@Test
	void anAccountIsLeftAloneWhenItsRateStartsTodayItsProductIsNotItsOwnOrItsBankHasNoRateForItsBalance() {
		when(pages.banks()).thenReturn(List.of());
		when(dao.findOpenBankRates()).thenReturn(List.of(bankRate("b1", "HDFC Bank", "0.0275", "2026-12-01", "bank_page", null), bankRate("b9", "Bank of India", "0.025", "2026-05-01", "entered", "100000")));
		when(dao.findSavingsForRates()).thenReturn(List.of(account("today", "HDFC Bank", "10", true, true), account("shared", "HDFC Bank", "10", true, false),
				account("large", "Bank of India", "250000", false, false), account("other", "Roarbank", "10", false, false)));
		when(dao.findOpenRate("my-today")).thenReturn(openRate("0.025", "2026-12-05"));

		service.refresh();

		verify(dao, never()).changeRate(any());
		verify(dao, never()).createSource(any());
		verify(dao, never()).findOpenRate("my-shared");
	}

	@Test
	void theSlabThatHoldsTheBalanceGivesTheRateAndThePeriodStartsWithTheCalendar() {
		List<WealthBankRateEntity> slabs = List.of(bankRate("low", "Bank of India", "0.025", "2026-05-01", "entered", "100000"));
		assertEquals("low", InterestRateServiceImple.slab(slabs, new BigDecimal("100000")).getId());
		assertEquals("low", InterestRateServiceImple.slab(slabs, null).getId(), "no balance yet counts as empty");
		assertNull(InterestRateServiceImple.slab(slabs, new BigDecimal("100000.01")));
		assertNull(InterestRateServiceImple.slab(null, BigDecimal.TEN));
		assertEquals(LocalDate.of(2026, 10, 1), InterestRateServiceImple.periodStart(LocalDate.of(2026, 12, 5), 3));
		assertEquals(LocalDate.of(2026, 12, 1), InterestRateServiceImple.periodStart(LocalDate.of(2026, 12, 5), 1));
		assertEquals(LocalDate.of(2026, 7, 1), InterestRateServiceImple.periodStart(LocalDate.of(2026, 12, 5), 6));
		assertEquals(LocalDate.of(2026, 1, 1), InterestRateServiceImple.periodStart(LocalDate.of(2026, 3, 31), 3));
	}
}
