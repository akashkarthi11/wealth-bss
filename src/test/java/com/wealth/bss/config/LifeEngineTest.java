package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.wealth.bss.config.LifeEngine.Bucket;
import com.wealth.bss.config.LifeEngine.Names;
import com.wealth.bss.config.LifeEngine.Placed;
import com.wealth.bss.config.LifeEngine.Row;
import com.wealth.common.model.dto.life.LifeFindingDto;
import com.wealth.common.model.dto.life.LifeGroupDto;
import com.wealth.common.model.dto.life.LifeViewDto;

class LifeEngineTest {

	private static final LocalDate TODAY = LocalDate.of(2026, 12, 9);
	private static final Names NAMES = new Names(List.of("Karthi"), description -> description.toLowerCase().contains("lavanya"));

	private static Row row(String kind, String category, String description, String amount, LocalDate day, String source) {
		return new Row(kind, category, description, new BigDecimal(amount), day, null, source, false);
	}

	private static Placed place(String kind, String category, String description) {
		return LifeEngine.place(row(kind, category, description, "100", TODAY, ""), NAMES, Map.of());
	}

	private static LifeGroupDto group(LifeViewDto view, String key) {
		return view.getGroups().stream().filter(item -> key.equals(item.getKey())).findFirst().orElse(null);
	}

	private static LifeFindingDto finding(LifeViewDto view, String kind) {
		return view.getFindings().stream().filter(item -> kind.equals(item.getKind())).findFirst().orElse(null);
	}

	@Test
	void theOwnersCategoryIsReadBeforeThePayeeAndASourceLabelIsNoCategory() {
		assertEquals(new Placed(Bucket.SPEND, "food"), place("expense", "Food & dining", "Zepto"));
		assertEquals(new Placed(Bucket.SPEND, "groceries"), place("expense", "Bank SMS", "Zepto"));
		assertEquals(new Placed(Bucket.SPEND, "food"), place("expense", "Bank statement", "SwiggyBENGALURU"));
		assertEquals(new Placed(Bucket.SPEND, "groceries"), place("expense", "Groceries", "Habib Co — UPI payment; Slice RuPay credit card ••6136"));
		assertEquals(new Placed(Bucket.SPEND, "work"), place("expense", "Bank statement", "A Awfis"));
		assertEquals(new Placed(Bucket.SPEND, "fuel"), place("expense", "Sri motors", "Sri motors · UPI · Slice statement"));
		assertEquals(new Placed(Bucket.SPEND, "other"), place("expense", "Bank SMS", "LAVI ENTERPRISES"));
		assertEquals(new Placed(Bucket.SPEND, "other"), place("expense", "Bank statement", "C Cholamandalam …"));
		assertEquals(new Placed(Bucket.SPEND, "other"), place("expense", "Bank SMS", "Paid by Google Pay to Ramesh store"));
	}

	@Test
	void investingCardPaymentsAndOwnTransfersAreNotSpending() {
		assertEquals(Bucket.INVEST, place("expense", "Bank SMS", "ANGEL ONE SECURITIES").bucket());
		assertEquals(Bucket.INVEST, place("expense", "Bank statement", "P Paytm gold").bucket());
		assertEquals(Bucket.INVEST, place("investment", "Investment", "anything").bucket());
		assertEquals(Bucket.DEBT, place("expense", "Bank statement", "UPI to CRED Club").bucket());
		assertEquals(Bucket.DEBT, place("liability", "Credit card repayment", "Slice bill").bucket());
		assertEquals(Bucket.SKIP, place("liability", "Credit card outstanding", "Statement total").bucket());
		assertEquals(Bucket.OWN, place("expense", "Self transfer", "KARTHIKEYAN S").bucket());
		assertEquals(Bucket.OWN, place("expense", "Bank alert", "VPA ******8831@ptyes (Mr KARTHIKEYAN SUBRAMANIAN)").bucket());
		assertEquals(Bucket.OWN, place("income", "Bank SMS", "KARTHIKEYAN SUBRAMANIAN").bucket());
		assertEquals(Bucket.INCOME, place("income", "Salary", "Salary credited").bucket());
		assertEquals(Bucket.SKIP, place("income", "Bank statement", "BPPY CC PAYMENT DP016271180602 (Ref# ST262)").bucket());
		assertEquals(Bucket.SKIP, place("transfer", "Transfer", "to savings").bucket());
	}

	@Test
	void aPersonIsKnownByThePeoplePageATitleOrAnInitial() {
		assertEquals(new Placed(Bucket.SPEND, "people"), place("expense", "Bank SMS", "SUBRAMANIAN P"));
		assertEquals(new Placed(Bucket.SPEND, "people"), place("expense", "Bank statement", "UPI to MAGESH  S"));
		assertEquals(new Placed(Bucket.SPEND, "people"), place("expense", "Bank SMS", "Mr V ELAVARASAN"));
		assertEquals(new Placed(Bucket.SPEND, "people"), place("expense", "Bank alert", "LAVANYA"));
		assertEquals(new Placed(Bucket.SPEND, "people"), place("expense", "P chandra mouli", "P chandra mouli · UPI · Slice statement"));
		assertEquals(new Placed(Bucket.SPEND, "other"), place("expense", "Kishan kumar", "Kishan kumar · UPI · Slice statement"));
	}

	@Test
	void aPayeeTheOwnerGroupedOnceNamesThatGroupForItsOtherRows() {
		List<Row> rows = List.of(row("expense", "Rent", "Rent paid to Janesh (UPI)", "8142", TODAY.minusDays(25), ""), row("expense", "Bank SMS", "Janesh", "7848", TODAY.minusDays(1), "sms"),
				row("expense", "Shopping", "Habib stores", "500", TODAY.minusDays(3), ""), row("expense", "Groceries", "Habib stores", "700", TODAY.minusDays(4), ""));
		Map<String, String> learned = LifeEngine.learn(rows);
		assertEquals("rent", learned.get("janesh"));
		assertEquals("", learned.get("habib"));
		assertEquals(new Placed(Bucket.SPEND, "rent"), LifeEngine.place(rows.get(1), NAMES, learned));
		assertEquals(new Placed(Bucket.SPEND, "other"), LifeEngine.place(row("expense", "Bank SMS", "Habib co", "100", TODAY, "sms"), NAMES, learned));
	}

	@Test
	void theSamePaymentToldByTwoSourcesIsCountedOnce() {
		LocalDate day = TODAY.minusDays(2);
		List<Row> rows = new ArrayList<>();
		rows.add(row("expense", "Bank SMS", "Janesh", "8142", day, "sms"));
		rows.add(row("expense", "Rent", "Rent paid to Janesh (UPI)", "8142", day, ""));
		rows.add(row("expense", "Bank alert", "Swiggy", "300", day, "gmail"));
		rows.add(row("expense", "Bank alert", "Swiggy", "300", day, "gmail"));
		rows.add(row("expense", "Bank SMS", "Swiggy", "300", day, "sms"));
		rows.add(row("expense", "Bank SMS", "Tea", "20", day, "sms"));
		rows.add(row("expense", "Bank SMS", "Tea", "20", day, "sms"));
		rows.add(new Row("expense", "Bank SMS", "Shop", new BigDecimal("75"), day, "account-1", "sms", false));
		rows.add(new Row("expense", "Bank alert", "Shop", new BigDecimal("75"), day, "account-2", "gmail", false));
		rows.add(row("income", "Bank SMS", "Refund", "8142", day, "sms"));
		assertArrayEquals(new boolean[] { true, false, false, false, true, false, false, false, false, false }, LifeEngine.copies(rows));
	}

	@Test
	void theLast30DaysAreSetAgainstTheUsual30DaysBefore() {
		List<Row> rows = new ArrayList<>();
		for (int window = 0; window < 4; window++) {
			LocalDate day = TODAY.minusDays(window * 30L + 5);
			rows.add(row("income", "Salary", "Salary credited", "50000", day, ""));
			rows.add(row("expense", "Bank statement", "SwiggyBENGALURU", window == 0 ? "6000" : "3000", day, "stmt"));
			rows.add(row("expense", "Rent", "Rent", "10000", day, ""));
		}
		rows.add(row("expense", "Bank SMS", "KARTHIKEYAN SUBRAMANIAN", "40000", TODAY.minusDays(3), "sms"));
		rows.add(row("expense", "Bank SMS", "ANGEL ONE SECURITIES", "5000", TODAY.minusDays(3), "sms"));
		rows.add(row("expense", "Bank SMS", "SUBRAMANIAN P", "2000", TODAY.minusDays(120), "sms"));
		LifeViewDto view = LifeEngine.figures(rows, TODAY, NAMES);
		assertEquals(121, view.getHistoryDays());
		assertEquals("2026-11-10", view.getFromDay());
		assertEquals(new BigDecimal("50000.00"), view.getIncome30());
		assertEquals(new BigDecimal("16000.00"), view.getSpending30());
		assertEquals(new BigDecimal("5000.00"), view.getInvested30());
		assertEquals(new BigDecimal("13000.00"), view.getUsualSpending());
		assertEquals(new BigDecimal("50000.00"), view.getUsualIncome());
		assertEquals(90, view.getRateDays());
		assertEquals(new BigDecimal("14000.00"), view.getSpendingPerMonth());
		assertEquals(new BigDecimal("72.0"), view.getSavingsRate());
		assertEquals(1, view.getOwnTransfers());
		assertEquals(new BigDecimal("40000.00"), view.getOwnTransfersAmount());
		LifeGroupDto food = group(view, "food");
		assertEquals(new BigDecimal("6000.00"), food.getLast30());
		assertEquals(new BigDecimal("3000.00"), food.getUsual());
		assertEquals(new BigDecimal("37.5"), food.getShare());
		assertTrue(food.isHigh());
		assertEquals(List.of("SwiggyBENGALURU ₹6,000"), food.getTop());
		assertFalse(group(view, "rent").isHigh());
		assertEquals("rent", view.getGroups().get(0).getKey());
		assertEquals(6, view.getMonths().size());
		assertEquals("2026-12", view.getMonths().get(5).getMonth());
		assertTrue(view.getMonths().get(5).isPartial());
		assertEquals(new BigDecimal("16000.00"), view.getMonths().get(5).getSpending());
		assertEquals(new BigDecimal("5000.00"), view.getMonths().get(5).getInvested());
	}

	@Test
	void theSaveTargetIs20PercentOfIncomeAndTheBankGapComesFirst() {
		List<Row> rows = new ArrayList<>();
		for (int window = 0; window < 4; window++) {
			LocalDate day = TODAY.minusDays(window * 30L + 5);
			rows.add(row("income", "Salary", "Salary credited", "50000", day, ""));
			rows.add(row("expense", "Rent", "Rent", "30000", day, ""));
		}
		LifeViewDto view = LifeEngine.figures(rows, TODAY, NAMES);
		view.setCash(new BigDecimal("30000"));
		LifeEngine.conclude(view);
		assertEquals(new BigDecimal("10000.00"), view.getKeepGoal());
		assertEquals(new BigDecimal("60000.00"), view.getEmergencyGap());
		assertEquals(new BigDecimal("6"), view.getEmergencyMonths());
		LifeFindingDto target = finding(view, "save_target");
		assertEquals(new BigDecimal("10000.00"), target.getAmount());
		assertTrue(target.getDetail().contains("short of 3 months"));
		view.setCash(new BigDecimal("200000"));
		LifeEngine.conclude(view);
		assertEquals(new BigDecimal("0.00"), view.getEmergencyGap());
		assertTrue(finding(view, "save_target").getDetail().contains("can go into investments"));
	}

	@Test
	void tooLittleHistoryGivesNoUsualAndNoGroupIsCalledHigh() {
		List<Row> rows = List.of(row("expense", "Shopping", "Amazon", "9000", TODAY.minusDays(2), ""), row("expense", "Shopping", "Amazon", "100", TODAY.minusDays(40), ""));
		LifeViewDto view = LifeEngine.figures(rows, TODAY, NAMES);
		assertEquals(41, view.getHistoryDays());
		assertNull(view.getUsualSpending());
		assertNull(group(view, "shopping").getUsual());
		assertFalse(group(view, "shopping").isHigh());
		assertEquals(30, view.getRateDays());
		assertNull(view.getSavingsRate());
	}

	@Test
	void whatMattersIsListedMostPressingFirstAndEveryFindingCarriesItsOwnFigures() {
		List<Row> rows = new ArrayList<>();
		for (int window = 0; window < 4; window++) {
			LocalDate day = TODAY.minusDays(window * 30L + 5);
			rows.add(row("income", "Salary", "Salary credited", "50000", day, ""));
			rows.add(row("expense", "Shopping", "Amazon", window == 0 ? "30000" : "4000", day, ""));
			rows.add(row("expense", "Rent", "Rent", "20000", day, ""));
		}
		LifeViewDto view = LifeEngine.figures(rows, TODAY, NAMES);
		view.setCash(new BigDecimal("12000"));
		view.setCardBilled(new BigDecimal("15000"));
		view.setCardLimit(new BigDecimal("100000"));
		view.setCardUsed(new BigDecimal("45000"));
		view.setNextCardDue("2026-12-15");
		view.setOwedToYou(new BigDecimal("3000"));
		view.setOverduePeople(1);
		LifeEngine.conclude(view);
		assertEquals(new BigDecimal("0.5"), view.getCashMonths());
		LifeFindingDto high = finding(view, "group_high");
		assertEquals("act", high.getLevel());
		assertEquals("Shopping: ₹26,000 above your usual", high.getTitle());
		assertEquals(new BigDecimal("26000.00"), high.getAmount());
		assertEquals("shopping", high.getGroup());
		assertEquals("₹15,000 card bill to pay by 2026-12-15", finding(view, "card_due").getTitle());
		assertTrue(finding(view, "card_due").getDetail().contains("does not cover it"));
		assertEquals("Your cards are 45% used", finding(view, "card_use").getTitle());
		assertEquals("act", finding(view, "cash_low").getLevel());
		assertEquals("act", finding(view, "owed").getLevel());
		assertEquals("watch", finding(view, "wants_share").getLevel());
		assertEquals("good", finding(view, "savings_good").getLevel());
		assertEquals("F1", view.getFindings().get(0).getId());
		assertEquals("card_due", view.getFindings().get(0).getKind());
		assertEquals("group_high", view.getFindings().get(1).getKind());
		List<String> levels = view.getFindings().stream().map(LifeFindingDto::getLevel).toList();
		assertEquals(levels.stream().sorted((a, b) -> rank(a) - rank(b)).toList(), levels);
	}

	private static int rank(String level) {
		return "act".equals(level) ? 0 : "watch".equals(level) ? 1 : 2;
	}

	@Test
	void spendingMoreThanCameInIsSaidInRupeesAMonth() {
		List<Row> rows = new ArrayList<>();
		for (int window = 0; window < 3; window++) {
			LocalDate day = TODAY.minusDays(window * 30L + 5);
			rows.add(row("income", "Salary", "Salary credited", "30000", day, ""));
			rows.add(row("expense", "Rent", "Rent", "36000", day, ""));
		}
		LifeViewDto view = LifeEngine.figures(rows, TODAY, NAMES);
		LifeEngine.conclude(view);
		LifeFindingDto over = finding(view, "overspend");
		assertEquals("act", over.getLevel());
		assertEquals(new BigDecimal("6000.00"), over.getAmount());
		assertTrue(over.getDetail().contains("₹6,000 a month more"));
		assertNull(view.getCashMonths());
		assertNull(finding(view, "cash_low"));
	}

	@Test
	void amountsAreWrittenTheIndianWayAndAPayeeIsShownWithoutTheBanksWording() {
		assertEquals("₹12,34,567", LifeEngine.rupees(new BigDecimal("1234567.4")));
		assertEquals("₹1,23,456", LifeEngine.rupees(new BigDecimal("123456")));
		assertEquals("₹12,346", LifeEngine.rupees(new BigDecimal("12345.6")));
		assertEquals("₹999", LifeEngine.rupees(new BigDecimal("999")));
		assertEquals("₹0", LifeEngine.rupees(null));
		assertEquals("SUBRAMANIAN P", LifeEngine.payee(row("expense", "Bank alert", "VPA ******9833@ptsbi (SUBRAMANIAN P)", "1", TODAY, "")));
		assertEquals("MAGESH S", LifeEngine.payee(row("expense", "Bank statement", "UPI to MAGESH  S", "1", TODAY, "")));
		assertEquals("Zepto", LifeEngine.payee(row("expense", "Zepto", "Zepto · UPI · Slice statement", "1", TODAY, "")));
		assertEquals("Awfis", LifeEngine.payee(row("expense", "Bank statement", "A Awfis", "1", TODAY, "")));
		assertEquals("P chandra mouli", LifeEngine.payee(row("expense", "x", "P chandra mouli · UPI · Slice statement", "1", TODAY, "")));
		assertEquals("Habib Co", LifeEngine.payee(row("expense", "Groceries", "Habib Co — UPI payment; Slice RuPay credit card ••6136", "1", TODAY, "")));
		assertEquals("Cake", LifeEngine.payee(row("income", "Cake", "", "1", TODAY, "")));
	}

	@Test
	void anOwnNameNeedsAFullWordAndAnotherPersonWithTheSameInitialIsNotTheOwner() {
		assertTrue(LifeEngine.named(LifeEngine.words("KARTHIKEYAN S"), "Karthikeyan Subramanian"));
		assertTrue(LifeEngine.named(LifeEngine.words("Mr KARTHIKEYAN SUBRAMANI"), "Karthikeyan Subramanian"));
		assertFalse(LifeEngine.named(LifeEngine.words("SUBRAMANIAN P"), "Karthikeyan Subramanian"));
		assertFalse(LifeEngine.named(LifeEngine.words("K S"), "Karthikeyan Subramanian"));
		assertFalse(LifeEngine.named(LifeEngine.words("anything"), ""));
	}
}
