package com.wealth.bss.config;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Year;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

// The payout calendar of one bond holding: every interest date after the day it was bought, and the principal on the maturity date. Pure: no clock, no database.
public final class BondSchedule {

	public static final String INTEREST = "interest";
	public static final String PRINCIPAL = "principal";
	public static final String COUPON_ZERO = "zero";
	public static final String ACTUAL_ACTUAL = "actual_actual";
	public static final String AT_MATURITY = "at_maturity";
	// The months between two interest dates. on_maturity is not here: it has no interest dates.
	public static final Map<String, Integer> MONTHS = Map.of("monthly", 1, "quarterly", 3, "half_yearly", 6, "yearly", 12);

	private static final int MONEY_SCALE = 2;
	private static final int MAX_PERIODS = 1200;

	// couponRate is a fraction a year (0.0975 for 9.75%). issueDate may be null.
	public record Terms(BigDecimal faceValue, BigDecimal couponRate, String couponType, String frequency, String dayCount, LocalDate issueDate, LocalDate maturityDate, String repayment) {
	}

	public record Payout(LocalDate dueOn, String kind, BigDecimal amount) {
	}

	private BondSchedule() {
	}

	// Oldest first. The dates step back from the maturity date by the payout period, so the last interest date is the maturity date. Each date carries the interest of the whole
	// period before it (the buyer of a bond gets the full coupon), before tax.
	public static List<Payout> payouts(Terms terms, BigDecimal units, LocalDate boughtOn) {
		List<Payout> rows = new ArrayList<>();
		BigDecimal face = terms.faceValue().multiply(units);
		Integer months = MONTHS.get(terms.frequency());
		if (months != null && !COUPON_ZERO.equals(terms.couponType()) && terms.couponRate() != null && terms.couponRate().signum() > 0) {
			for (int step = 0; step < MAX_PERIODS; step++) {
				LocalDate due = terms.maturityDate().minusMonths((long) months * step);
				if (!due.isAfter(boughtOn) || (terms.issueDate() != null && !due.isAfter(terms.issueDate()))) {
					break;
				}
				LocalDate start = terms.maturityDate().minusMonths((long) months * (step + 1));
				if (terms.issueDate() != null && start.isBefore(terms.issueDate())) {
					start = terms.issueDate();
				}
				rows.add(new Payout(due, INTEREST, interest(face, terms.couponRate(), terms.dayCount(), start, due)));
			}
			Collections.reverse(rows);
		}
		if (AT_MATURITY.equals(terms.repayment()) && terms.maturityDate().isAfter(boughtOn)) {
			rows.add(new Payout(terms.maturityDate(), PRINCIPAL, face.setScale(MONEY_SCALE, RoundingMode.HALF_UP)));
		}
		return rows;
	}

	// face x rate x days / 365; the year is 366 days when the count is actual/actual and the period holds a 29 February.
	static BigDecimal interest(BigDecimal face, BigDecimal couponRate, String dayCount, LocalDate start, LocalDate due) {
		long days = ChronoUnit.DAYS.between(start, due);
		int year = ACTUAL_ACTUAL.equals(dayCount) && holdsLeapDay(start, due) ? 366 : 365;
		return face.multiply(couponRate).multiply(BigDecimal.valueOf(days)).divide(BigDecimal.valueOf(year), MONEY_SCALE, RoundingMode.HALF_UP);
	}

	// A 29 February after the start and on or before the end.
	static boolean holdsLeapDay(LocalDate start, LocalDate end) {
		for (int year = start.getYear(); year <= end.getYear(); year++) {
			if (Year.isLeap(year)) {
				LocalDate leapDay = LocalDate.of(year, 2, 29);
				if (leapDay.isAfter(start) && !leapDay.isAfter(end)) {
					return true;
				}
			}
		}
		return false;
	}
}
