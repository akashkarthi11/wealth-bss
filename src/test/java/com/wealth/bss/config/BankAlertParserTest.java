package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import com.wealth.bss.config.BankAlertParser.Alert;

// Made-up alert text in the wording of each known alert; no real mail, name or number is used.
class BankAlertParserTest {

	private static final String HDFC = "alerts@hdfcbank.bank.in";
	private static final String SLICE = "noreply@slice.bank.in";

	@Test
	void anHdfcUpiDebitGivesTheAccountAmountDateAndPayee() {
		Alert alert = BankAlertParser.parse(HDFC, " HDFC BANK | Dear Customer, Greetings from HDFC Bank! Rs.1,00,000.00 is debited from your account ending 1111 towards VPA shop@bank (Mr TEST USER) on 03-11-26. UPI transaction reference no.: 123456789012. If you did not authorize...");
		assertEquals("HDFC", alert.bank());
		assertEquals("expense", alert.kind());
		assertEquals(new BigDecimal("100000.00"), alert.amount());
		assertEquals("1111", alert.lastDigits());
		assertEquals("2026-11-03", alert.date());
		assertEquals("VPA shop@bank (Mr TEST USER)", alert.party());
		assertNull(alert.balance());
	}

	@Test
	void anHdfcCreditCardDebitInBothWordings() {
		Alert older = BankAlertParser.parse(HDFC, "Greetings from HDFC Bank! Rs.489.00 is debited from your HDFC Bank Credit Card ending 2222 towards CAS*Shop on 14 Apr, 2026 at 12:57:21. To know your available balance");
		assertEquals(new BigDecimal("489.00"), older.amount());
		assertEquals("2222", older.lastDigits());
		assertEquals("2026-04-14", older.date());
		assertEquals("CAS*Shop", older.party());

		Alert newer = BankAlertParser.parse(HDFC, "We would like to inform you that Rs. 99.65 has been debited from your HDFC Bank Credit Card ending 2222 towards SOME STORE on 25 Nov, 2026 at 00:24:18. To check your available balance");
		assertEquals(new BigDecimal("99.65"), newer.amount());
		assertEquals("2026-11-25", newer.date());
		assertEquals("SOME STORE", newer.party());
		assertEquals("expense", newer.kind());
	}

	@Test
	void aSliceDebitGivesThePayeeAndAReference() {
		Alert alert = BankAlertParser.parse(SLICE, "| Hi TEST, | | ₹200 debited from your slice account xx3333 via UPI. | | Transaction date | 22-Nov-26 | | To | SOME PAYEE | | RRN | 111111 | Best, Team slice");
		assertEquals("slice", alert.bank());
		assertEquals("expense", alert.kind());
		assertEquals(new BigDecimal("200"), alert.amount());
		assertEquals("3333", alert.lastDigits());
		assertEquals("2026-11-22", alert.date());
		assertEquals("SOME PAYEE", alert.party());
		assertNull(alert.balance());
	}

	@Test
	void aSliceCreditCardSpendGivesTheMerchantAndTheCardDigits() {
		Alert alert = BankAlertParser.parse(SLICE, "Hi TEST, ₹130 spent on your slice credit card xx6136 via UPI. Transaction date 01-Dec-26 To Awfis RRN 221785930629 Best, Team slice Digital safety tips");
		assertEquals("slice", alert.bank());
		assertEquals("expense", alert.kind());
		assertEquals(new BigDecimal("130"), alert.amount());
		assertEquals("6136", alert.lastDigits());
		assertEquals("2026-12-01", alert.date());
		assertEquals("Awfis", alert.party());
		assertNull(alert.balance());
	}

	@Test
	void theSliceMailSearchAlsoTakesCardSpendMails() {
		assertTrue(com.wealth.bss.constants.WealthServiceConstants.GMAIL_ALERT_QUERY.contains("subject:(debited OR received OR spent)"));
	}

	@Test
	void aSliceUpiCreditStatesTheBalanceAndANeftCreditDoesNot() {
		Alert upi = BankAlertParser.parse(SLICE, "Hi TEST, You have received ₹300 via UPI in your slice bank account xx3333. Avl. Bal. ₹40,535.49 Transaction date 18-Nov-26 From Ms Someone RRN 222");
		assertEquals("income", upi.kind());
		assertEquals(new BigDecimal("300"), upi.amount());
		assertEquals(new BigDecimal("40535.49"), upi.balance());
		assertEquals("Ms Someone", upi.party());

		Alert neft = BankAlertParser.parse(SLICE, "Hi TEST, You have received ₹1 via NEFT in your slice bank a/c xx3333! Transaction Date 23-Nov-26 Sender Name SOME LIMITED NEFT Ref No. ABC123 Reach out to");
		assertEquals("income", neft.kind());
		assertEquals("2026-11-23", neft.date());
		assertEquals("SOME LIMITED", neft.party());
		assertNull(neft.balance());
	}

	@Test
	void otherIndianBanksAreReadByTheirWords() {
		Alert axis = BankAlertParser.parse("alerts@axis.bank.in", "Dear Customer, INR 1,250.00 was debited from your A/c no. XX1234 on 05-12-2026 Info: UPI/P2M/123456789012/SWIGGY LIMITED. Avl Bal INR 9,999.00", null);
		assertEquals("Axis", axis.bank());
		assertEquals("expense", axis.kind());
		assertEquals(new BigDecimal("1250.00"), axis.amount());
		assertEquals("1234", axis.lastDigits());
		assertEquals("2026-12-05", axis.date());
		assertEquals(new BigDecimal("9999.00"), axis.balance());

		Alert sbi = BankAlertParser.parse("donotreply@sbi.co.in", "Dear Customer, your a/c no. XXXXXXX5678 is credited by Rs.5,000.00 on 03Dec26 by transfer from RAMESH", "2026-12-03");
		assertEquals("SBI", sbi.bank());
		assertEquals("income", sbi.kind());
		assertEquals("5678", sbi.lastDigits());
		assertEquals("2026-12-03", sbi.date());

		Alert icici = BankAlertParser.parse("credit_cards@icicibank.com", "Your ICICI Bank Credit Card XX4321 has been used for a transaction of INR 799.00 on Dec 04, 2026 at AMAZON. Spent", "2026-12-04");
		assertEquals("ICICI", icici.bank());
		assertEquals("4321", icici.lastDigits());
	}

	@Test
	void unityBankMailIsReadWithTheCardDigits() {
		Alert unity = BankAlertParser.parse("roar@unitybank.co.in", "Rs. 450.00 has been spent on your Unity Bank Credit Card ending 9876 at ZOMATO on 10-12-2026.", "2026-12-10");
		assertEquals("Unity Bank", unity.bank());
		assertEquals("expense", unity.kind());
		assertEquals("9876", unity.lastDigits());
	}

	@Test
	void anySenderUnderBankDotInIsABank() {
		Alert alert = BankAlertParser.parse("alerts@somenewbank.bank.in", "Rs. 300.00 debited from A/c XX2468 on 09-12-2026 towards VPA shop@upi", "2026-12-09");
		assertEquals("SOMENEWBANK", alert.bank());
		assertEquals("2468", alert.lastDigits());
		assertNull(BankAlertParser.parse("alerts@notbank.in", "Rs. 300.00 debited from A/c XX2468 on 09-12-2026", "2026-12-09"));
	}

	private static String axisMail(String side, String info, String help) {
		return "29-12-2026 Dear Test User, Here's the summary of your transaction: Amount " + side + ": INR 5000.00 Account Number: XX1234 Date & Time: 29-12-26, 21:50:40 IST Transaction Info: " + info + " " + help
				+ " Always open to help you. Regards, Axis Bank Ltd.";
	}

	@Test
	void theAxisSummaryMailGivesTheNameInItsTransactionLineAndNeverTheHelpText() {
		String help = "If this transaction was not initiated by you: To block UPI: SMS BLOCKUPI <Customer ID> to +919900000000 from your registered mobile number. Call us at: 18000000000 (Toll Free)";
		Alert person = BankAlertParser.parse("alerts@axis.bank.in", axisMail("Debited", "UPI/P2A/204700000000/Mrs Asha RAO", help), null);
		assertEquals("Mrs Asha RAO", person.party());
		assertEquals("expense", person.kind());
		assertEquals(new BigDecimal("5000.00"), person.amount());
		assertEquals("1234", person.lastDigits());
		assertEquals("2026-12-29", person.date());
		assertEquals("Mr. Ravi K", BankAlertParser.parse("alerts@axis.bank.in", axisMail("Debited", "UPI/P2A/204700000000/Mr. Ravi K", help), null).party());
		assertEquals("CORNER SHOP", BankAlertParser.parse("alerts@axis.bank.in", axisMail("Debited", "UPI/P2M/204700000000/CORNER SHOP/AXIS BANK", help), null).party());
		assertEquals("Axis alert", BankAlertParser.parse("alerts@axis.bank.in", axisMail("Debited", "UPI/P2A/204700000000/", help), null).party(), "no name is better than words of the help text");

		Alert credit = BankAlertParser.parse("alerts@axis.bank.in", axisMail("Credited", "UPI/P2A/204700000001/ASHA RAO", "Feel free to connect with us for any clarification."), null);
		assertEquals("income", credit.kind());
		assertEquals("ASHA RAO", credit.party());
		assertTrue(!BankAlertParser.parse("alerts@axis.bank.in", "INR 700.00 has been credited to A/c no. XX1234 on 29-12-26. Feel free to connect with us for any clarification.", null).party().contains("connect"));
		assertEquals("SWIGGY LIMITED", BankAlertParser.parse("alerts@axis.bank.in", "INR 1,250.00 was debited from your A/c no. XX1234 on 05-12-2026 Info: UPI/P2M/123456789012/SWIGGY LIMITED. Avl Bal INR 9,999.00", null).party());
	}

	@Test
	void theGeneralReaderSkipsOtpFailedAndBalanceOnlyMails() {
		assertNull(BankAlertParser.parse("alerts@axisbank.com", "Your OTP for the transaction of Rs.500.00 is 123456. Do not share.", "2026-12-01"));
		assertNull(BankAlertParser.parse("alerts@axisbank.com", "Rs.500.00 could not be debited from A/c XX1234: transaction failed.", "2026-12-01"));
		assertNull(BankAlertParser.parse("alerts@axisbank.com", "Your available balance is Rs.5,000.00 in A/c XX1234.", "2026-12-01"));
		assertNull(BankAlertParser.parse("offers@notabank.com", "Rs.500.00 debited from A/c XX1234 on 01-12-2026", "2026-12-01"));
		assertNull(BankAlertParser.parse("x@disc.com", "Rs.500.00 debited from A/c XX1234 on 01-12-2026", "2026-12-01"), "sc.com must not match disc.com");
	}

	@Test
	void everyBankDomainIsInTheMailSearch() {
		String query = com.wealth.bss.constants.WealthServiceConstants.GMAIL_ALERT_QUERY;
		assertTrue(query.contains(com.wealth.bss.constants.WealthServiceConstants.GMAIL_OTHERS_TOKEN));
		assertTrue(BankAlertParser.BANK_DOMAINS.size() > 40);
	}

	@Test
	void anythingThatIsNotAKnownAlertGivesNull() {
		assertNull(BankAlertParser.parse(HDFC, "Your OTP for the transaction is 123456. Do not share it."));
		assertNull(BankAlertParser.parse(HDFC, "Missed call from your Relationship Manager"));
		assertNull(BankAlertParser.parse(SLICE, "Your slice credit card statement for November is ready"));
		assertNull(BankAlertParser.parse("promo@somebank.example", "Rs.500.00 is debited from your account ending 1111 towards X on 03-11-26. UPI"));
		assertNull(BankAlertParser.parse(HDFC, "Rs.500.00 is debited from your account ending 1111 towards X on 31-31-26. UPI"), "an impossible date is not guessed");
		assertNull(BankAlertParser.parse(HDFC, "Rs.0.00 is debited from your account ending 1111 towards X on 03-11-26. UPI"), "a zero amount is not a transaction");
		assertNull(BankAlertParser.parse(null, "text"));
		assertNull(BankAlertParser.parse(HDFC, null));
	}
}
