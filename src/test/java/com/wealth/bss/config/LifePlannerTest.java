package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import com.wealth.common.model.dto.life.LifePlannerAnswersDto;
import com.wealth.common.model.dto.life.LifePlannerResultDto;

class LifePlannerTest {

	private static final LocalDate TODAY = LocalDate.of(2026, 12, 9);

	private static LifePlannerAnswersDto base(String goal) {
		LifePlannerAnswersDto a = new LifePlannerAnswersDto();
		a.setAge(32);
		a.setRetireAge(60);
		a.setIncome(135677);
		a.setLowIncome(135677);
		a.setSpend(110844);
		a.setBank(100000);
		a.setInvest(200000);
		a.setGoal(goal);
		a.setTarget(2500000);
		a.setMonths(96);
		a.setGrowth(6);
		a.setInflation(5);
		a.setMultiple(30);
		a.setBankFirst(true);
		return a;
	}

	@Test
	void homeGoalNeedsAnAmountThatReachesTheGoalInTime() {
		LifePlannerResultDto r = LifePlanner.compute(base("home"), TODAY);
		assertNull(r.getError());
		assertNotNull(r.getNeed());
		assertTrue(r.getReachMonths() != null && r.getReachMonths() <= 96);
		assertEquals(6, r.getCushionMonths());
		assertEquals(27100, r.getGuide(), 0.1);
		assertTrue(r.getTargetFuture() > r.getTarget());
	}

	@Test
	void switchingEmergencyMoneyFirstOffNeedsLess() {
		LifePlannerAnswersDto on = base("home");
		LifePlannerAnswersDto off = base("home");
		off.setBankFirst(false);
		assertTrue(LifePlanner.compute(off, TODAY).getNeed() < LifePlanner.compute(on, TODAY).getNeed());
	}

	@Test
	void inflationRaisesWhatIsNeeded() {
		LifePlannerAnswersDto low = base("home");
		low.setInflation(0);
		assertTrue(LifePlanner.compute(base("home"), TODAY).getNeed() > LifePlanner.compute(low, TODAY).getNeed());
	}

	@Test
	void anAmountNoSavingCanReachIsNotReachableAndNeverAFakeFigure() {
		LifePlannerAnswersDto a = base("custom");
		a.setTarget(1e12);
		a.setMonths(120);
		LifePlannerResultDto r = LifePlanner.compute(a, TODAY);
		assertNull(r.getNeed());
		assertEquals("unreachable", r.getVerdict());
	}

	@Test
	void badInputsGiveAnErrorNotNaN() {
		LifePlannerAnswersDto a = base("home");
		a.setIncome(0);
		assertEquals(LifePlanner.ERR_INCOME, LifePlanner.compute(a, TODAY).getError());
		a = base("home");
		a.setAge(17);
		assertEquals(LifePlanner.ERR_AGE, LifePlanner.compute(a, TODAY).getError());
		a = base("home");
		a.setGoal("foo");
		assertEquals(LifePlanner.ERR_GOAL, LifePlanner.compute(a, TODAY).getError());
		a = base("retire");
		a.setRetireAge(30);
		assertEquals(LifePlanner.ERR_RETIRE, LifePlanner.compute(a, TODAY).getError());
		a = base("home");
		a.setIncome(Double.NaN);
		assertEquals(LifePlanner.ERR_INCOME, LifePlanner.compute(a, TODAY).getError());
	}

	@Test
	void zeroSpendAndNoCardGiveNoInfinity() {
		LifePlannerAnswersDto a = base("home");
		a.setSpend(0);
		a.setCardLimit(0);
		LifePlannerResultDto r = LifePlanner.compute(a, TODAY);
		assertNull(r.getError());
		assertNull(r.getBankMonths());
		assertNull(r.getCardUse());
		assertTrue(r.isMetCard());
		assertFalse(Double.isInfinite(r.getShareSaved()));
	}

	@Test
	void debtGoalUsesTheInterestRateAndStartsWithOneMonthCushion() {
		LifePlannerAnswersDto a = base("debt");
		a.setTarget(400000);
		a.setMonths(12);
		a.setRate(36);
		LifePlannerResultDto r = LifePlanner.compute(a, TODAY);
		assertNotNull(r.getNeed());
		assertTrue(r.getNeed() > 400000.0 / 12);
		assertNotNull(r.getDebtInterest());
		assertEquals(1, r.getCushionMonths());
	}

	@Test
	void aPaymentBelowTheInterestNeverClearsTheDebt() {
		LifePlannerAnswersDto a = base("debt");
		a.setTarget(400000);
		a.setMonths(12);
		a.setRate(36);
		a.setMonthly(1000.0);
		LifePlannerResultDto r = LifePlanner.compute(a, TODAY);
		assertNull(r.getReachMonths());
		assertNull(r.getDebtInterest());
	}

	@Test
	void retirementShowsOtherStopWorkingAgesAndSoonModeShowsHowLongItLasts() {
		LifePlannerAnswersDto a = base("retire");
		a.setTarget(30 * 110844.0 * 12);
		LifePlannerResultDto far = LifePlanner.compute(a, TODAY);
		assertEquals(3, far.getAlternatives().size());
		assertFalse(far.isRetiringSoon());
		LifePlannerAnswersDto soon = base("retire");
		soon.setAge(58);
		soon.setRetireAge(60);
		soon.setInvest(9000000);
		soon.setHave(9000000);
		soon.setPension(30000);
		soon.setSpend(80000);
		soon.setTarget(30 * 50000.0 * 12);
		LifePlannerResultDto r = LifePlanner.compute(soon, TODAY);
		assertTrue(r.isRetiringSoon());
		assertNotNull(r.getLastsMonths());
		assertTrue(r.getLastsToAge() > 60);
	}

	@Test
	void lowMonthShareShownOnlyWhenIncomeVaries() {
		LifePlannerAnswersDto a = base("home");
		a.setVaries(true);
		a.setLowIncome(60000);
		LifePlannerResultDto r = LifePlanner.compute(a, TODAY);
		assertNotNull(r.getLowMonthShare());
		assertEquals(9, r.getCushionMonths());
	}

	@Test
	void growthAndInflationAreKeptInRange() {
		LifePlannerAnswersDto a = base("home");
		a.setGrowth(999);
		a.setInflation(-5);
		LifePlanner.clean(a);
		assertEquals(12, a.getGrowth(), 0);
		assertEquals(0, a.getInflation(), 0);
	}
}
