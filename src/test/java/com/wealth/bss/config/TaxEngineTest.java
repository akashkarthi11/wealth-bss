package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

class TaxEngineTest {

	private static BigDecimal n(String value) {
		return new BigDecimal(value);
	}

	private static TaxEngine.Slab slab(String upTo, String rate) {
		return new TaxEngine.Slab(upTo == null ? null : n(upTo), n(rate));
	}

	private static final TaxEngine.Rules NEW = new TaxEngine.Rules(
			List.of(slab("400000", "0"), slab("800000", "5"), slab("1200000", "10"), slab("1600000", "15"), slab("2000000", "20"), slab("2400000", "25"), slab(null, "30")), n("75000"), n("1200000"),
			n("60000"), true, n("4"), List.of(new TaxEngine.Surcharge(n("5000000"), n("10")), new TaxEngine.Surcharge(n("10000000"), n("15")), new TaxEngine.Surcharge(n("20000000"), n("25"))), n("20"), n("12.5"),
			n("125000"), n("12.5"));

	private static final TaxEngine.Rules OLD = new TaxEngine.Rules(List.of(slab("250000", "0"), slab("500000", "5"), slab("1000000", "20"), slab(null, "30")), n("50000"), n("500000"), n("12500"),
			false, n("4"), List.of(new TaxEngine.Surcharge(n("5000000"), n("10"))), n("20"), n("12.5"), n("125000"), n("12.5"));

	private static TaxEngine.Input salary(String gross) {
		return new TaxEngine.Input(n(gross), null, null, null, null, null, null, null);
	}

	@Test
	void newRegimeUpToTwelveLakhTaxableIsNil() {
		// 12,75,000 gross less the 75,000 standard deduction = 12,00,000
		assertEquals(0, n("0").compareTo(TaxEngine.compute(NEW, salary("1275000")).totalTax()));
	}

	@Test
	void newRegimeJustAboveTheLimitPaysOnlyTheExcess() {
		// taxable 12,10,000: slab tax 61,500 held to 10,000; 4% cess 400
		TaxEngine.Result result = TaxEngine.compute(NEW, salary("1285000"));
		assertEquals(0, n("10000").compareTo(result.slabTax().subtract(result.rebate())));
		assertEquals(0, n("10400").compareTo(result.totalTax()));
	}

	@Test
	void newRegimeFifteenLakhTaxable() {
		// 15,75,000 gross: taxable 15,00,000: 20,000 + 40,000 + 45,000 = 1,05,000; cess 4,200
		TaxEngine.Result result = TaxEngine.compute(NEW, salary("1575000"));
		assertEquals(0, n("105000").compareTo(result.slabTax()));
		assertEquals(0, n("4200").compareTo(result.cess()));
		assertEquals(0, n("109200").compareTo(result.totalTax()));
	}

	@Test
	void oldRegimeUsesDeductionsAndTheSmallRebate() {
		// 6,00,000 gross - 50,000 standard - 1,50,000 deductions = 4,00,000: slab tax 7,500, all rebated
		TaxEngine.Input in = new TaxEngine.Input(n("600000"), null, null, n("150000"), null, null, null, null);
		TaxEngine.Result result = TaxEngine.compute(OLD, in);
		assertEquals(0, n("400000").compareTo(result.taxableIncome()));
		assertEquals(0, n("0").compareTo(result.totalTax()));
	}

	@Test
	void oldRegimeAboveTheRebateLimit() {
		// 12,50,000 gross - 50,000 = 12,00,000: 12,500 + 1,00,000 + 60,000 = 1,72,500; cess 6,900
		TaxEngine.Result result = TaxEngine.compute(OLD, salary("1250000"));
		assertEquals(0, n("172500").compareTo(result.slabTax()));
		assertEquals(0, n("179400").compareTo(result.totalTax()));
	}

	@Test
	void equityGainsPayTheirOwnRateAfterTheExemption() {
		// salary taxable 8,00,000 (8,75,000 gross) -> 20,000 slab, rebated while total <= 12 lakh would not cover gains; LTCG 3,25,000 - 1,25,000 = 2,00,000 at 12.5% = 25,000
		TaxEngine.Input in = new TaxEngine.Input(n("875000"), null, null, null, null, n("325000"), null, null);
		TaxEngine.Result result = TaxEngine.compute(NEW, in);
		assertEquals(0, n("25000").compareTo(result.gainsTax()));
		assertEquals(0, n("0").compareTo(result.slabTax().subtract(result.rebate())));
		assertEquals(0, n("26000").compareTo(result.totalTax()));
	}

	@Test
	void unusedBasicExemptionShieldsGains() {
		// no salary, short-term equity gain 3,00,000 under the 4,00,000 basic exemption: nothing to pay
		TaxEngine.Input in = new TaxEngine.Input(null, null, null, null, n("300000"), null, null, null);
		assertEquals(0, n("0").compareTo(TaxEngine.compute(NEW, in).totalTax()));
	}

	@Test
	void surchargeAboveFiftyLakh() {
		// salary taxable 60,00,000 under the new regime: slab tax 12,00,000+... checked as 10% on the tax
		TaxEngine.Result result = TaxEngine.compute(NEW, salary("6075000"));
		assertEquals(0, result.slabTax().multiply(new BigDecimal("0.10")).setScale(2).compareTo(result.surcharge()));
	}
}
