package com.wealth.bss.config;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

// The interest arithmetic, with no database: interest(D) = principal(D) x annual rate(D) / (366 in a leap year, else 365), 8 decimals.
// Savings accrue from the latest recorded balance that is not too old; a fixed deposit from its terms until the day before maturity.
// A day already in the ledger is never rewritten: a changed result becomes a correction row (revision + 1) and a bank-confirmed day is left alone.
public final class InterestEngine {

	private InterestEngine() {
	}

	public static final ZoneId IST = ZoneId.of("Asia/Kolkata");
	public static final int MAX_CATCH_UP_DAYS = 90;
	public static final int CORRECTION_WINDOW_DAYS = 30;
	public static final int FD_MAX_DAYS = 1200;
	public static final int STALE_PRINCIPAL_DAYS = 2;
	// why a day is skipped when the balance of a bank account works out below zero
	public static final String BELOW_ZERO = "balance below zero";
	public static final String FD_EMPTY = "FD balance is 0";
	// Periods are counted from here when an account has no start of its own.
	public static final LocalDate DEFAULT_ANCHOR = LocalDate.of(2020, 1, 1);
	public static final String KIND_FD = "fd";
	public static final String KIND_SAVINGS = "savings";
	public static final String PAYOUT_CUMULATIVE = "cumulative";

	// How often the bank pays the interest into the account, in months (daily and on_maturity have no period).
	public static final Map<String, Integer> FREQ_MONTHS = new LinkedHashMap<>();
	private static final Map<String, Integer> PERIOD_MONTHS = Map.of("monthly", 1, "quarterly", 3, "half_yearly", 6, "yearly", 12);
	private static final Pattern FD_WORDS = Pattern.compile("\\bfixed[\\s_-]*deposit\\b|\\bfd\\b");

	static {
		FREQ_MONTHS.put("monthly", 1);
		FREQ_MONTHS.put("bimonthly", 2);
		FREQ_MONTHS.put("quarterly", 3);
		FREQ_MONTHS.put("half_yearly", 6);
		FREQ_MONTHS.put("yearly", 12);
	}

	public record Balance(Instant asOf, BigDecimal balance, String status, String enteredBy) {
	}

	public record Rate(String id, BigDecimal annualRate, LocalDate from, LocalDate to, String sourceUrl) {
	}

	public record Terms(BigDecimal principal, LocalDate bookedOn, LocalDate maturityOn, String payout, String compounding) {
	}

	public record Entry(String id, LocalDate date, int revision, BigDecimal amount, String status) {
	}

	// Paid every `months`, counted from `anchor`; endsOn (a deposit's last day before maturity) stops the periods there.
	public record Credit(int months, LocalDate anchor, LocalDate endsOn) {
	}

	public record Row(LocalDate date, BigDecimal principal, BigDecimal annualRate, int dayCount, BigDecimal amount, String entryType, int revision, String supersedesId, String rateId,
			String sourceUrl, String status, String notes) {
	}

	public record Skip(LocalDate day, String reason) {
	}

	public record Period(LocalDate start, LocalDate end) {
	}

	public record Estimate(BigDecimal balance, Instant asOf, BigDecimal credited, String note) {
	}

	// moves: the net move of the account's other transactions by day (income adds, money out subtracts; interest entries left out), so the interest is worked out on the balance as it stands, not the older saved one
	// Same-day moves: transactions with their creation time, so one dated on the saved balance's day but created after it counts toward the closing balance.
	public record Late(LocalDate day, Instant createdAt, BigDecimal amount) {
	}

	public record Input(String kind, List<Balance> balances, List<Rate> rates, Terms terms, List<Entry> ledger, LocalDate through, boolean dailyCredit, Credit credit, int maxAgeDays, Map<LocalDate, BigDecimal> moves, List<Late> late) {

		public Input(String kind, List<Balance> balances, List<Rate> rates, Terms terms, List<Entry> ledger, LocalDate through, boolean dailyCredit, Credit credit, int maxAgeDays, Map<LocalDate, BigDecimal> moves) {
			this(kind, balances, rates, terms, ledger, through, dailyCredit, credit, maxAgeDays, moves, List.of());
		}

		public Input(String kind, List<Balance> balances, List<Rate> rates, Terms terms, List<Entry> ledger, LocalDate through, boolean dailyCredit, Credit credit, int maxAgeDays) {
			this(kind, balances, rates, terms, ledger, through, dailyCredit, credit, maxAgeDays, Map.of());
		}
	}

	public record Plan(String status, List<Row> rows, List<Skip> skipped, LocalDate last, int corrections, TreeMap<LocalDate, BigDecimal> dayTotals, TreeMap<LocalDate, BigDecimal> creditTotals) {
	}

	private record Computed(String problem, BigDecimal principal, Rate rate, int dayCount, BigDecimal interest, String basis) {
	}

	// A fixed deposit when the account type, the linked product or the name says so, so a deposit under a savings type never accrues from a savings balance.
	public static String accountKind(String subtypeCode, String productKey, String accountName) {
		if ("fixed_deposit".equals(subtypeCode)) {
			return KIND_FD;
		}
		StringBuilder text = new StringBuilder();
		for (String part : new String[] { subtypeCode, productKey, accountName }) {
			if (part != null && !part.isEmpty()) {
				text.append(text.length() > 0 ? " " : "").append(part);
			}
		}
		return FD_WORDS.matcher(text.toString().toLowerCase()).find() ? KIND_FD : KIND_SAVINGS;
	}

	public static LocalDate istDay(Instant instant) {
		return instant.atZone(IST).toLocalDate();
	}

	public static Instant endOfIstDay(LocalDate day) {
		return day.atTime(LocalTime.of(23, 59, 59)).atZone(IST).toInstant();
	}

	private static Instant startOfIstDay(LocalDate day) {
		return day.atStartOfDay(IST).toInstant();
	}

	public static int dayCount(LocalDate day) {
		return day.isLeapYear() ? 366 : 365;
	}

	public static BigDecimal round8(BigDecimal value) {
		return value.setScale(8, RoundingMode.HALF_UP);
	}

	public static BigDecimal round2(BigDecimal value) {
		return value.setScale(2, RoundingMode.HALF_UP);
	}

	// A balance the interest accrues from: verified, or one read by the assistant or accepted by the owner (those wait in Data quality and count until rejected).
	public static boolean isBase(Balance balance) {
		return "verified".equals(balance.status()) || ("reported".equals(balance.status()) && ("agent".equals(balance.enteredBy()) || "accept".equals(balance.enteredBy())));
	}

	public static Rate rateFor(List<Rate> rates, LocalDate day) {
		return rates.stream().filter(r -> !r.from().isAfter(day) && (r.to() == null || !r.to().isBefore(day))).max(Comparator.comparing(Rate::from)).orElse(null);
	}

	// The credit periods [start, end] (end = the day the interest is paid) from `anchor`, every `months` months, that have ended by `through`.
	public static List<Period> creditPeriods(LocalDate anchor, int months, LocalDate through) {
		List<Period> out = new ArrayList<>();
		if (anchor == null || months <= 0) {
			return out;
		}
		LocalDate start = anchor;
		for (int i = 0; i < 600; i++) {
			LocalDate next = anchor.plusMonths((long) (i + 1) * months);
			LocalDate end = next.minusDays(1);
			if (end.isAfter(through)) {
				break;
			}
			out.add(new Period(start, end));
			start = next;
		}
		return out;
	}

	// The period that holds `day` (the open one); null before the anchor.
	public static Period periodHolding(LocalDate anchor, int months, LocalDate day) {
		if (anchor == null || months <= 0 || day.isBefore(anchor)) {
			return null;
		}
		int i = 0;
		while (!anchor.plusMonths((long) (i + 1) * months).isAfter(day) && i < 600) {
			i++;
		}
		return new Period(anchor.plusMonths((long) i * months), anchor.plusMonths((long) (i + 1) * months).minusDays(1));
	}

	private static long monthsBetween(LocalDate a, LocalDate b) {
		return (b.getYear() - a.getYear()) * 12L + b.getMonthValue() - a.getMonthValue() - (b.getDayOfMonth() < a.getDayOfMonth() ? 1 : 0);
	}

	// A cumulative deposit compounds every period from its booking date; any other payout keeps the principal.
	public static BigDecimal fdPrincipal(Terms terms, LocalDate day, BigDecimal rate) {
		Integer n = PERIOD_MONTHS.get(terms.compounding());
		if (!PAYOUT_CUMULATIVE.equals(terms.payout()) || n == null) {
			return terms.principal();
		}
		long periods = Math.max(Math.floorDiv(monthsBetween(terms.bookedOn(), day), n), 0);
		BigDecimal growth = BigDecimal.ONE.add(rate.multiply(BigDecimal.valueOf(n)).divide(BigDecimal.valueOf(12), 20, RoundingMode.HALF_UP));
		return round2(terms.principal().multiply(growth.pow((int) periods)));
	}

	// The newest base balance before the end of `day`, no older than maxAgeDays before it. Returns {principal, asOf} or {problem}.
	private static Object[] savingsPrincipal(List<Balance> balances, LocalDate day, int maxAgeDays, Map<LocalDate, BigDecimal> moves, List<Late> late) {
		Instant end = startOfIstDay(day).plus(1, ChronoUnit.DAYS);
		Instant oldest = startOfIstDay(day).minus(maxAgeDays, ChronoUnit.DAYS);
		Balance base = balances.stream().filter(b -> isBase(b) && b.asOf().isBefore(end)).max(Comparator.comparing(Balance::asOf)).orElse(null);
		if (base == null) {
			return new Object[] { null, null, "no verified balance", null };
		}
		if (base.asOf().isBefore(oldest)) {
			return new Object[] { null, null, "stale balance", null };
		}
		// the closing balance of the day: the saved balance plus what moved after it (later days, and its own day when created after it), through this day
		LocalDate baseDay = istDay(base.asOf());
		BigDecimal moved = BigDecimal.ZERO;
		for (Map.Entry<LocalDate, BigDecimal> e : moves.entrySet()) {
			if (e.getKey().isAfter(baseDay) && !e.getKey().isAfter(day)) {
				moved = moved.add(e.getValue());
			}
		}
		for (Late t : late) {
			if (t.day().equals(baseDay) && t.createdAt().isAfter(base.asOf())) {
				moved = moved.add(t.amount());
			}
		}
		return new Object[] { base.balance().add(moved), base.asOf(), null, moved };
	}

	// Daily-credited products: the balance after day `through` = the latest base balance + the interest credited each day from its IST date through `through`.
	public static Estimate estimatedBalance(List<Balance> balances, Map<LocalDate, BigDecimal> dayTotals, LocalDate through) {
		Balance base = balances.stream().filter(InterestEngine::isBase).max(Comparator.comparing(Balance::asOf)).orElse(null);
		if (base == null || !base.asOf().isBefore(endOfIstDay(through))) {
			return null;
		}
		LocalDate from = istDay(base.asOf());
		List<Map.Entry<LocalDate, BigDecimal>> days = new TreeMap<>(dayTotals).entrySet().stream().filter(e -> !e.getKey().isBefore(from) && !e.getKey().isAfter(through)).toList();
		if (days.isEmpty()) {
			return null;
		}
		BigDecimal credited = round2(days.stream().map(e -> round2(e.getValue())).reduce(BigDecimal.ZERO, BigDecimal::add));
		String note = "estimated: verified Rs " + base.balance().stripTrailingZeros().toPlainString() + " at " + base.asOf() + " + interest Rs " + credited.toPlainString() + " for "
				+ days.get(0).getKey() + "..." + days.get(days.size() - 1).getKey();
		return new Estimate(round2(base.balance().add(credited)), endOfIstDay(through), credited, note);
	}

	private static BigDecimal sum(Map<LocalDate, BigDecimal> totals, LocalDate fromInclusive, LocalDate toInclusive) {
		BigDecimal total = BigDecimal.ZERO;
		for (Map.Entry<LocalDate, BigDecimal> e : totals.entrySet()) {
			if (!e.getKey().isBefore(fromInclusive) && !e.getKey().isAfter(toInclusive)) {
				total = total.add(e.getValue());
			}
		}
		return total;
	}

	// Which days one source accrues, and the rows to write or the reason a day is skipped.
	// dailyCredit: the bank pays each day's interest in, so a day's principal also holds the interest credited since the balance (compounding as at the bank).
	// credit: paid at the end of each period, so from the day after it is paid the principal also holds it.
	public static Plan plan(Input in) {
		Credit periodic = in.credit() != null && in.credit().months() > 0 && in.credit().anchor() != null ? in.credit() : null;
		boolean fd = KIND_FD.equals(in.kind());
		TreeMap<LocalDate, List<Entry>> byDay = new TreeMap<>();
		TreeMap<LocalDate, BigDecimal> dayTotals = new TreeMap<>();
		for (Entry entry : in.ledger()) {
			byDay.computeIfAbsent(entry.date(), d -> new ArrayList<>()).add(entry);
			dayTotals.merge(entry.date(), entry.amount(), BigDecimal::add);
		}
		LocalDate last = byDay.isEmpty() ? null : byDay.lastKey();
		List<Row> rows = new ArrayList<>();
		List<Skip> skipped = new ArrayList<>();
		LocalDate through = in.through();

		if (fd && (in.terms() == null || in.terms().principal() == null || in.terms().principal().signum() == 0 || in.terms().bookedOn() == null || in.terms().maturityOn() == null
				|| in.terms().payout() == null)) {
			return new Plan("pending_terms", rows, skipped, last, 0, new TreeMap<>(), new TreeMap<>());
		}
		LocalDate from;
		if (fd) {
			from = last != null ? last.plusDays(1) : in.terms().bookedOn();
			if (through.minusDays(FD_MAX_DAYS).isAfter(from)) {
				from = through.minusDays(FD_MAX_DAYS);
			}
		} else {
			LocalDate firstBase = in.balances().stream().filter(InterestEngine::isBase).map(b -> istDay(b.asOf())).min(Comparator.naturalOrder()).orElse(null);
			from = last != null ? last.plusDays(1) : firstBase;
			if (from == null) {
				skipped.add(new Skip(through, "no verified balance"));
				return new Plan("stale_balance", rows, skipped, last, 0, new TreeMap<>(), new TreeMap<>());
			}
			if (through.minusDays(MAX_CATCH_UP_DAYS).isAfter(from)) {
				from = through.minusDays(MAX_CATCH_UP_DAYS);
			}
		}
		LocalDate until = fd && in.terms().maturityOn().minusDays(1).isBefore(through) ? in.terms().maturityOn().minusDays(1) : through;
		for (LocalDate d = from; !d.isAfter(until); d = d.plusDays(1)) {
			Computed c = compute(in, periodic, dayTotals, d);
			if (c.problem() != null) {
				skipped.add(new Skip(d, c.problem()));
				continue;
			}
			dayTotals.merge(d, c.interest(), BigDecimal::add);
			rows.add(new Row(d, c.principal(), c.rate().annualRate(), c.dayCount(), c.interest(), "accrual", 1, null, c.rate().id(), c.rate().sourceUrl(), "estimated",
					c.basis() + "; " + c.principal().toPlainString() + " x " + c.rate().annualRate().stripTrailingZeros().toPlainString() + " / " + c.dayCount()));
		}

		// Recent past days whose inputs changed get a correction row (never a bank-confirmed day).
		List<Row> corrections = new ArrayList<>();
		for (Map.Entry<LocalDate, List<Entry>> day : byDay.entrySet()) {
			LocalDate d = day.getKey();
			List<Entry> list = day.getValue();
			if (d.isBefore(through.minusDays(CORRECTION_WINDOW_DAYS)) || d.isAfter(through) || list.stream().anyMatch(e -> "confirmed".equals(e.status()))) {
				continue;
			}
			Computed c = compute(in, periodic, dayTotals, d);
			if (c.problem() != null) {
				continue;
			}
			BigDecimal effective = round8(list.stream().map(Entry::amount).reduce(BigDecimal.ZERO, BigDecimal::add));
			BigDecimal delta = round8(c.interest().subtract(effective));
			if (delta.signum() == 0) {
				continue;
			}
			Entry latest = list.stream().max(Comparator.comparingInt(Entry::revision)).orElseThrow();
			corrections.add(new Row(d, c.principal(), c.rate().annualRate(), c.dayCount(), delta, "correction", latest.revision() + 1, latest.id(), c.rate().id(), c.rate().sourceUrl(), "corrected",
					"correction: was " + effective.toPlainString() + ", now " + c.interest().toPlainString() + " (" + c.basis() + "; " + c.principal().toPlainString() + " x "
							+ c.rate().annualRate().stripTrailingZeros().toPlainString() + " / " + c.dayCount() + ")"));
		}
		rows.addAll(corrections);
		for (Row correction : corrections) {
			dayTotals.merge(correction.date(), correction.amount(), BigDecimal::add);
		}
		String status = !rows.isEmpty() ? "calculated" : skipped.stream().anyMatch(s -> "no rate".equals(s.reason())) ? "no_rate" : !skipped.isEmpty() ? "stale_balance" : "up_to_date";
		return new Plan(status, rows, skipped, last, corrections.size(), dayTotals, creditsThrough(in, periodic, dayTotals, through));
	}

	// Interest paid at the end of each closed period up to `upTo`, from the days accrued so far: end day -> amount.
	private static TreeMap<LocalDate, BigDecimal> creditsThrough(Input in, Credit periodic, Map<LocalDate, BigDecimal> dayTotals, LocalDate upTo) {
		TreeMap<LocalDate, BigDecimal> out = new TreeMap<>();
		if (periodic == null) {
			return out;
		}
		LocalDate endsOn = periodic.endsOn();
		LocalDate stop = endsOn != null && endsOn.isBefore(upTo) ? endsOn : upTo;
		List<Period> periods = creditPeriods(periodic.anchor(), periodic.months(), stop);
		if (endsOn != null && !endsOn.isAfter(upTo)) {
			LocalDate start = periods.isEmpty() ? periodic.anchor() : periods.get(periods.size() - 1).end().plusDays(1);
			if (!start.isAfter(endsOn)) {
				periods.add(new Period(start, endsOn));
			}
		}
		for (Period p : periods) {
			BigDecimal amount = round2(sum(dayTotals, p.start(), p.end()));
			if (amount.signum() > 0) {
				out.put(p.end(), amount);
			}
		}
		return out;
	}

	private static Computed compute(Input in, Credit periodic, Map<LocalDate, BigDecimal> dayTotals, LocalDate day) {
		Rate rate = rateFor(in.rates(), day);
		if (rate == null) {
			return new Computed("no rate", null, null, 0, null, null);
		}
		BigDecimal principal;
		String basis;
		if (KIND_FD.equals(in.kind())) {
			// The latest recorded balance of the deposit, from its booking date, is the amount that earns: a lower balance earns less and a zero balance earns nothing.
			// A deposit with no recorded balance uses the principal of its terms.
			Balance latest = in.balances().stream().filter(b -> isBase(b) && !istDay(b.asOf()).isAfter(day) && !istDay(b.asOf()).isBefore(in.terms().bookedOn()))
					.max(Comparator.comparing(Balance::asOf)).orElse(null);
			if (latest != null) {
				if (latest.balance().signum() <= 0) {
					return new Computed(FD_EMPTY, null, null, 0, null, null);
				}
				Terms held = new Terms(latest.balance(), istDay(latest.asOf()), in.terms().maturityOn(), in.terms().payout(), in.terms().compounding());
				principal = fdPrincipal(held, day, rate.annualRate());
				basis = "FD " + in.terms().payout() + (in.terms().compounding() != null ? "/" + in.terms().compounding() : "") + " latest balance as of " + latest.asOf();
			} else {
				principal = fdPrincipal(in.terms(), day, rate.annualRate());
				basis = "FD " + in.terms().payout() + (in.terms().compounding() != null ? "/" + in.terms().compounding() : "") + " principal from terms";
			}
		} else {
			Object[] p = savingsPrincipal(in.balances(), day, in.maxAgeDays(), in.moves(), in.late());
			if (p[2] != null) {
				return new Computed((String) p[2], null, null, 0, null, null);
			}
			principal = (BigDecimal) p[0];
			Instant asOf = (Instant) p[1];
			basis = "verified balance as of " + asOf + (((BigDecimal) p[3]).signum() != 0 ? " + Rs " + ((BigDecimal) p[3]).toPlainString() + " of transactions since" : "");
			LocalDate from = istDay(asOf);
			if (in.dailyCredit()) {
				BigDecimal credited = BigDecimal.ZERO;
				for (Map.Entry<LocalDate, BigDecimal> e : dayTotals.entrySet()) {
					if (!e.getKey().isBefore(from) && e.getKey().isBefore(day)) {
						credited = credited.add(round2(e.getValue()));
					}
				}
				credited = round2(credited);
				if (credited.signum() != 0) {
					principal = round2(principal.add(credited));
					basis += " + Rs " + credited.toPlainString() + " interest credited since";
				}
			} else if (periodic != null) {
				BigDecimal credited = BigDecimal.ZERO;
				for (Map.Entry<LocalDate, BigDecimal> e : creditsThrough(in, periodic, dayTotals, day.minusDays(1)).entrySet()) {
					if (!e.getKey().isBefore(from)) {
						credited = credited.add(e.getValue());
					}
				}
				credited = round2(credited);
				if (credited.signum() != 0) {
					principal = round2(principal.add(credited));
					basis += " + Rs " + credited.toPlainString() + " interest paid since";
				}
			}
			// A balance that works out below zero means a transaction is missing or wrongly recorded, not that the bank owes less than nothing: the day is skipped (nothing written, nothing
			// corrected), so one such day never stops the account's other days or its entries.
			if (principal.signum() < 0) {
				return new Computed(BELOW_ZERO, null, null, 0, null, null);
			}
		}
		int dc = dayCount(day);
		BigDecimal interest = principal.multiply(rate.annualRate()).divide(BigDecimal.valueOf(dc), 8, RoundingMode.HALF_UP);
		return new Computed(null, principal, rate, dc, interest, basis);
	}
}
