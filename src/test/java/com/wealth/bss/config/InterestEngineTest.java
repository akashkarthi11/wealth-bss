package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

import com.wealth.bss.config.InterestEngine.Balance;
import com.wealth.bss.config.InterestEngine.Credit;
import com.wealth.bss.config.InterestEngine.Entry;
import com.wealth.bss.config.InterestEngine.Input;
import com.wealth.bss.config.InterestEngine.Late;
import com.wealth.bss.config.InterestEngine.Plan;
import com.wealth.bss.config.InterestEngine.Rate;
import com.wealth.bss.config.InterestEngine.Terms;

class InterestEngineTest {

	private static final LocalDate D1 = LocalDate.of(2026, 11, 1);
	private static final Rate RATE = new Rate("r1", new BigDecimal("0.06500000"), LocalDate.of(2026, 1, 1), null, "owner-entered");

	private static Instant ist(LocalDate day, String time) {
		return Instant.parse(day + "T" + time + "Z").minusSeconds(5 * 3600 + 1800);
	}

	private static Balance verified(LocalDate day, String amount) {
		return new Balance(ist(day, "10:00:00"), new BigDecimal(amount), "verified", "owner");
	}

	private static Input savings(List<Balance> balances, List<Entry> ledger, LocalDate through, boolean daily, Credit credit, int maxAge) {
		return new Input(InterestEngine.KIND_SAVINGS, balances, List.of(RATE), null, ledger, through, daily, credit, maxAge);
	}

	@Test
	void interestIsPrincipalTimesRateOverDays() {
		Plan plan = InterestEngine.plan(savings(List.of(verified(D1, "100000")), List.of(), D1.plusDays(2), false, null, 60));
		assertEquals("calculated", plan.status());
		assertEquals(3, plan.rows().size());
		assertEquals(new BigDecimal("17.80821918"), plan.rows().get(0).amount());
		assertEquals(365, plan.rows().get(0).dayCount());
		assertEquals("accrual", plan.rows().get(0).entryType());
		assertEquals(1, plan.rows().get(0).revision());
	}

	@Test
	void leapYearUses366() {
		assertEquals(366, InterestEngine.dayCount(LocalDate.of(2028, 5, 1)));
		assertEquals(365, InterestEngine.dayCount(LocalDate.of(2026, 5, 1)));
		assertEquals(365, InterestEngine.dayCount(LocalDate.of(2100, 5, 1)));
	}

	@Test
	void staleBalanceIsSkippedNotAccrued() {
		Plan plan = InterestEngine.plan(savings(List.of(verified(D1, "100000")), List.of(new Entry("e1", D1.plusDays(1), 1, new BigDecimal("1"), "estimated")), D1.plusDays(6), false, null, 2));
		assertTrue(plan.rows().stream().noneMatch(r -> r.date().isAfter(D1.plusDays(3))));
		assertTrue(plan.skipped().stream().anyMatch(s -> "stale balance".equals(s.reason())));
	}

	@Test
	void noBalanceMeansNothingToDo() {
		Plan plan = InterestEngine.plan(savings(List.of(), List.of(), D1, false, null, 60));
		assertEquals("stale_balance", plan.status());
		assertTrue(plan.rows().isEmpty());
	}

	@Test
	void noRateIsReported() {
		Input in = new Input(InterestEngine.KIND_SAVINGS, List.of(verified(D1, "1000")), List.of(), null, List.of(), D1.plusDays(1), false, null, 60);
		Plan plan = InterestEngine.plan(in);
		assertEquals("no_rate", plan.status());
		assertTrue(plan.rows().isEmpty());
	}

	@Test
	void anEstimatedBalanceIsNotABase() {
		Balance estimated = new Balance(ist(D1, "10:00:00"), new BigDecimal("1000"), "estimated", null);
		assertEquals(false, InterestEngine.isBase(estimated));
		assertEquals(true, InterestEngine.isBase(new Balance(ist(D1, "10:00:00"), new BigDecimal("1000"), "reported", "accept")));
		assertEquals(false, InterestEngine.isBase(new Balance(ist(D1, "10:00:00"), new BigDecimal("1000"), "reported", "owner")));
	}

	@Test
	void dailyCreditedInterestCompounds() {
		Plan plan = InterestEngine.plan(savings(List.of(verified(D1, "100000")), List.of(), D1.plusDays(1), true, null, 60));
		assertEquals(2, plan.rows().size());
		// Day 2 principal holds day 1 interest rounded to paise (17.81).
		assertEquals(new BigDecimal("100017.81"), plan.rows().get(1).principal());
	}

	@Test
	void periodicInterestIsPaidAtTheEndOfThePeriodAndCompoundsAfter() {
		LocalDate anchor = LocalDate.of(2026, 11, 1);
		Credit credit = new Credit(1, anchor, null);
		Plan plan = InterestEngine.plan(savings(List.of(verified(anchor, "100000")), List.of(), LocalDate.of(2026, 12, 3), false, credit, 60));
		assertNotNull(plan.creditTotals().get(LocalDate.of(2026, 11, 30)));
		BigDecimal paid = plan.creditTotals().get(LocalDate.of(2026, 11, 30));
		assertEquals(round2(new BigDecimal("100000").multiply(new BigDecimal("0.065")).multiply(BigDecimal.valueOf(30)).divide(BigDecimal.valueOf(365), 8, java.math.RoundingMode.HALF_UP)), paid);
		// 1 Dec onward: the principal holds the paid interest, but the balance (verified 1 Nov) is older than the credit, so it is added.
		InterestEngine.Row dec1 = plan.rows().stream().filter(r -> r.date().equals(LocalDate.of(2026, 12, 1))).findFirst().orElseThrow();
		assertEquals(round2(new BigDecimal("100000").add(paid)), dec1.principal());
		InterestEngine.Row nov30 = plan.rows().stream().filter(r -> r.date().equals(LocalDate.of(2026, 11, 30))).findFirst().orElseThrow();
		assertEquals(new BigDecimal("100000"), nov30.principal());
	}

	@Test
	void fixedDepositAccruesFromTermsUntilTheDayBeforeMaturity() {
		Terms terms = new Terms(new BigDecimal("100000.00"), LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 4), "monthly", "simple");
		Input in = new Input(InterestEngine.KIND_FD, List.of(), List.of(RATE), terms, List.of(), LocalDate.of(2026, 11, 30), false, null, 2);
		Plan plan = InterestEngine.plan(in);
		assertEquals(3, plan.rows().size());
		assertEquals(LocalDate.of(2026, 11, 3), plan.rows().get(2).date());
		assertEquals(new BigDecimal("100000.00"), plan.rows().get(0).principal());
	}


	@Test
	void aDepositEarnsOnItsLatestBalanceALowerOneEarnsLessAndAZeroOneEarnsNothing() {
		Terms terms = new Terms(new BigDecimal("3000.00"), LocalDate.of(2026, 11, 3), LocalDate.of(2028, 11, 3), "monthly", "simple");
		Input kept = new Input(InterestEngine.KIND_FD, List.of(verified(LocalDate.of(2026, 11, 20), "2000")), List.of(RATE), terms, List.of(), LocalDate.of(2026, 11, 22), false, null, 2);
		InterestEngine.Row before = InterestEngine.plan(kept).rows().stream().filter(r -> r.date().equals(LocalDate.of(2026, 11, 19))).findFirst().orElseThrow();
		InterestEngine.Row after = InterestEngine.plan(kept).rows().stream().filter(r -> r.date().equals(LocalDate.of(2026, 11, 21))).findFirst().orElseThrow();
		assertEquals(new BigDecimal("3000.00"), before.principal());
		assertEquals(new BigDecimal("2000"), after.principal());

		Input emptied = new Input(InterestEngine.KIND_FD, List.of(verified(LocalDate.of(2026, 11, 10), "0")), List.of(RATE), terms, List.of(), LocalDate.of(2026, 11, 12), false, null, 2);
		Plan plan = InterestEngine.plan(emptied);
		assertEquals(7, plan.rows().size());
		assertEquals(3, plan.skipped().size());
		assertEquals(InterestEngine.FD_EMPTY, plan.skipped().get(0).reason());
	}
	@Test
	void fixedDepositWithoutTermsWaits() {
		Input in = new Input(InterestEngine.KIND_FD, List.of(), List.of(RATE), new Terms(null, null, null, null, null), List.of(), D1, false, null, 2);
		assertEquals("pending_terms", InterestEngine.plan(in).status());
	}

	@Test
	void cumulativeDepositCompoundsEveryQuarter() {
		Terms terms = new Terms(new BigDecimal("100000"), LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1), PAYOUT(), "quarterly");
		BigDecimal before = InterestEngine.fdPrincipal(terms, LocalDate.of(2026, 3, 31), new BigDecimal("0.08"));
		BigDecimal after = InterestEngine.fdPrincipal(terms, LocalDate.of(2026, 4, 1), new BigDecimal("0.08"));
		assertEquals(new BigDecimal("100000.00"), before);
		assertEquals(new BigDecimal("102000.00"), after);
		assertEquals(new BigDecimal("104040.00"), InterestEngine.fdPrincipal(terms, LocalDate.of(2026, 7, 1), new BigDecimal("0.08")));
	}

	private static String PAYOUT() {
		return InterestEngine.PAYOUT_CUMULATIVE;
	}

	@Test
	void aChangedResultBecomesACorrectionRow() {
		LocalDate through = D1.plusDays(2);
		List<Entry> ledger = List.of(new Entry("e-day1", D1.plusDays(1), 1, new BigDecimal("1.00000000"), "estimated"));
		Plan plan = InterestEngine.plan(savings(List.of(verified(D1, "100000")), ledger, through, false, null, 60));
		InterestEngine.Row correction = plan.rows().stream().filter(r -> "correction".equals(r.entryType())).findFirst().orElseThrow();
		assertEquals(D1.plusDays(1), correction.date());
		assertEquals(2, correction.revision());
		assertEquals("e-day1", correction.supersedesId());
		assertEquals("corrected", correction.status());
		assertEquals(new BigDecimal("16.80821918"), correction.amount());
		assertEquals(1, plan.corrections());
	}

	@Test
	void aBankConfirmedDayIsNeverCorrected() {
		LocalDate through = D1.plusDays(2);
		List<Entry> ledger = List.of(new Entry("e-day1", D1.plusDays(1), 1, new BigDecimal("1.00000000"), "confirmed"));
		Plan plan = InterestEngine.plan(savings(List.of(verified(D1, "100000")), ledger, through, false, null, 60));
		assertTrue(plan.rows().stream().noneMatch(r -> "correction".equals(r.entryType())));
	}

	@Test
	void anUnchangedDayWritesNothing() {
		LocalDate through = D1.plusDays(1);
		List<Entry> ledger = List.of(new Entry("e0", D1, 1, new BigDecimal("17.80821918"), "estimated"), new Entry("e1", D1.plusDays(1), 1, new BigDecimal("17.80821918"), "estimated"));
		Plan plan = InterestEngine.plan(savings(List.of(verified(D1, "100000")), ledger, through, false, null, 60));
		assertEquals("up_to_date", plan.status());
		assertTrue(plan.rows().isEmpty());
	}

	@Test
	void periodsAndTheOpenPeriod() {
		LocalDate anchor = LocalDate.of(2026, 1, 31);
		List<InterestEngine.Period> periods = InterestEngine.creditPeriods(anchor, 1, LocalDate.of(2026, 4, 30));
		assertEquals(3, periods.size());
		assertEquals(LocalDate.of(2026, 1, 31), periods.get(0).start());
		assertEquals(LocalDate.of(2026, 2, 27), periods.get(0).end());
		InterestEngine.Period open = InterestEngine.periodHolding(LocalDate.of(2026, 1, 1), 3, LocalDate.of(2026, 5, 10));
		assertEquals(LocalDate.of(2026, 4, 1), open.start());
		assertEquals(LocalDate.of(2026, 6, 30), open.end());
		assertNull(InterestEngine.periodHolding(LocalDate.of(2026, 6, 1), 1, LocalDate.of(2026, 5, 1)));
	}

	@Test
	void estimatedBalanceAddsTheCreditedDays() {
		TreeMap<LocalDate, BigDecimal> totals = new TreeMap<>(Map.of(D1, new BigDecimal("17.80821918"), D1.plusDays(1), new BigDecimal("17.80821918")));
		InterestEngine.Estimate estimate = InterestEngine.estimatedBalance(List.of(verified(D1, "100000")), totals, D1.plusDays(1));
		assertNotNull(estimate);
		assertEquals(new BigDecimal("100035.62"), estimate.balance());
		assertEquals(InterestEngine.endOfIstDay(D1.plusDays(1)), estimate.asOf());
		assertNull(InterestEngine.estimatedBalance(List.of(verified(D1.plusDays(5), "100000")), totals, D1.plusDays(1)));
	}

	@Test
	void aDepositIsRecognisedByTypeOrName() {
		assertEquals("fd", InterestEngine.accountKind("fixed_deposit", null, null));
		assertEquals("fd", InterestEngine.accountKind("savings", "my-1", "HDFC FD 2026"));
		assertEquals("fd", InterestEngine.accountKind("savings", null, "Fixed Deposit"));
		assertEquals("savings", InterestEngine.accountKind("savings", "my-1", "Salary account"));
		assertEquals("savings", InterestEngine.accountKind("current", null, "Fdr"));
	}

	private static BigDecimal round2(BigDecimal value) {
		return InterestEngine.round2(value);
	}

	@Test
	void theInterestIsWorkedOutOnTheBalanceAsItStandsAfterLaterTransactions() {
		Map<LocalDate, BigDecimal> moves = Map.of(D1.plusDays(1), new BigDecimal("-19974"));
		Input in = new Input(InterestEngine.KIND_SAVINGS, List.of(verified(D1, "29825")), List.of(RATE), null, List.of(), D1.plusDays(2), false, null, 60, moves);
		Plan plan = InterestEngine.plan(in);
		assertEquals(3, plan.rows().size());
		// the balance day itself and the day before the repayment keep the saved balance
		assertEquals(new BigDecimal("29825"), plan.rows().get(0).principal());
		// from the repayment day on the principal is 29825 - 19974 = 9851
		assertEquals(new BigDecimal("9851"), plan.rows().get(1).principal());
		assertEquals(new BigDecimal("9851"), plan.rows().get(2).principal());
		assertEquals(new BigDecimal("1.75428767"), plan.rows().get(1).amount());
		// a move dated on or before the balance day is already inside the saved balance
		Input before = new Input(InterestEngine.KIND_SAVINGS, List.of(verified(D1, "29825")), List.of(RATE), null, List.of(), D1, false, null, 60, Map.of(D1, new BigDecimal("-5")));
		assertEquals(new BigDecimal("29825"), InterestEngine.plan(before).rows().get(0).principal());
	}

	@Test
	void aMoveDatedOnTheBalanceDayButCreatedAfterItCountsInTheClosingBalance() {
		Balance base = verified(D1, "1000");
		Late after = new Late(D1, base.asOf().plusSeconds(60), new BigDecimal("-400"));
		Late before = new Late(D1, base.asOf().minusSeconds(60), new BigDecimal("-50"));
		Input in = new Input(InterestEngine.KIND_SAVINGS, List.of(base), List.of(RATE), null, List.of(), D1, false, null, 60, Map.of(), List.of(after, before));
		assertEquals(new BigDecimal("600"), InterestEngine.plan(in).rows().get(0).principal());
	}

	@Test
	void aDayWhoseBalanceWorksOutBelowZeroIsSkippedAndTheOtherDaysStillAccrue() {
		// 1,000 saved; 5,000 goes out the next day (below zero), 6,000 comes in the day after
		Map<LocalDate, BigDecimal> moves = Map.of(D1.plusDays(1), new BigDecimal("-5000"), D1.plusDays(2), new BigDecimal("6000"));
		Input in = new Input(InterestEngine.KIND_SAVINGS, List.of(verified(D1, "1000")), List.of(RATE), null, List.of(), D1.plusDays(2), false, null, 60, moves);

		Plan plan = InterestEngine.plan(in);

		assertEquals("calculated", plan.status());
		assertEquals(List.of(D1, D1.plusDays(2)), plan.rows().stream().map(InterestEngine.Row::date).toList());
		assertEquals(new BigDecimal("1000"), plan.rows().get(0).principal());
		assertEquals(new BigDecimal("2000"), plan.rows().get(1).principal());
		assertTrue(plan.rows().stream().allMatch(r -> r.principal().signum() >= 0 && r.amount().signum() >= 0), "no row with a balance below zero is ever planned");
		assertEquals(1, plan.skipped().size());
		assertEquals(D1.plusDays(1), plan.skipped().get(0).day());
		assertEquals(InterestEngine.BELOW_ZERO, plan.skipped().get(0).reason());
		assertNull(plan.dayTotals().get(D1.plusDays(1)), "the skipped day earns nothing");
	}

	@Test
	void aStoredDayIsNotCorrectedToABalanceBelowZeroAndTheNewDayIsStillWritten() {
		// the day after the balance is already in the ledger; a transaction recorded later makes that day work out below zero
		List<Entry> ledger = List.of(new Entry("e-d1", D1, 1, new BigDecimal("0.17808219"), "estimated"), new Entry("e-day1", D1.plusDays(1), 1, new BigDecimal("12.23510110"), "estimated"));
		Map<LocalDate, BigDecimal> moves = Map.of(D1.plusDays(1), new BigDecimal("-5000"), D1.plusDays(2), new BigDecimal("6000"));
		Input in = new Input(InterestEngine.KIND_SAVINGS, List.of(verified(D1, "1000")), List.of(RATE), null, ledger, D1.plusDays(2), false, null, 60, moves);

		Plan plan = InterestEngine.plan(in);

		assertEquals(1, plan.rows().size(), "only the new day is written");
		assertEquals(D1.plusDays(2), plan.rows().get(0).date());
		assertEquals("accrual", plan.rows().get(0).entryType());
		assertEquals(new BigDecimal("2000"), plan.rows().get(0).principal());
		assertEquals(0, plan.corrections(), "the stored day is left as it is");
		assertEquals(new BigDecimal("12.23510110"), plan.dayTotals().get(D1.plusDays(1)));
	}

	@Test
	void anAccountWhoseOnlyDayWorksOutBelowZeroWritesNothingAndAsksForABalance() {
		Input in = new Input(InterestEngine.KIND_SAVINGS, List.of(verified(D1.minusDays(1), "1000")), List.of(RATE), null,
				List.of(new Entry("e0", D1.minusDays(1), 1, new BigDecimal("0.17808219"), "estimated")), D1, false, null, 60, Map.of(D1, new BigDecimal("-5000")));

		Plan plan = InterestEngine.plan(in);

		assertTrue(plan.rows().isEmpty());
		assertEquals("stale_balance", plan.status());
		assertEquals(InterestEngine.BELOW_ZERO, plan.skipped().get(0).reason());
	}
}
