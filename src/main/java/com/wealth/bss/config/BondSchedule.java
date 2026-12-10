package com.wealth.bss.config;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Year;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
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

	private static final BigDecimal HUNDRED = new BigDecimal("100");
	private static final int MONEY_SCALE = 2;
	private static final int MAX_PERIODS = 1200;

	// couponRate is a fraction a year (0.0975 for 9.75%). issueDate may be null.
	// parts: the principal repaid in parts, each a day and a percent of the face value; empty when repaid at maturity.
	// payoutDay: the day of the month interest is paid (a shorter month pays on its last day); null counts the dates back from the maturity date.
	public record Terms(BigDecimal faceValue, BigDecimal couponRate, String couponType, String frequency, String dayCount, LocalDate issueDate, LocalDate maturityDate, String repayment,
			List<Part> parts, Integer payoutDay) {

		public Terms(BigDecimal faceValue, BigDecimal couponRate, String couponType, String frequency, String dayCount, LocalDate issueDate, LocalDate maturityDate, String repayment) {
			this(faceValue, couponRate, couponType, frequency, dayCount, issueDate, maturityDate, repayment, List.of(), null);
		}

		public Terms(BigDecimal faceValue, BigDecimal couponRate, String couponType, String frequency, String dayCount, LocalDate issueDate, LocalDate maturityDate, String repayment,
				List<Part> parts) {
			this(faceValue, couponRate, couponType, frequency, dayCount, issueDate, maturityDate, repayment, parts, null);
		}
	}

	public record Part(LocalDate dueOn, BigDecimal percent) {
	}

	public record Payout(LocalDate dueOn, String kind, BigDecimal amount) {
	}

	private BondSchedule() {
	}

	// Oldest first. Without a payout day the dates step back from the maturity date by the payout period, so the last interest date is the maturity date. With one, the last
	// date is the first such day on or after maturity and the dates step back from it; the last period ends on the maturity date. Each date carries the interest of the whole
	// period before it (the buyer of a bond gets the full coupon), before tax. The interest of one bond is rounded to the paisa and then multiplied by the bonds held, as
	// brokers show it.
	public static List<Payout> payouts(Terms terms, BigDecimal units, LocalDate boughtOn) {
		List<Payout> rows = new ArrayList<>();
		BigDecimal face = terms.faceValue().multiply(units);
		Integer months = MONTHS.get(terms.frequency());
		if (months != null && !COUPON_ZERO.equals(terms.couponType()) && terms.couponRate() != null && terms.couponRate().signum() > 0) {
			LocalDate last = lastInterestDate(terms.maturityDate(), terms.payoutDay());
			for (int step = 0; step < MAX_PERIODS; step++) {
				LocalDate due = stepBack(last, (long) months * step, terms.payoutDay());
				if (!due.isAfter(boughtOn) || (terms.issueDate() != null && !due.isAfter(terms.issueDate()))) {
					break;
				}
				LocalDate start = stepBack(last, (long) months * (step + 1), terms.payoutDay());
				if (terms.issueDate() != null && start.isBefore(terms.issueDate())) {
					start = terms.issueDate();
				}
				LocalDate end = due.isAfter(terms.maturityDate()) ? terms.maturityDate() : due;
				BigDecimal owed = terms.faceValue().multiply(outstanding(terms.parts(), start)).divide(HUNDRED, MONEY_SCALE + 6, RoundingMode.HALF_UP);
				if (owed.signum() > 0 && end.isAfter(start)) {
					BigDecimal one = interest(owed, terms.couponRate(), terms.dayCount(), start, end);
					rows.add(new Payout(due, INTEREST, one.multiply(units).setScale(MONEY_SCALE, RoundingMode.HALF_UP)));
				}
			}
			Collections.reverse(rows);
		}
		if (AT_MATURITY.equals(terms.repayment()) && terms.maturityDate().isAfter(boughtOn)) {
			rows.add(new Payout(terms.maturityDate(), PRINCIPAL, face.setScale(MONEY_SCALE, RoundingMode.HALF_UP)));
		} else if (terms.parts() != null) {
			for (Part part : terms.parts()) {
				if (part.dueOn().isAfter(boughtOn)) {
					rows.add(new Payout(part.dueOn(), PRINCIPAL, face.multiply(part.percent()).divide(HUNDRED, MONEY_SCALE, RoundingMode.HALF_UP)));
				}
			}
		}
		rows.sort(Comparator.comparing(Payout::dueOn).thenComparing(Payout::kind));
		return rows;
	}

	// The maturity date, or with a payout day the first such day on or after it.
	private static LocalDate lastInterestDate(LocalDate maturity, Integer payoutDay) {
		if (payoutDay == null) {
			return maturity;
		}
		LocalDate last = onDay(YearMonth.from(maturity), payoutDay);
		return last.isBefore(maturity) ? onDay(YearMonth.from(maturity).plusMonths(1), payoutDay) : last;
	}

	// The date the given number of months before the last interest date (the same payout day, or the day of the last date when there is none).
	private static LocalDate stepBack(LocalDate last, long months, Integer payoutDay) {
		return payoutDay == null ? last.minusMonths(months) : onDay(YearMonth.from(last).minusMonths(months), payoutDay);
	}

	private static LocalDate onDay(YearMonth month, int day) {
		return month.atDay(Math.min(day, month.lengthOfMonth()));
	}

	// The percent of the face value still owed on a day: 100 less every part repaid on or before it. Interest of a period is worked out on what was owed on its first day.
	static BigDecimal outstanding(List<Part> parts, LocalDate day) {
		BigDecimal owed = HUNDRED;
		if (parts != null) {
			for (Part part : parts) {
				if (!part.dueOn().isAfter(day)) {
					owed = owed.subtract(part.percent());
				}
			}
		}
		return owed.signum() < 0 ? BigDecimal.ZERO : owed;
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
