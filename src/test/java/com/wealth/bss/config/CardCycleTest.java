package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.wealth.bss.config.CardCycle.Amounts;
import com.wealth.bss.config.CardCycle.Day;

class CardCycleTest {

	private static final LocalDate SET = LocalDate.of(2026, 12, 1);

	private static BigDecimal n(String v) {
		return new BigDecimal(v);
	}

	private static Day spent(String v) {
		return new Day(n(v), BigDecimal.ZERO);
	}

	private static Day paid(String v) {
		return new Day(BigDecimal.ZERO, n(v));
	}

	@Test
	void theUnbilledAmountMovesIntoTheBilledAmountOnTheBillDay() {
		// billed 52146, unbilled 20000 on 1 Dec; bill day 20; 2000 spent on 10 Dec and 500 on 20 Dec
		Map<LocalDate, Day> days = Map.of(LocalDate.of(2026, 12, 10), spent("2000"), LocalDate.of(2026, 12, 20), spent("500"));
		Amounts before = CardCycle.roll(n("52146"), n("20000"), SET, LocalDate.of(2026, 12, 19), 20, days);
		assertEquals(n("52146.00"), before.billed());
		assertEquals(n("22000.00"), before.unbilled());
		assertTrue(before.rolled());
		// on the bill day itself: what was spent that day is in the bill
		Amounts on = CardCycle.roll(n("52146"), n("20000"), SET, LocalDate.of(2026, 12, 20), 20, days);
		assertEquals(n("74646.00"), on.billed());
		assertEquals(n("0.00"), on.unbilled());
		// spending after the bill day starts the next unbilled amount
		Amounts after = CardCycle.roll(n("52146"), n("20000"), SET, LocalDate.of(2026, 12, 25), 20, Map.of(LocalDate.of(2026, 12, 10), spent("2000"), LocalDate.of(2026, 12, 20), spent("500"), LocalDate.of(2026, 12, 22), spent("100")));
		assertEquals(n("74646.00"), after.billed());
		assertEquals(n("100.00"), after.unbilled());
	}

	@Test
	void aPaymentReducesTheBilledAmountFirstThenTheUnbilledAmount() {
		Amounts partly = CardCycle.roll(n("5000"), n("1000"), SET, LocalDate.of(2026, 12, 5), null, Map.of(LocalDate.of(2026, 12, 3), paid("2000")));
		assertEquals(n("3000.00"), partly.billed());
		assertEquals(n("1000.00"), partly.unbilled());
		Amounts more = CardCycle.roll(n("5000"), n("1000"), SET, LocalDate.of(2026, 12, 5), null, Map.of(LocalDate.of(2026, 12, 3), paid("5500")));
		assertEquals(n("0.00"), more.billed());
		assertEquals(n("500.00"), more.unbilled());
		Amounts over = CardCycle.roll(n("5000"), n("1000"), SET, LocalDate.of(2026, 12, 5), null, Map.of(LocalDate.of(2026, 12, 3), paid("9000")));
		assertEquals(n("0.00"), over.billed());
		assertEquals(n("0.00"), over.unbilled());
	}

	@Test
	void nothingAfterTheSetDayChangesNothing() {
		Amounts same = CardCycle.roll(n("52146"), n("20000"), SET, LocalDate.of(2026, 12, 15), 20, Map.of());
		assertFalse(same.rolled());
		assertEquals(n("52146.00"), same.billed());
		// a spend after the set time on the set day counts, and the set day never moves the bill
		Amounts today = CardCycle.roll(n("100"), n("50"), SET, SET, 1, Map.of(SET, spent("30")));
		assertEquals(n("100.00"), today.billed());
		assertEquals(n("80.00"), today.unbilled());
		assertFalse(CardCycle.roll(n("100"), n("50"), SET, SET, 1, Map.of()).rolled());
		Amounts future = CardCycle.roll(n("100"), n("50"), SET, LocalDate.of(2026, 11, 1), 1, Map.of());
		assertFalse(future.rolled());
	}

	@Test
	void aShortMonthBillsOnItsLastDayAndNoBillDayNeverMovesAnything() {
		LocalDate set = LocalDate.of(2027, 2, 1);
		Amounts feb = CardCycle.roll(n("0"), n("300"), set, LocalDate.of(2027, 2, 28), 31, Map.of());
		assertEquals(n("300.00"), feb.billed());
		assertEquals(n("0.00"), feb.unbilled());
		assertTrue(CardCycle.isBillDay(LocalDate.of(2027, 2, 28), 31));
		assertFalse(CardCycle.isBillDay(LocalDate.of(2027, 2, 27), 31));
		Amounts none = CardCycle.roll(n("0"), n("300"), set, LocalDate.of(2027, 2, 28), null, Map.of());
		assertEquals(n("300.00"), none.unbilled());
		assertFalse(none.rolled());
	}

	@Test
	void theSliceCardOfDecember2026MovesItsBillAndTakesThePayment() {
		Map<LocalDate, Day> days = Map.of(LocalDate.of(2026, 12, 18), spent("1113.00"), LocalDate.of(2026, 12, 19), new Day(n("2631.89"), n("75.00")), LocalDate.of(2026, 12, 20), spent("1776.39"),
				LocalDate.of(2026, 12, 21), spent("245.00"), LocalDate.of(2026, 12, 22), spent("1197.00"), LocalDate.of(2026, 12, 23), new Day(n("485.00"), n("4812.09")), LocalDate.of(2026, 12, 24),
				spent("859.00"), LocalDate.of(2026, 12, 25), spent("579.80"));
		Amounts card = CardCycle.roll(n("0"), n("90795.58"), LocalDate.of(2026, 12, 17), LocalDate.of(2026, 12, 25), 20, days);
		assertEquals(n("91429.77"), card.billed());
		assertEquals(n("3365.80"), card.unbilled());
	}

	@Test
	void theBanksBillSplitsWhatIsOwedAndTheLastBillDayIsBeforeToday() {
		Amounts split = CardCycle.split(n("0"), n("1000"), n("900"));
		assertEquals(n("900"), split.billed());
		assertEquals(n("100"), split.unbilled());
		assertEquals(BigDecimal.ZERO, CardCycle.split(n("0"), n("500"), n("900")).unbilled());
		assertEquals(null, CardCycle.split(null, null, n("900")).unbilled());
		assertEquals(LocalDate.of(2026, 12, 20), CardCycle.lastBillDay(LocalDate.of(2026, 12, 25), 20));
		assertEquals(LocalDate.of(2026, 11, 20), CardCycle.lastBillDay(LocalDate.of(2026, 12, 20), 20));
		assertEquals(LocalDate.of(2027, 2, 28), CardCycle.lastBillDay(LocalDate.of(2027, 3, 5), 31));
		assertEquals(null, CardCycle.lastBillDay(LocalDate.of(2027, 3, 5), null));
	}

	@Test
	void severalBillDaysInARowRollTheBillUp() {
		Amounts months = CardCycle.roll(n("0"), n("100"), SET, LocalDate.of(2027, 2, 25), 10, Map.of(LocalDate.of(2026, 12, 15), spent("50"), LocalDate.of(2027, 1, 12), spent("25")));
		// 10 Dec: 100 billed; 15 Dec spent 50 -> 10 Jan: 50 billed; 12 Jan spent 25 -> 10 Feb: 25 billed
		assertEquals(n("175.00"), months.billed());
		assertEquals(n("0.00"), months.unbilled());
	}

	@Test
	void anUnsetAmountCountsAsZeroAndAnOldSetDayIsLeftAlone() {
		Amounts unset = CardCycle.roll(null, null, SET, LocalDate.of(2026, 12, 5), null, Map.of(LocalDate.of(2026, 12, 2), spent("40")));
		assertEquals(n("0.00"), unset.billed());
		assertEquals(n("40.00"), unset.unbilled());
		Amounts old = CardCycle.roll(n("1"), n("1"), LocalDate.of(2020, 1, 1), LocalDate.of(2026, 12, 5), 5, Map.of());
		assertFalse(old.rolled());
	}
}
