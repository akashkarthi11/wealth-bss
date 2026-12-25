package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

// The general SMS reader: the wording below is typical bank SMS wording, written from general knowledge. Real messages from the user's phone may differ; whatever the reader is not sure of goes to review.
class SmsAlertParserTest {

	private static final LocalDate DAY = LocalDate.of(2026, 11, 28);

	private static final String SLICE_DEPOSIT = "Rs. 5,000 received in slice A/c xx3731 on 03-Nov-26 from RAGUNATHAN R via UPI (Ref ID: 630763471738). Avl. Bal. Rs. 49,407.99 - slice";
	private static final String SLICE_REPAYMENT = "Repayment of Rs.20,000 received for the slice credit card. The amount has been credited to your card account - slice";

	@Test
	void aSliceDepositToTheBankAccountIsIncomeAndSure() {
		SmsAlertParser.Alert alert = SmsAlertParser.parse("JD-SLCBNK-T", SLICE_DEPOSIT, DAY);
		assertNotNull(alert);
		assertEquals("slice", alert.bank());
		assertEquals(BankAlertParser.INCOME, alert.kind());
		assertEquals(new BigDecimal("5000"), alert.amount());
		assertEquals("3731", alert.lastDigits());
		assertEquals("2026-11-03", alert.date());
		assertEquals("RAGUNATHAN R", alert.party());
		assertTrue(alert.sure());
	}

	@Test
	void theStatedBalanceIsReadAndIsNeverTakenForTheAmount() {
		assertEquals(new BigDecimal("49407.99"), SmsAlertParser.parse("JD-SLCBNK-T", SLICE_DEPOSIT, DAY).balance());
		SmsAlertParser.Alert first = SmsAlertParser.parse("VM-HDFCBK-S", "Avl Bal Rs 10,000.00 in A/c XX4284. Rs 50 debited on 28-11-26 to Ramesh Stores - HDFC Bank", DAY);
		assertNotNull(first);
		assertEquals(new BigDecimal("50"), first.amount());
		assertEquals(new BigDecimal("10000.00"), first.balance());
		SmsAlertParser.Alert limit = SmsAlertParser.parse("VM-HDFCBK-S", "Rs 500 spent on HDFC Card XX9229 at AMAZON on 28-11-26. Avl Lmt Rs 90,000", DAY);
		assertNotNull(limit);
		assertNull(limit.balance());
	}

	@Test
	void aDueNoticeIsReadWithItsKindAmountAndDayAheadAndNeverAsATransaction() {
		String bill = "Your HDFC Bank Credit Card XX9229 statement is generated. Total amount due Rs 12,345.67, minimum due Rs 1,000 by 15/12/2026.";
		assertNull(SmsAlertParser.parse("VM-HDFCBK-S", bill, DAY));
		SmsAlertParser.Due card = SmsAlertParser.parseDue("HDFC", bill, DAY);
		assertNotNull(card);
		assertEquals(SmsAlertParser.DUE_CARD, card.kind());
		assertEquals(new BigDecimal("12345.67"), card.amount());
		assertEquals("9229", card.lastDigits());
		assertEquals("2026-12-15", card.dueDate());
		assertNull(SmsAlertParser.parseDue("slice", "Rs 399.00 will be debited from your slice credit card XX6136 on 02-12-2026 towards Google via UPI AutoPay.", DAY), "an autopay on a card is not its bill");
		assertNull(SmsAlertParser.parseDue("slice", "UPI AutoPay mandate of Rs 15,000 is set on your slice credit card, starting 02-12-2026.", DAY), "a mandate on a card is not its bill");
		assertNull(SmsAlertParser.parseDue("slice", "Minimum amount due Rs 1,000 on your slice credit card by 05/12/2026.", DAY), "the minimum is not the bill");
		SmsAlertParser.Due emi = SmsAlertParser.parseDue("HDFC", "EMI of Rs 4,500.00 for your HDFC Bank loan A/c XX5544 is due on 05-Dec-2026. Keep sufficient balance.", DAY);
		assertNotNull(emi);
		assertEquals(SmsAlertParser.DUE_EMI, emi.kind());
		assertEquals("EMI", emi.what());
		assertEquals("2026-12-05", emi.dueDate());
		SmsAlertParser.Due autopay = SmsAlertParser.parseDue("slice", "Rs 649.00 will be debited from your A/c XX3731 on 02-12-2026 towards Netflix via e-mandate.", DAY);
		assertNotNull(autopay);
		assertEquals(SmsAlertParser.DUE_AUTOPAY, autopay.kind());
		assertEquals("Netflix", autopay.what());
		assertNull(SmsAlertParser.parseDue("HDFC", "OTP 123456 for your HDFC Bank transaction due today. Do not share.", DAY), "an OTP is never a due notice");
		assertNull(SmsAlertParser.parseDue("HDFC", "Your payment of Rs 500 is due on 01/01/2020.", DAY), "a day in the past is not a due date");
	}

	@Test
	void aSliceCardRepaymentIsATransferIntoTheCardNotIncome() {
		SmsAlertParser.Alert alert = SmsAlertParser.parse("JD-SLCBNK-T", SLICE_REPAYMENT, DAY);
		assertNotNull(alert);
		assertEquals("slice", alert.bank());
		assertEquals(SmsAlertParser.TRANSFER, alert.kind());
		assertEquals(new BigDecimal("20000"), alert.amount());
		assertEquals("", alert.lastDigits());
		assertEquals("2026-11-28", alert.date());
		assertEquals("Card repayment", alert.party());
		assertTrue(alert.sure());
	}

	@Test
	void aRepaymentThatIsDebitedIsNotACardRepaymentTransferAndNotSpending() {
		SmsAlertParser.Alert alert = SmsAlertParser.parse("JD-SLCBNK-T", "Rs.5,000 debited from slice A/c xx3731 for repayment of credit card on 03-Nov-26 to slice card", DAY);
		assertNotNull(alert);
		assertEquals(SmsAlertParser.LIABILITY, alert.kind());
	}

	@Test
	void aUpiPaymentToACardBillAppIsALiabilityPaymentNotSpendingAndOtherDebitsStaySpending() {
		SmsAlertParser.Alert bill = SmsAlertParser.parse("VM-HDFCBK-S", "Sent Rs.19974.00\nFrom HDFC Bank A/c *1234\nTo CheQ Credit Card Repayment\nOn 28/11/26\nRef 633245678901\nNot You? Call 18002586161", DAY);
		assertNotNull(bill);
		assertEquals(SmsAlertParser.LIABILITY, bill.kind());
		assertEquals(new BigDecimal("19974.00"), bill.amount());
		SmsAlertParser.Alert shop = SmsAlertParser.parse("VM-HDFCBK-S", "Sent Rs.250.00\nFrom HDFC Bank A/c *1234\nTo SWIGGY\nOn 28/11/26\nRef 633245678901\nNot You? Call 18002586161", DAY);
		assertEquals(BankAlertParser.EXPENSE, shop.kind());
	}

	@Test
	void upiDebitIsReadAndSure() {
		SmsAlertParser.Alert alert = SmsAlertParser.parse("VM-HDFCBK-S", "Sent Rs.250.00\nFrom HDFC Bank A/c *1234\nTo SWIGGY\nOn 28/11/26\nRef 633245678901\nNot You? Call 18002586161", DAY);
		assertNotNull(alert);
		assertEquals("HDFC", alert.bank());
		assertEquals(BankAlertParser.EXPENSE, alert.kind());
		assertEquals(new BigDecimal("250.00"), alert.amount());
		assertEquals("1234", alert.lastDigits());
		assertEquals("2026-11-28", alert.date());
		assertEquals("SWIGGY", alert.party());
		assertTrue(alert.sure());
	}

	@Test
	void upiCreditIsIncomeWithTheSender() {
		SmsAlertParser.Alert alert = SmsAlertParser.parse("AX-HDFCBK-S", "Credit Alert! Rs.5,000.00 credited to HDFC Bank A/c XX1234 on 27-11-26 from VPA friend@oksbi (UPI 633245678902)", DAY);
		assertNotNull(alert);
		assertEquals(BankAlertParser.INCOME, alert.kind());
		assertEquals(new BigDecimal("5000.00"), alert.amount());
		assertEquals("1234", alert.lastDigits());
		assertEquals("2026-11-27", alert.date());
		assertEquals("friend@oksbi", alert.party());
		assertTrue(alert.sure());
	}

	@Test
	void cardSpendWithAnIsoDate() {
		SmsAlertParser.Alert alert = SmsAlertParser.parse("HDFCBK", "Rs.1,200.00 spent on HDFC Bank Card x4321 at AMAZON on 2026-11-28:10:15:20. Avl Lmt Rs.98,000.00", DAY);
		assertNotNull(alert);
		assertEquals(BankAlertParser.EXPENSE, alert.kind());
		assertEquals(new BigDecimal("1200.00"), alert.amount());
		assertEquals("4321", alert.lastDigits());
		assertEquals("2026-11-28", alert.date());
		assertEquals("AMAZON", alert.party());
		assertTrue(alert.sure());
	}

	@Test
	void sliceWithAMonthNameDate() {
		SmsAlertParser.Alert alert = SmsAlertParser.parse("AX-SLICEB-S", "You spent ₹450 at ZOMATO using your slice card xx1234 on 28-Nov-26.", DAY);
		assertNotNull(alert);
		assertEquals("slice", alert.bank());
		assertEquals(new BigDecimal("450"), alert.amount());
		assertEquals("1234", alert.lastDigits());
		assertEquals("2026-11-28", alert.date());
		assertEquals("ZOMATO", alert.party());
	}

	@Test
	void sliceCreditCardSpendFromTheRealSender() {
		SmsAlertParser.Alert alert = SmsAlertParser.parse("JX-SLCBNK-S", "Rs. 1,597 spent on your credit card xx6136 at Ixigo on 28-Nov-26 (UPI Ref: 928866124876). Not you? Call 080-4832-9999 - slice", DAY);
		assertNotNull(alert);
		assertEquals("slice", alert.bank());
		assertEquals(new BigDecimal("1597"), alert.amount());
		assertEquals("6136", alert.lastDigits());
		assertEquals("2026-11-28", alert.date());
		assertEquals("Ixigo", alert.party());
		assertTrue(alert.sure());
	}

	@Test
	void sliceOwnTransferBetweenItsAccountsIsNotRead() {
		assertNull(SmsAlertParser.parse("JX-SLCBNK-S", "You transferred Rs. 8,142 from Rent to slice xx3731 savings successfully. For queries, call 080-4832-9999 - slice", DAY));
	}

	@Test
	void unityBankDebitAndCreditWithNoDateGoToReview() {
		SmsAlertParser.Alert debit = SmsAlertParser.parse("JM-UNTBNK-S", "Dear Customer, your account XXXXXXXXX4284 has been Debited with Rs. 370.80 by Transfer. Available Balance: Rs. 279.85. Unity Bank.", DAY);
		assertNotNull(debit);
		assertEquals("Unity Bank", debit.bank());
		assertEquals("expense", debit.kind());
		assertEquals(new BigDecimal("370.80"), debit.amount());
		assertEquals("4284", debit.lastDigits());
		assertEquals("2026-11-28", debit.date());
		assertFalse(debit.sure());
		SmsAlertParser.Alert credit = SmsAlertParser.parse("JM-UNTBNK-S", "Dear Customer, your account XXXXXXXXX4284 has been Credited with Rs. 100.00 by Transfer. Available Balance: Rs. 600.00. Unity Bank.", DAY);
		assertNotNull(credit);
		assertEquals("income", credit.kind());
		assertEquals(new BigDecimal("100.00"), credit.amount());
	}

	@Test
	void unityBankSavingsInterestIsIncomeHeldForReview() {
		// a real interest credit: amount, account digits and a day-first date, but no payer, so it is read and held for review rather than lost
		SmsAlertParser.Alert alert = SmsAlertParser.parse("JM-UNTBNK-S", "Dear Customer, Savings Interest of Rs. 2.00 has been credited to your A/c XXXXXXXXXXX4284 on 30/11/2026 - Unity Bank", LocalDate.of(2026, 12, 1));
		assertNotNull(alert);
		assertEquals(BankAlertParser.INCOME, alert.kind());
		assertEquals(new BigDecimal("2.00"), alert.amount());
		assertEquals("4284", alert.lastDigits());
		assertEquals("2026-11-30", alert.date());
		assertFalse(alert.sure());
	}

	@Test
	void aMissingDetailMakesItUnsureNotLost() {
		// no last digits and no date in the text: still a transaction, dated the day it arrived, but held for review
		SmsAlertParser.Alert alert = SmsAlertParser.parse("VM-HDFCBK-S", "Rs.99.00 debited via UPI to TEA STALL", DAY);
		assertNotNull(alert);
		assertEquals("", alert.lastDigits());
		assertEquals("2026-11-28", alert.date());
		assertFalse(alert.sure());
	}

	@Test
	void debitAndCreditWordsTogetherAreUnsure() {
		SmsAlertParser.Alert alert = SmsAlertParser.parse("VM-HDFCBK-S", "Rs.500.00 debited from A/c XX1234 on 28-11-26 and credited to A/c XX9999 to RAVI", DAY);
		assertNotNull(alert);
		assertFalse(alert.sure());
	}

	@Test
	void notTransactionsAreDropped() {
		assertNull(SmsAlertParser.parse("VM-HDFCBK-S", "123456 is your OTP for Rs.500 txn at AMAZON. Do not share it.", DAY));
		assertNull(SmsAlertParser.parse("VM-HDFCBK-S", "Rs.500.00 will be debited from your A/c XX1234 on 29-11-26 for e-mandate NETFLIX", DAY));
		assertNull(SmsAlertParser.parse("VM-HDFCBK-S", "Total payment due Rs.12,000 is due on 05-12-26. Pay now", DAY));
		assertNull(SmsAlertParser.parse("VM-HDFCBK-S", "Get a pre-approved loan of Rs.5,00,000 today", DAY));
	}

	@Test
	void otherSendersAreNotRead() {
		assertNull(SmsAlertParser.parse("VK-AMAZON", "Rs.500.00 debited from A/c XX1234 on 28-11-26 to SWIGGY", DAY));
		assertNull(SmsAlertParser.parse(null, "Rs.500.00 debited", DAY));
	}

	@Test
	void aDateOutsideTheLastYearIsNotUsed() {
		SmsAlertParser.Alert future = SmsAlertParser.parse("VM-HDFCBK-S", "Sent Rs.10.00 From HDFC Bank A/c *1234 To SHOP On 30/12/26", DAY);
		assertNotNull(future);
		assertEquals("2026-11-28", future.date());
		assertFalse(future.sure());
	}

	@Test
	void aPaidAutopayIsATransactionButAnAutopayNoticeIsNot() {
		LocalDate today = LocalDate.of(2026, 12, 14);
		String paid = "Successfully paid Rs. 199 from slice credit card xx6136 to Netflix on 14-Dec-26 via UPI AutoPay. UMN - 01a1db5a1f0a71568e761a3ce521b2ba@slc - slice";
		SmsAlertParser.Alert alert = SmsAlertParser.parse("JX-SLCBNK-S", paid, today);
		assertNotNull(alert);
		assertEquals(BankAlertParser.EXPENSE, alert.kind());
		assertEquals(new BigDecimal("199"), alert.amount());
		assertEquals("6136", alert.lastDigits());
		assertEquals("2026-12-14", alert.date());
		assertEquals("Netflix", alert.party());
		assertTrue(alert.sure());
		assertNull(SmsAlertParser.parseDue("slice", paid, today));
		assertNull(SmsAlertParser.parse("JX-SLCBNK-S", "Rs 199.00 will be debited from your card xx6136 on 17-12-2026 towards Netflix via UPI AutoPay.", today));
		assertNull(SmsAlertParser.parse("JX-SLCBNK-S", "Your UPI AutoPay mandate for Netflix of Rs 199 is registered. UMN 01a1db5a1f0a71568e761a3ce521b2ba@slc", today));
	}
}
