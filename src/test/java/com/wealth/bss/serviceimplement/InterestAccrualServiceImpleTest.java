package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthInterestDao;
import com.wealth.bss.common.model.entity.WealthAccountBalanceEntity;
import com.wealth.bss.common.model.entity.WealthInterestDayEntity;
import com.wealth.bss.common.model.entity.WealthInterestHistoryEntity;
import com.wealth.bss.common.model.entity.WealthInterestLedgerEntity;
import com.wealth.bss.common.model.entity.WealthInterestLinkEntity;
import com.wealth.bss.common.model.entity.WealthInterestRateEntity;
import com.wealth.bss.config.InterestEngine;
import com.wealth.bss.serviceinterface.IfInterestAccrualService.Outcome;

class InterestAccrualServiceImpleTest {

	private static final String USER = "11111111-1111-1111-1111-111111111111";
	private static final String ACCOUNT = "22222222-2222-2222-2222-222222222222";
	private static final String PRODUCT = "33333333-3333-3333-3333-333333333333";
	// 1 Dec 2026, 02:00 India time: the run is for the days through 30 Nov.
	private static final Clock NOW = Clock.fixed(Instant.parse("2026-11-30T20:30:00Z"), InterestEngine.IST);

	private IfWealthInterestDao dao;
	private InterestAccrualServiceImple service;

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthInterestDao.class);
		service = new InterestAccrualServiceImple(dao, NOW);
		WealthInterestRateEntity rate = new WealthInterestRateEntity();
		rate.setId("44444444-4444-4444-4444-444444444444");
		rate.setAnnualRate(new BigDecimal("0.06500000"));
		rate.setEffectiveFrom("2026-01-01");
		rate.setSourceUrl("owner-entered");
		when(dao.findRates(PRODUCT, "my-" + ACCOUNT)).thenReturn(List.of(rate));
		when(dao.findLedger(any(), any(), any(), any())).thenReturn(List.of());
		when(dao.insertLedger(anyString(), anyString(), anyList())).thenAnswer(i -> ((List<?>) i.getArgument(2)).size());
	}

	private WealthInterestLinkEntity savings(String frequency, String recordMode) {
		WealthInterestLinkEntity l = new WealthInterestLinkEntity();
		l.setAccountId(ACCOUNT);
		l.setPartitionKey("main");
		l.setAccountKey("hdfc-savings");
		l.setBankName("HDFC");
		l.setAccountName("Salary");
		l.setSubtypeCode("savings");
		l.setProductId(PRODUCT);
		l.setProductKey("my-" + ACCOUNT);
		l.setProvider("HDFC");
		l.setCreditFrequency(frequency);
		l.setLinkFrequency(frequency);
		l.setRecordMode(recordMode);
		l.setBalanceMaxAgeDays(60);
		l.setPaused(false);
		return l;
	}

	private void balance(String instant, String amount) {
		WealthAccountBalanceEntity b = new WealthAccountBalanceEntity();
		b.setAsOf(Timestamp.from(Instant.parse(instant)));
		b.setBalance(new BigDecimal(amount));
		b.setStatus("verified");
		b.setEnteredBy("owner");
		when(dao.findBalancesSince(eq(ACCOUNT), any())).thenReturn(List.of(b));
	}

	@Test
	void aDailyAccountWritesTheLedgerAndOneEntryPerDay() {
		when(dao.findLinks(USER, null)).thenReturn(List.of(savings("daily", "day")));
		balance("2026-11-28T04:30:00Z", "100000");
		List<Outcome> out = service.accrue(USER);
		assertEquals(1, out.size());
		assertEquals("calculated", out.get(0).status());
		// 28, 29 and 30 Nov.
		assertEquals(3, out.get(0).rowsPlanned());
		assertEquals(3, out.get(0).rowsWritten());
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<WealthInterestLedgerEntity>> rows = ArgumentCaptor.forClass(List.class);
		verify(dao).insertLedger(eq("cron"), eq(USER), rows.capture());
		assertEquals("2026-11-28", rows.getValue().get(0).getAccrualDate());
		assertEquals(new BigDecimal("17.80821918"), rows.getValue().get(0).getInterestAmount());
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<WealthInterestHistoryEntity>> entries = ArgumentCaptor.forClass(List.class);
		verify(dao).saveEntries(eq("cron"), eq(USER), entries.capture(), eq("amount"));
		assertEquals(3, entries.getValue().size());
		assertEquals("interest-day:my-" + ACCOUNT + ":hdfc-savings:2026-11-28", entries.getValue().get(0).getExternalRef());
		// the bank credits a day's interest the day after, so the entry is dated then
		assertEquals("2026-11-29", entries.getValue().get(0).getOccurredOn());
		assertEquals(ACCOUNT, entries.getValue().get(0).getAccountId());
		verify(dao).settleRecordMode("cron", USER, "my-" + ACCOUNT, "hdfc-savings", List.of("2026-10", "2026-11"), true);
	}

	@Test
	void theMonthModeKeepsOneEntryUpdatedInPlace() {
		when(dao.findLinks(USER, null)).thenReturn(List.of(savings("daily", "month")));
		balance("2026-11-28T04:30:00Z", "100000");
		com.wealth.bss.common.model.entity.WealthInterestMonthEntity sum = new com.wealth.bss.common.model.entity.WealthInterestMonthEntity();
		sum.setAmount(new BigDecimal("53.42465754"));
		sum.setLastDay("2026-11-30");
		when(dao.sumLedgerMonth(USER, "hdfc-savings", "my-" + ACCOUNT, "2026-11", null)).thenReturn(sum);
		service.accrue(USER);
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<WealthInterestHistoryEntity>> entries = ArgumentCaptor.forClass(List.class);
		verify(dao).saveEntries(eq("cron"), eq(USER), entries.capture(), eq("month"));
		assertEquals(new BigDecimal("53.42"), entries.getValue().get(0).getAmount());
		assertEquals("interest-month:my-" + ACCOUNT + ":2026-11", entries.getValue().get(0).getExternalRef());
		assertEquals("2026-12-01", entries.getValue().get(0).getOccurredOn());
		verify(dao).settleRecordMode("cron", USER, "my-" + ACCOUNT, "hdfc-savings", List.of("2026-10", "2026-11"), false);
	}

	@Test
	void aMonthlyAccountPostsOneEntryOnTheDayItIsPaid() {
		WealthInterestLinkEntity l = savings("monthly", null);
		l.setCreditAnchor("2026-11-01");
		when(dao.findLinks(USER, null)).thenReturn(List.of(l));
		balance("2026-11-01T04:30:00Z", "100000");
		service.accrue(USER);
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<WealthInterestHistoryEntity>> entries = ArgumentCaptor.forClass(List.class);
		verify(dao).saveEntries(eq("cron"), eq(USER), entries.capture(), eq("amount"));
		assertEquals(1, entries.getValue().size());
		assertEquals("interest-credit:my-" + ACCOUNT + ":hdfc-savings:2026-11-30", entries.getValue().get(0).getExternalRef());
		assertEquals("2026-11-30", entries.getValue().get(0).getOccurredOn());
		assertEquals(new BigDecimal("534.25"), entries.getValue().get(0).getAmount());
		verify(dao, never()).settleRecordMode(anyString(), anyString(), anyString(), anyString(), anyList(), anyBoolean());
	}

	@Test
	void aPausedAccountIsLeftAlone() {
		WealthInterestLinkEntity l = savings("daily", "day");
		l.setPaused(true);
		when(dao.findLinks(USER, null)).thenReturn(List.of(l));
		Outcome out = service.accrue(USER).get(0);
		assertEquals("paused", out.status());
		verify(dao, never()).insertLedger(anyString(), anyString(), anyList());
		verify(dao, never()).saveEntries(anyString(), anyString(), anyList(), anyString());
	}

	@Test
	void aPreviewWritesNothing() {
		when(dao.findLinks(USER, ACCOUNT)).thenReturn(List.of(savings("daily", "day")));
		balance("2026-11-28T04:30:00Z", "100000");
		Outcome out = service.preview(USER, ACCOUNT);
		assertNotNull(out);
		assertEquals(3, out.rowsPlanned());
		assertEquals(0, out.rowsWritten());
		verify(dao, never()).insertLedger(anyString(), anyString(), anyList());
		verify(dao, never()).saveEntries(anyString(), anyString(), anyList(), anyString());
		verify(dao, never()).settleRecordMode(anyString(), anyString(), anyString(), anyString(), anyList(), anyBoolean());
		assertNull(service.preview(USER, "99999999-9999-9999-9999-999999999999"));
	}

	@Test
	void oneFailingAccountDoesNotStopTheOthers() {
		WealthInterestLinkEntity bad = savings("daily", "day");
		bad.setAccountId("55555555-5555-5555-5555-555555555555");
		bad.setProductId("66666666-6666-6666-6666-666666666666");
		when(dao.findRates("66666666-6666-6666-6666-666666666666", "my-" + ACCOUNT)).thenThrow(new IllegalStateException("db down"));
		when(dao.findLinks(USER, null)).thenReturn(List.of(bad, savings("daily", "day")));
		balance("2026-11-30T04:30:00Z", "1000");
		List<Outcome> out = service.accrue(USER);
		assertEquals("failed", out.get(0).status());
		assertEquals("calculated", out.get(1).status());
	}

	@Test
	void aDepositPaidAtMaturityWritesNothingBeforeThen() {
		WealthInterestLinkEntity l = savings("on_maturity", null);
		l.setSubtypeCode("fixed_deposit");
		l.setFdPrincipal(new BigDecimal("100000.00"));
		l.setFdBookedOn("2026-11-01");
		l.setFdMaturityOn("2027-11-01");
		l.setFdPayout("cumulative");
		l.setFdCompounding("quarterly");
		when(dao.findLinks(USER, null)).thenReturn(List.of(l));
		Outcome out = service.accrue(USER).get(0);
		assertEquals("calculated", out.status());
		assertEquals(30, out.rowsPlanned());
		verify(dao, never()).saveEntries(anyString(), anyString(), anyList(), anyString());
	}

	@Test
	void aDepositPaidMonthlyPostsIntoTheChosenAccount() {
		String savingsAccount = "77777777-7777-7777-7777-777777777777";
		WealthInterestLinkEntity l = savings("monthly", null);
		l.setSubtypeCode("fixed_deposit");
		l.setFdPrincipal(new BigDecimal("100000.00"));
		l.setFdBookedOn("2026-11-01");
		l.setFdMaturityOn("2027-11-01");
		l.setFdPayout("monthly");
		l.setFdCompounding("simple");
		l.setPayoutAccountId(savingsAccount);
		when(dao.findLinks(USER, null)).thenReturn(List.of(l));
		service.accrue(USER);
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<WealthInterestHistoryEntity>> entries = ArgumentCaptor.forClass(List.class);
		verify(dao).saveEntries(eq("cron"), eq(USER), entries.capture(), eq("once"));
		assertEquals(1, entries.getValue().size());
		assertEquals(savingsAccount, entries.getValue().get(0).getAccountId());
		assertEquals("2026-11-30", entries.getValue().get(0).getOccurredOn());
		assertTrue(entries.getValue().get(0).getDescription().contains("from HDFC FD"));
		assertEquals("interest-credit:my-" + ACCOUNT + ":hdfc-savings:2026-11-30", entries.getValue().get(0).getExternalRef());
	}

	private static WealthInterestDayEntity move(String day, String amount) {
		WealthInterestDayEntity m = new WealthInterestDayEntity();
		m.setDay(day);
		m.setAmount(new BigDecimal(amount));
		return m;
	}

	@Test
	void aDayThatWorksOutBelowZeroIsLeftOutAndTheAccountStillWritesItsOtherDaysAndItsEntries() {
		when(dao.findLinks(USER, null)).thenReturn(List.of(savings("daily", "day")));
		balance("2026-11-28T04:30:00Z", "100000");
		// 29 Nov: more goes out than the account holds (a transaction is missing); 30 Nov: money comes in again
		when(dao.findDayMoves(eq(USER), eq(ACCOUNT), anyString())).thenReturn(List.of(move("2026-11-29", "-150000"), move("2026-11-30", "200000")));

		List<Outcome> out = service.accrue(USER);

		assertEquals("calculated", out.get(0).status(), "the account does not fail");
		assertEquals(2, out.get(0).rowsPlanned());
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<WealthInterestLedgerEntity>> rows = ArgumentCaptor.forClass(List.class);
		verify(dao).insertLedger(eq("cron"), eq(USER), rows.capture());
		assertEquals(List.of("2026-11-28", "2026-11-30"), rows.getValue().stream().map(WealthInterestLedgerEntity::getAccrualDate).toList());
		assertTrue(rows.getValue().stream().allMatch(r -> r.getPrincipal().signum() >= 0), "the ledger is never asked to hold a balance below zero");
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<WealthInterestHistoryEntity>> entries = ArgumentCaptor.forClass(List.class);
		verify(dao).saveEntries(eq("cron"), eq(USER), entries.capture(), eq("amount"));
		assertEquals(2, entries.getValue().size(), "the days that were worked out still get their entries");
	}
}
