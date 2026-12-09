package com.wealth.bss.config;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Set;

import com.wealth.common.model.dto.life.LifePlannerAltDto;
import com.wealth.common.model.dto.life.LifePlannerAnswersDto;
import com.wealth.common.model.dto.life.LifePlannerResultDto;

// AI Life planner: what to save a month for a goal, by rule and in today's money. Pure: no AI, no database. Growth is the user's own assumption, never a forecast.
public final class LifePlanner {

	public static final Set<String> GOALS = Set.of("safety", "buy", "home", "edu", "retire", "debt", "custom");
	public static final String ERR_AGE = "Enter an age from 18 to 80.";
	public static final String ERR_INCOME = "Add what comes in each month.";
	public static final String ERR_SPEND = "Enter what goes out each month.";
	public static final String ERR_TARGET = "Enter an amount above zero.";
	public static final String ERR_TIME = "Choose a time from 1 month to 50 years.";
	public static final String ERR_RETIRE = "Stop-working age must be above your age and up to 80.";
	public static final String ERR_GOAL = "Choose a goal.";
	private static final int MAX_MONTHS = 720;
	private static final double CAP_AMOUNT = 1e10;
	private static final double SEARCH_TOP = 1e7;
	private static final double GUIDE_SHARE = 0.2;
	private static final double MIN_MONTHLY = 500;

	private LifePlanner() {
	}

	// Keeps every figure inside a sane range so a wrong or hostile input never reaches the maths.
	public static LifePlannerAnswersDto clean(LifePlannerAnswersDto a) {
		a.setAge(Math.max(0, Math.min(120, a.getAge())));
		a.setRetireAge(Math.max(0, Math.min(120, a.getRetireAge())));
		a.setDependants(Math.max(0, Math.min(2, a.getDependants())));
		a.setIncome(amount(a.getIncome()));
		a.setLowIncome(amount(a.getLowIncome()));
		a.setSpend(amount(a.getSpend()));
		a.setEmi(amount(a.getEmi()));
		a.setBank(amount(a.getBank()));
		a.setInvest(amount(a.getInvest()));
		a.setDebts(amount(a.getDebts()));
		a.setCardLimit(amount(a.getCardLimit()));
		a.setCardUsed(amount(a.getCardUsed()));
		a.setBill(amount(a.getBill()));
		a.setPension(amount(a.getPension()));
		a.setTarget(amount(a.getTarget()));
		a.setHave(amount(a.getHave()));
		a.setRate(Math.max(0, Math.min(60, finite(a.getRate()))));
		a.setGrowth(Math.max(0, Math.min(12, finite(a.getGrowth()))));
		a.setInflation(Math.max(0, Math.min(12, finite(a.getInflation()))));
		a.setMultiple(Math.max(20, Math.min(40, finite(a.getMultiple()) == 0 ? 30 : finite(a.getMultiple()))));
		a.setMonths(Math.max(0, Math.min(MAX_MONTHS, a.getMonths())));
		if (a.getBillDue() != null && a.getBillDue().length() > 20) {
			a.setBillDue(a.getBillDue().substring(0, 20));
		}
		if (a.getMonthly() != null) {
			a.setMonthly(Math.max(0, Math.min(1e8, finite(a.getMonthly()))));
		}
		return a;
	}

	public static String check(LifePlannerAnswersDto a) {
		if (a.getGoal() == null || !GOALS.contains(a.getGoal())) {
			return ERR_GOAL;
		}
		if (a.getAge() < 18 || a.getAge() > 80) {
			return ERR_AGE;
		}
		if (a.getIncome() <= 0) {
			return ERR_INCOME;
		}
		if (a.getTarget() <= 0) {
			return ERR_TARGET;
		}
		if ("retire".equals(a.getGoal())) {
			if (a.getRetireAge() <= a.getAge() || a.getRetireAge() > 80) {
				return ERR_RETIRE;
			}
		} else if (a.getMonths() < 1 || a.getMonths() > MAX_MONTHS) {
			return ERR_TIME;
		}
		return null;
	}

	public static LifePlannerResultDto compute(LifePlannerAnswersDto input, LocalDate today) {
		LifePlannerAnswersDto a = clean(input);
		LifePlannerResultDto r = new LifePlannerResultDto();
		r.setGoal(a.getGoal());
		String error = check(a);
		if (error != null) {
			r.setError(error);
			return r;
		}
		boolean debt = "debt".equals(a.getGoal());
		boolean retire = "retire".equals(a.getGoal());
		int months = retire ? Math.max(1, (a.getRetireAge() - a.getAge()) * 12) : a.getMonths();
		double growth = "safety".equals(a.getGoal()) ? Math.min(a.getGrowth(), 3) : a.getGrowth();
		double real = Math.pow((1 + growth / 100) / (1 + a.getInflation() / 100), 1.0 / 12) - 1;
		int cushion = debt ? 1 : Math.min(12, (a.getDependants() >= 1 ? 9 : 6) + (a.isVaries() ? 3 : 0));
		double gap = "safety".equals(a.getGoal()) || debt || !a.isBankFirst() ? 0 : Math.max(0, cushion * a.getSpend() - a.getBank());
		double left = a.getIncome() - a.getSpend();
		double guide = Math.round(a.getIncome() * GUIDE_SHARE / 100) * 100;
		r.setMonths(months);
		r.setTarget(a.getTarget());
		r.setTargetFuture(a.getTarget() * Math.pow(1 + a.getInflation() / 100, months / 12.0));
		r.setHave(a.getHave());
		r.setLeft(left);
		r.setGuide(guide);
		r.setCushionMonths(cushion);
		r.setCushionAmount(cushion * a.getSpend());
		r.setBankGap(gap);
		r.setRealGrowth((Math.pow((1 + growth / 100) / (1 + a.getInflation() / 100), 1) - 1) * 100);
		r.setGrowthUsed(growth);
		r.setSpendAfterPension(Math.max(0, a.getSpend() - a.getPension()));
		Double need = debt ? debtNeeded(a, months) : needed(a.getTarget(), a.getHave(), gap, real, months);
		r.setNeed(need);
		double monthly = a.getMonthly() != null ? a.getMonthly() : Math.max(MIN_MONTHLY, need != null ? need : guide);
		r.setMonthly(monthly);
		if (gap > 0 && monthly > 0) {
			r.setBankGapMonths((int) Math.ceil(gap / monthly));
		}
		if (debt) {
			double[] run = debtRun(a.getTarget(), a.getRate(), monthly);
			if (run != null) {
				r.setReachMonths((int) run[0]);
				r.setReachOn(on(today, (int) run[0]));
				r.setDebtInterest(run[1]);
			}
		} else {
			Integer reach = simulate(monthly, a.getTarget(), a.getHave(), gap, real);
			if (reach != null) {
				r.setReachMonths(reach);
				r.setReachOn(on(today, reach));
			}
		}
		if (a.isVaries() && need != null && a.getLowIncome() > 0) {
			r.setLowMonthShare(need / a.getLowIncome() * 100);
		}
		checks(a, r, left, cushion);
		boolean soon = retire && months <= 60;
		r.setRetiringSoon(soon);
		if (soon) {
			int lasts = lasts(a.getHave(), r.getSpendAfterPension(), growth, a.getInflation());
			r.setLastsMonths(lasts);
			r.setLastsToAge(a.getRetireAge() + lasts / 12);
		}
		if (retire) {
			for (int age : new int[] { 55, 60, 65 }) {
				if (age > a.getAge()) {
					LifePlannerAltDto alt = new LifePlannerAltDto();
					alt.setAge(age);
					alt.setNeed(needed(a.getTarget(), a.getHave(), gap, real, (age - a.getAge()) * 12));
					r.getAlternatives().add(alt);
				}
			}
		}
		r.setVerdict(verdict(r, soon, need, left, a.getIncome()));
		return r;
	}

	private static String verdict(LifePlannerResultDto r, boolean soon, Double need, double left, double income) {
		if (soon) {
			return r.getLastsToAge() != null && r.getLastsToAge() >= 85 ? "soon_ok" : "soon_short";
		}
		if (left <= 0) {
			return "nospare";
		}
		if (need == null) {
			return "unreachable";
		}
		double share = need / income * 100;
		if (need <= left) {
			return "within_left";
		}
		if (share <= 20) {
			return "within_guide";
		}
		return share <= 50 ? "above_guide" : "over_half";
	}

	private static void checks(LifePlannerAnswersDto a, LifePlannerResultDto r, double left, int cushion) {
		r.setShareSaved(left / a.getIncome() * 100);
		r.setMetShare(r.getShareSaved() >= 20);
		if (a.getSpend() > 0) {
			r.setBankMonths(a.getBank() / a.getSpend());
		}
		r.setMetBank(r.getBankMonths() != null && r.getBankMonths() >= cushion);
		if (a.getCardLimit() > 0) {
			r.setCardUse(a.getCardUsed() / a.getCardLimit() * 100);
		}
		r.setMetCard(r.getCardUse() == null || r.getCardUse() < 30);
		r.setEmiShare(a.getEmi() / a.getIncome() * 100);
		r.setMetEmi(r.getEmiShare() < 40);
	}

	// Months until the goal is reached saving `monthly` a month (today's money, growth after prices, emergency money first), or null if never within 60 years.
	static Integer simulate(double monthly, double target, double have, double gapIn, double real) {
		double gap = gapIn;
		double bal = have;
		if (bal >= target && gap <= 0) {
			return 0;
		}
		for (int n = 1; n <= MAX_MONTHS; n++) {
			bal *= 1 + real;
			double put = monthly;
			if (gap > 0) {
				double filled = Math.min(gap, put);
				gap -= filled;
				put -= filled;
			}
			bal += put;
			if (bal >= target && gap <= 0) {
				return n;
			}
		}
		return null;
	}

	// The smallest monthly amount that reaches the goal within `months`, rounded up to 100, or null when no amount we can work out does.
	static Double needed(double target, double have, double gap, double real, int months) {
		Integer top = simulate(SEARCH_TOP, target, have, gap, real);
		if (top == null || top > months) {
			return null;
		}
		double lo = 0;
		double hi = SEARCH_TOP;
		for (int k = 0; k < 60; k++) {
			double mid = (lo + hi) / 2;
			Integer got = simulate(mid, target, have, gap, real);
			if (got != null && got <= months) {
				hi = mid;
			} else {
				lo = mid;
			}
		}
		return Math.ceil(hi / 100) * 100;
	}

	// {months to clear, interest paid} paying `monthly` on a debt at a yearly rate, or null when the payment does not cover the interest.
	static double[] debtRun(double owed, double yearlyRate, double monthly) {
		double i = yearlyRate / 1200;
		double bal = owed;
		double paid = 0;
		if (monthly <= bal * i) {
			return null;
		}
		int n = 0;
		while (bal > 0 && n < MAX_MONTHS) {
			n++;
			double interest = bal * i;
			paid += interest;
			bal = Math.max(0, bal + interest - monthly);
		}
		return bal > 0 ? null : new double[] { n, paid };
	}

	static Double debtNeeded(LifePlannerAnswersDto a, int months) {
		double lo = a.getTarget() * a.getRate() / 1200;
		double hi = a.getTarget() * 2 + 1;
		for (int k = 0; k < 60; k++) {
			double mid = (lo + hi) / 2;
			double[] run = debtRun(a.getTarget(), a.getRate(), mid);
			if (run != null && run[0] <= months) {
				hi = mid;
			} else {
				lo = mid;
			}
		}
		double[] check = debtRun(a.getTarget(), a.getRate(), Math.ceil(hi / 100) * 100);
		return check != null && check[0] <= months ? Math.ceil(hi / 100) * 100 : null;
	}

	// Months the money lasts when spending `spendMonth` (today's money); growth is capped three points above prices. 999 when nothing needs paying.
	static int lasts(double have, double spendMonth, double growth, double inflation) {
		if (spendMonth <= 0) {
			return 999;
		}
		double i = Math.pow(1 + Math.min(growth, inflation + 3) / 100, 1.0 / 12) / Math.pow(1 + inflation / 100, 1.0 / 12) - 1;
		double bal = have;
		int n = 0;
		while (bal > 0 && n < 600) {
			n++;
			bal = bal * (1 + i) - spendMonth;
		}
		return n;
	}

	private static String on(LocalDate today, int months) {
		return YearMonth.from(today).plusMonths(months).toString();
	}

	private static double amount(double value) {
		double v = finite(value);
		return Math.max(0, Math.min(CAP_AMOUNT, v));
	}

	private static double finite(double value) {
		return Double.isNaN(value) || Double.isInfinite(value) ? 0 : value;
	}
}
