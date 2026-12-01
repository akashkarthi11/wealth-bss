package com.wealth.bss.config;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

// Rolls a credit card's billed and unbilled amounts forward from the day the owner set them: spends add to the unbilled amount, payments and refunds reduce the billed amount first (then the unbilled),
// and on each bill day the unbilled amount moves into the billed amount (the amount to pay) and the unbilled amount starts again from zero.
// The stored amounts are never changed: this is the figure worked out for today.
public final class CardCycle {

	private CardCycle() {
	}

	private static final int MAX_DAYS = 400;

	// What one day did to the card: spent (spends and investments on it) and paid (payments to the card and refunds).
	public record Day(BigDecimal spent, BigDecimal paid) {
	}

	// rolled: true when anything after the set day changed the figures.
	public record Amounts(BigDecimal billed, BigDecimal unbilled, boolean rolled) {
	}

	// The bill day of a month: the chosen day, or the last day of a shorter month.
	public static boolean isBillDay(LocalDate day, Integer billDay) {
		return billDay != null && day.getDayOfMonth() == Math.min(billDay, day.lengthOfMonth());
	}

	// setDay is the day the amounts were set (what happened that day is inside them); the roll runs for the days after it through today.
	public static Amounts roll(BigDecimal billed, BigDecimal unbilled, LocalDate setDay, LocalDate today, Integer billDay, Map<LocalDate, Day> days) {
		BigDecimal b = billed == null ? BigDecimal.ZERO : billed;
		BigDecimal u = unbilled == null ? BigDecimal.ZERO : unbilled;
		boolean rolled = false;
		LocalDate from = setDay.plusDays(1);
		if (today.isBefore(from) || from.plusDays(MAX_DAYS).isBefore(today)) {
			return new Amounts(billed, unbilled, false);
		}
		for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
			Day day = days.get(d);
			if (day != null) {
				if (day.spent() != null && day.spent().signum() != 0) {
					u = u.add(day.spent());
					rolled = true;
				}
				if (day.paid() != null && day.paid().signum() > 0) {
					BigDecimal fromBilled = day.paid().min(b);
					b = b.subtract(fromBilled);
					u = u.subtract(day.paid().subtract(fromBilled)).max(BigDecimal.ZERO);
					rolled = true;
				}
			}
			if (isBillDay(d, billDay) && u.signum() != 0) {
				b = b.add(u);
				u = BigDecimal.ZERO;
				rolled = true;
			}
		}
		return new Amounts(b.setScale(2, java.math.RoundingMode.HALF_UP), u.setScale(2, java.math.RoundingMode.HALF_UP), rolled);
	}
}
