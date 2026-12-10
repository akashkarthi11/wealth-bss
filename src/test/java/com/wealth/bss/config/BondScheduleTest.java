package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.wealth.bss.config.BondSchedule.Payout;
import com.wealth.bss.config.BondSchedule.Terms;

class BondScheduleTest {

	private static final BigDecimal ONE = BigDecimal.ONE;

	private static Terms quarterly(String dayCount, String issueDate) {
		return new Terms(new BigDecimal("10000"), new BigDecimal("0.0975"), "fixed", "quarterly", dayCount, issueDate == null ? null : LocalDate.parse(issueDate),
				LocalDate.parse("2028-11-27"), "at_maturity");
	}

	private static String line(Payout payout) {
		return payout.dueOn() + " " + payout.kind() + " " + payout.amount();
	}

	// The owner's bond: 9.75% on 10,000 paid every quarter to 27 Nov 2028. 10,000 x 9.75% x 92 / 365 = 245.75, the payout the broker shows for 27 Feb 2027.
	@Test
	void aQuarterlyBondPaysOnTheMaturityDayOfEveryThirdMonthAndThePrincipalAtTheEnd() {
		List<Payout> rows = BondSchedule.payouts(quarterly("actual_actual", null), ONE, LocalDate.parse("2026-12-01"));

		assertEquals(List.of("2027-02-27 interest 245.75", "2027-05-27 interest 237.74", "2027-08-27 interest 245.75", "2027-11-27 interest 245.75", "2028-02-27 interest 245.75",
				"2028-05-27 interest 239.75", "2028-08-27 interest 245.75", "2028-11-27 interest 245.75", "2028-11-27 principal 10000.00"), rows.stream().map(BondScheduleTest::line).toList());
	}

	@Test
	void aPeriodHoldingA29FebruaryCountsA366DayYearOnlyForActualActual() {
		List<Payout> rows = BondSchedule.payouts(quarterly("actual_365", null), ONE, LocalDate.parse("2028-03-01"));

		assertEquals("2028-05-27 interest 240.41", line(rows.get(0)));
		assertTrue(BondSchedule.holdsLeapDay(LocalDate.parse("2028-02-27"), LocalDate.parse("2028-05-27")));
		assertTrue(BondSchedule.holdsLeapDay(LocalDate.parse("2028-02-28"), LocalDate.parse("2028-02-29")));
		assertFalse(BondSchedule.holdsLeapDay(LocalDate.parse("2028-02-29"), LocalDate.parse("2028-05-29")));
		assertFalse(BondSchedule.holdsLeapDay(LocalDate.parse("2027-11-27"), LocalDate.parse("2028-02-27")));
	}

	@Test
	void theAmountsAreForAllTheBondsHeldAndAPayoutOnThePurchaseDayIsNotExpected() {
		List<Payout> rows = BondSchedule.payouts(quarterly("actual_actual", null), new BigDecimal("3"), LocalDate.parse("2028-08-27"));

		assertEquals(List.of("2028-11-27 interest 737.25", "2028-11-27 principal 30000.00"), rows.stream().map(BondScheduleTest::line).toList());
	}

	@Test
	void theFirstPeriodStartsOnTheIssueDateAndNothingIsDueOnOrBeforeIt() {
		List<Payout> rows = BondSchedule.payouts(quarterly("actual_actual", "2026-12-10"), ONE, LocalDate.parse("2020-01-01"));

		assertEquals("2027-02-27 interest 211.03", line(rows.get(0)));
		assertEquals(9, rows.size());
	}

	@Test
	void aZeroCouponBondAndOneThatPaysAtMaturityHaveOnlyThePrincipal() {
		Terms zero = new Terms(new BigDecimal("1000"), BigDecimal.ZERO, "zero", "on_maturity", "actual_actual", null, LocalDate.parse("2030-01-15"), "at_maturity");
		Terms cumulative = new Terms(new BigDecimal("1000"), new BigDecimal("0.08"), "fixed", "on_maturity", "actual_actual", null, LocalDate.parse("2030-01-15"), "at_maturity");

		assertEquals(List.of("2030-01-15 principal 2000.00"), BondSchedule.payouts(zero, new BigDecimal("2"), LocalDate.parse("2026-12-01")).stream().map(BondScheduleTest::line).toList());
		assertEquals(List.of("2030-01-15 principal 1000.00"), BondSchedule.payouts(cumulative, ONE, LocalDate.parse("2026-12-01")).stream().map(BondScheduleTest::line).toList());
	}

	@Test
	void aBondRepaidInPartsGetsItsInterestDatesAndNoPrincipal() {
		Terms terms = new Terms(new BigDecimal("1000"), new BigDecimal("0.10"), "fixed", "yearly", "actual_365", null, LocalDate.parse("2028-06-30"), "in_parts");

		assertEquals(List.of("2027-06-30 interest 100.00", "2028-06-30 interest 100.27"),
				BondSchedule.payouts(terms, ONE, LocalDate.parse("2026-12-01")).stream().map(BondScheduleTest::line).toList());
	}

	// Each date is counted from the maturity date, so a bond maturing on the 31st pays on the last day of a shorter month and on the 31st again after it.
	@Test
	void aMonthlyBondMaturingOnThe31stPaysOnTheLastDayOfAShorterMonth() {
		Terms terms = new Terms(new BigDecimal("100000"), new BigDecimal("0.12"), "fixed", "monthly", "actual_365", null, LocalDate.parse("2027-03-31"), "at_maturity");

		List<Payout> rows = BondSchedule.payouts(terms, ONE, LocalDate.parse("2026-12-15"));

		assertEquals(List.of("2026-12-31", "2027-01-31", "2027-02-28", "2027-03-31", "2027-03-31"), rows.stream().map(row -> row.dueOn().toString()).toList());
		assertEquals(new BigDecimal("920.55"), rows.get(2).amount());
	}

	private static Terms inTwoParts() {
		return new Terms(new BigDecimal("1000"), new BigDecimal("0.10"), "fixed", "yearly", "actual_365", null, LocalDate.parse("2028-06-30"), "in_parts",
				List.of(new BondSchedule.Part(LocalDate.parse("2027-06-30"), new BigDecimal("50")), new BondSchedule.Part(LocalDate.parse("2028-06-30"), new BigDecimal("50"))));
	}

	// Half the principal goes back on 30 Jun 2027, so the year after it earns interest on 500: 500 x 10% x 366 / 365 = 50.14.
	@Test
	void aBondRepaidInPartsPaysEachPartAndInterestOnWhatIsStillOwed() {
		assertEquals(List.of("2027-06-30 interest 100.00", "2027-06-30 principal 500.00", "2028-06-30 interest 50.14", "2028-06-30 principal 500.00"),
				BondSchedule.payouts(inTwoParts(), ONE, LocalDate.parse("2026-12-01")).stream().map(BondScheduleTest::line).toList());
	}

	@Test
	void aPartRepaidBeforeThePurchaseIsNotExpectedAndTheUnitsMultiplyEveryAmount() {
		assertEquals(List.of("2028-06-30 interest 100.28", "2028-06-30 principal 1000.00"),
				BondSchedule.payouts(inTwoParts(), new BigDecimal("2"), LocalDate.parse("2027-07-01")).stream().map(BondScheduleTest::line).toList());
	}

	@Test
	void aBondFullyRepaidEarlyStopsPayingInterest() {
		Terms terms = new Terms(new BigDecimal("1000"), new BigDecimal("0.10"), "fixed", "yearly", "actual_365", null, LocalDate.parse("2029-06-30"), "in_parts",
				List.of(new BondSchedule.Part(LocalDate.parse("2027-06-30"), new BigDecimal("100"))));

		assertEquals(List.of("2027-06-30 interest 100.00", "2027-06-30 principal 1000.00"), BondSchedule.payouts(terms, ONE, LocalDate.parse("2026-12-01")).stream().map(BondScheduleTest::line).toList());
	}

	// The owner's broker screen: 3 bonds of 1,000 at 8.75%, interest on the 1st of every month from 1 Jan 2027, 22.29 for a 31-day month, 20.13 for February, 34 payouts.
	@Test
	void aBondPayingOnTheFirstOfEveryMonthMatchesTheBrokersFiguresAndRoundsPerBond() {
		Terms terms = new Terms(new BigDecimal("1000"), new BigDecimal("0.0875"), "fixed", "monthly", "actual_365", LocalDate.parse("2026-09-24"), LocalDate.parse("2029-09-24"), "at_maturity",
				List.of(), 1);

		List<Payout> rows = BondSchedule.payouts(terms, new BigDecimal("3"), LocalDate.parse("2026-12-09"));

		List<Payout> interest = rows.stream().filter(row -> BondSchedule.INTEREST.equals(row.kind())).toList();
		assertEquals(34, interest.size());
		assertEquals("2027-01-01 interest 22.29", line(interest.get(0)));
		assertEquals("2027-02-01 interest 22.29", line(interest.get(1)));
		assertEquals("2027-03-01 interest 20.13", line(interest.get(2)));
		assertEquals("2029-10-01 interest 16.53", line(interest.get(33)));
		assertEquals("2029-09-24 principal 3000.00", line(rows.get(rows.size() - 2)));
	}

	@Test
	void aPayoutDayBeyondAShortMonthFallsOnItsLastDay() {
		Terms terms = new Terms(new BigDecimal("1000"), new BigDecimal("0.12"), "fixed", "monthly", "actual_365", null, LocalDate.parse("2027-04-30"), "at_maturity", List.of(), 31);

		assertEquals(List.of("2026-12-31", "2027-01-31", "2027-02-28", "2027-03-31", "2027-04-30"),
				BondSchedule.payouts(terms, ONE, LocalDate.parse("2026-12-15")).stream().map(row -> row.dueOn().toString()).toList().subList(0, 5));
	}

	@Test
	void aBondAlreadyMaturedOnThePurchaseDayExpectsNothing() {
		assertEquals(List.of(), BondSchedule.payouts(quarterly("actual_actual", null), ONE, LocalDate.parse("2028-11-27")));
	}
}
