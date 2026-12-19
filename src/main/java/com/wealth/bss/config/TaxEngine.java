package com.wealth.bss.config;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

// Income tax of one resident individual under one regime, from the rules of the year. Pure: no database, no clock. An estimate, not a filing.
public final class TaxEngine {

	private static final BigDecimal HUNDRED = new BigDecimal("100");
	private static final BigDecimal TEN = BigDecimal.TEN;
	private static final BigDecimal GAINS_SURCHARGE_CAP = new BigDecimal("15");

	// upTo null is the open top band; ratePercent is a percent (5 = 5%).
	public record Slab(BigDecimal upTo, BigDecimal ratePercent) {
	}

	// The rate applies to the whole income once it is above the limit.
	public record Surcharge(BigDecimal above, BigDecimal ratePercent) {
	}

	public record Rules(List<Slab> slabs, BigDecimal standardDeduction, BigDecimal rebateLimit, BigDecimal rebateMax, boolean marginalRelief, BigDecimal cessPercent, List<Surcharge> surcharge,
			BigDecimal stcgEquityPercent, BigDecimal ltcgEquityPercent, BigDecimal ltcgEquityExempt, BigDecimal ltcgOtherPercent) {
	}

	// salary is the gross for the year; exemptions are taken off the salary (HRA, professional tax); deductions are Chapter VI-A and home-loan interest, already capped.
	public record Input(BigDecimal salary, BigDecimal exemptions, BigDecimal otherIncome, BigDecimal deductions, BigDecimal stcgEquity, BigDecimal ltcgEquity, BigDecimal stcgOther, BigDecimal ltcgOther) {
	}

	public record Result(BigDecimal grossIncome, BigDecimal standardDeduction, BigDecimal exemptions, BigDecimal deductions, BigDecimal taxableIncome, BigDecimal slabTax, BigDecimal rebate,
			BigDecimal gainsTax, BigDecimal surcharge, BigDecimal cess, BigDecimal totalTax) {
	}

	private TaxEngine() {
	}

	public static Result compute(Rules rules, Input in) {
		BigDecimal salary = nz(in.salary());
		BigDecimal standard = salary.min(rules.standardDeduction());
		BigDecimal exemptions = nz(in.exemptions()).min(salary.subtract(standard).max(BigDecimal.ZERO));
		BigDecimal salaryNet = salary.subtract(standard).subtract(exemptions);
		BigDecimal gross = salary.add(nz(in.otherIncome())).add(nz(in.stcgOther())).add(nz(in.stcgEquity())).add(nz(in.ltcgEquity())).add(nz(in.ltcgOther()));
		BigDecimal beforeDeductions = salaryNet.add(nz(in.otherIncome())).add(nz(in.stcgOther()));
		BigDecimal deductions = nz(in.deductions()).min(beforeDeductions);
		BigDecimal ordinary = beforeDeductions.subtract(deductions);

		BigDecimal stcgEquity = nz(in.stcgEquity());
		BigDecimal ltcgEquity = nz(in.ltcgEquity()).subtract(rules.ltcgEquityExempt()).max(BigDecimal.ZERO);
		BigDecimal ltcgOther = nz(in.ltcgOther());
		// Unused basic exemption is set against the gains taxed at a special rate.
		BigDecimal gap = basicExemption(rules).subtract(ordinary).max(BigDecimal.ZERO);
		BigDecimal used = gap.min(stcgEquity);
		stcgEquity = stcgEquity.subtract(used);
		gap = gap.subtract(used);
		used = gap.min(ltcgEquity);
		ltcgEquity = ltcgEquity.subtract(used);
		gap = gap.subtract(used);
		ltcgOther = ltcgOther.subtract(gap.min(ltcgOther));

		BigDecimal gains = stcgEquity.add(ltcgEquity).add(ltcgOther);
		BigDecimal total = ordinary.add(gains);
		BigDecimal slabTax = slabTax(rules.slabs(), ordinary);
		BigDecimal rebate = BigDecimal.ZERO;
		if (total.compareTo(rules.rebateLimit()) <= 0) {
			rebate = slabTax.min(rules.rebateMax());
		} else if (rules.marginalRelief() && ordinary.compareTo(rules.rebateLimit()) > 0) {
			// Just above the limit the tax is held to the income above it.
			rebate = slabTax.subtract(slabTax.min(ordinary.subtract(rules.rebateLimit()))).max(BigDecimal.ZERO);
		}
		BigDecimal incomeTax = slabTax.subtract(rebate);
		BigDecimal gainsTax = percent(stcgEquity, rules.stcgEquityPercent()).add(percent(ltcgEquity, rules.ltcgEquityPercent())).add(percent(ltcgOther, rules.ltcgOtherPercent()));

		BigDecimal rate = surchargeRate(rules.surcharge(), total);
		BigDecimal surcharge = percent(incomeTax, rate).add(percent(gainsTax, rate.min(GAINS_SURCHARGE_CAP)));
		BigDecimal cess = percent(incomeTax.add(gainsTax).add(surcharge), rules.cessPercent());
		BigDecimal totalTax = nearestTen(incomeTax.add(gainsTax).add(surcharge).add(cess));
		return new Result(money(gross), money(standard), money(exemptions), money(deductions), money(total), money(slabTax), money(rebate), money(gainsTax), money(surcharge), money(cess), totalTax);
	}

	// The first band that is taxed at nothing.
	private static BigDecimal basicExemption(Rules rules) {
		Slab first = rules.slabs().get(0);
		return first.ratePercent().signum() == 0 && first.upTo() != null ? first.upTo() : BigDecimal.ZERO;
	}

	static BigDecimal slabTax(List<Slab> slabs, BigDecimal income) {
		BigDecimal tax = BigDecimal.ZERO;
		BigDecimal from = BigDecimal.ZERO;
		for (Slab slab : slabs) {
			BigDecimal top = slab.upTo() == null ? income : slab.upTo().min(income);
			if (top.compareTo(from) > 0) {
				tax = tax.add(percent(top.subtract(from), slab.ratePercent()));
			}
			if (slab.upTo() == null || income.compareTo(slab.upTo()) <= 0) {
				break;
			}
			from = slab.upTo();
		}
		return tax;
	}

	private static BigDecimal surchargeRate(List<Surcharge> steps, BigDecimal income) {
		BigDecimal rate = BigDecimal.ZERO;
		for (Surcharge step : steps) {
			if (income.compareTo(step.above()) > 0) {
				rate = step.ratePercent();
			}
		}
		return rate;
	}

	private static BigDecimal percent(BigDecimal amount, BigDecimal ratePercent) {
		return amount.multiply(ratePercent).divide(HUNDRED, 4, RoundingMode.HALF_UP);
	}

	// Tax is rounded to the nearest ten rupees (section 288B).
	private static BigDecimal nearestTen(BigDecimal amount) {
		return amount.divide(TEN, 0, RoundingMode.HALF_UP).multiply(TEN).setScale(2);
	}

	private static BigDecimal money(BigDecimal amount) {
		return amount.setScale(2, RoundingMode.HALF_UP);
	}

	private static BigDecimal nz(BigDecimal value) {
		return value == null ? BigDecimal.ZERO : value;
	}
}
