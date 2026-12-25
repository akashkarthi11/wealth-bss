package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

// PDFs are made in the test from made-up text (nothing real); a password-protected one is made the way a bank statement is.
public class StatementReaderTest {

	// A one-page PDF with the given lines; userPassword null leaves it open.
	public static byte[] pdf(List<String> lines, String userPassword) throws IOException {
		try (PDDocument document = new PDDocument()) {
			PDPage page = new PDPage();
			document.addPage(page);
			try (PDPageContentStream content = new PDPageContentStream(document, page)) {
				content.beginText();
				content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
				content.setLeading(16);
				content.newLineAtOffset(50, 700);
				for (String line : lines) {
					content.showText(line);
					content.newLine();
				}
				content.endText();
			}
			if (userPassword != null) {
				StandardProtectionPolicy policy = new StandardProtectionPolicy("owner-only-secret", userPassword, new AccessPermission());
				policy.setEncryptionKeyLength(128);
				document.protect(policy);
			}
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			document.save(out);
			return out.toByteArray();
		}
	}

	@Test
	void redactionHidesNameCardNumbersPanAndEmailButKeepsMerchantsDatesAndAmounts() {
		String text = "KARTHIKEYAN'S Credit card statement\nCard 5280123412341234 PAN ABCDE1234F mail karthi@example.com\nGoogle ₹1,149.00 19 Sep '26 • UPI\nTotal 12,345.67";
		String safe = StatementReader.redact(text, "KART");
		assertFalse(safe.contains("KARTHIKEYAN") || safe.contains("5280123412341234") || safe.contains("ABCDE1234F") || safe.contains("karthi@example.com"));
		assertTrue(safe.contains("Google ₹1,149.00 19 Sep '26") && safe.contains("12,345.67"));
		assertEquals(text.replace("KARTHIKEYAN", "[name]").replace("5280123412341234", "[number]").replace("ABCDE1234F", "[pan]").replace("karthi@example.com", "[email]"), safe);
	}

	@Test
	void theAiAnswerIsKeptOnlyWhereEveryFieldIsValidAndEveryRowIsNotSure() {
		String json = "```json\n{\"rows\":[{\"day\":\"2026-09-19\",\"description\":\" Google  Pay \",\"amount\":149,\"direction\":\"debit\"},"
				+ "{\"day\":\"2026-02-30\",\"description\":\"Impossible day\",\"amount\":1,\"direction\":\"debit\"},"
				+ "{\"day\":\"2026-09-19\",\"description\":\"Negative\",\"amount\":-5,\"direction\":\"debit\"},"
				+ "{\"day\":\"2026-09-19\",\"description\":\"Three decimals\",\"amount\":1.234,\"direction\":\"debit\"},"
				+ "{\"day\":\"2026-09-19\",\"description\":\"Odd direction\",\"amount\":5,\"direction\":\"sideways\"},"
				+ "{\"day\":\"2999-01-01\",\"description\":\"Future\",\"amount\":5,\"direction\":\"credit\"},"
				+ "{\"day\":\"2026-09-18\",\"description\":\"Cashback\",\"amount\":\"1,000.50\",\"direction\":\"CREDIT\"}]}\n```";
		var rows = StatementReader.aiLines(json, 500, 300);
		assertEquals(2, rows.size());
		assertEquals("Google Pay", rows.get(0).description());
		assertEquals(new java.math.BigDecimal("149.00"), rows.get(0).amount());
		assertTrue(rows.get(0).debit() && !rows.get(1).debit());
		assertEquals(new java.math.BigDecimal("1000.50"), rows.get(1).amount());
		assertTrue(rows.stream().noneMatch(StatementReader.Line::sure));
		assertEquals(1, StatementReader.aiLines(json, 1, 300).size(), "at most max rows");
		assertTrue(StatementReader.aiLines("not json", 500, 300).isEmpty());
		assertTrue(StatementReader.aiLines("{\"rows\":\"x\"}", 500, 300).isEmpty());
		assertTrue(StatementReader.aiLines(null, 500, 300).isEmpty());
	}

	@Test
	void anOpenPdfIsReadWithoutAPasswordAndALockedOneOnlyWithTheRightOne() throws IOException {
		byte[] open = pdf(List.of("Statement of account", "Closing Balance Rs. 40,000.00 Cr"), null);
		assertTrue(StatementReader.text(open, List.of()).contains("Closing Balance"));

		byte[] locked = pdf(List.of("Statement of account", "Closing Balance Rs. 40,000.00 Cr"), "01011990");
		assertNull(StatementReader.text(locked, List.of()), "no password: stays locked");
		assertNull(StatementReader.text(locked, List.of("ABCDE1234F", "02021991")), "wrong passwords: stays locked");
		assertTrue(StatementReader.text(locked, List.of("ABCDE1234F", "01011990")).contains("40,000.00"), "the second one opens it");
	}

	@Test
	void aFileThatIsNotAPdfOrIsTooBigOrEmptyIsNotOpened() {
		assertNull(StatementReader.text("not a pdf".getBytes(), List.of("01011990")));
		assertNull(StatementReader.text(new byte[0], List.of()));
		assertNull(StatementReader.text(null, List.of()));
		assertNull(StatementReader.text(new byte[StatementReader.MAX_BYTES + 1], List.of()));
	}

	@Test
	void theLabelledFiguresAreReadInLabelOrderWithCreditOrDebit() {
		List<String> figures = StatementReader.figures(
				"Opening Balance Rs. 1,000.00 Dr   Closing Balance : INR 40,535.49 Cr   Total Amount Due ₹ 50,664.94  Minimum Amount Due: Rs.2,533.25  Credit Limit 1,00,000.00");
		assertEquals(List.of("Closing Balance ₹40,535.49 Cr", "Opening Balance ₹1,000.00 Dr", "Total Amount Due ₹50,664.94", "Minimum Amount Due ₹2,533.25", "Credit Limit ₹1,00,000.00"), figures);
	}

	@Test
	void anHdfcCardStatementTableIsReadFromItsRows() {
		String text = "Statement Date 22 Nov, 2026\nPREVIOUS STATEMENT DUES FINANCE CHARGES TOTAL AMOUNT DUE\nRECEIVED (Current Billing Cycle)\n_\nC1,234.56 C1,234.56 + C100.00 + C0.00 = C250.75\n"
				+ "TOTAL CREDIT LIMIT\nAVAILABLE CREDIT LIMIT AVAILABLE CASH LIMIT\n(Including Cash) MINIMUM DUE DUE DATE\nC50.00 12 Dec, 2026\nC30,000 C20,000 C10,000\nPast Dues OVER LIMIT";
		assertEquals(List.of("Total Amount Due ₹250.75", "Minimum Due ₹50.00", "Due Date 12 Dec, 2026", "Total Credit Limit ₹30,000", "Available Credit Limit ₹20,000"), StatementReader.figures(text));
	}

	@Test
	void theFiguresAreAlsoGivenAsLabelToValueInOrder() {
		assertEquals("{Closing Balance=₹40,535.49 Cr, Total Amount Due=₹50,664.94, Minimum Amount Due=₹2,533.25}",
				StatementReader.figureMap("Closing Balance : INR 40,535.49 Cr   Total Amount Due ₹ 50,664.94  Minimum Amount Due: Rs.2,533.25").toString());
		assertEquals("{Total Amount Due=₹250.75, Minimum Due=₹50.00, Due Date=12 Dec, 2026, Total Credit Limit=₹30,000, Available Credit Limit=₹20,000}",
				StatementReader.figureMap("PREVIOUS STATEMENT DUES FINANCE CHARGES TOTAL AMOUNT DUE RECEIVED _ C1.00 C1.00 + C1.00 + C0.00 = C250.75 TOTAL CREDIT LIMIT AVAILABLE CREDIT LIMIT AVAILABLE CASH LIMIT MINIMUM DUE DUE DATE C50.00 12 Dec, 2026 C30,000 C20,000 C10,000").toString());
		assertTrue(StatementReader.figureMap("nothing").isEmpty());
	}

	@Test
	void everyHdfcCardRowIsReadWithItsDirection() {
		String text = "Domestic Transactions\nDATE & TIME TRANSACTION DESCRIPTION REWARDS AMOUNT PI\n23/10/2026| 00:00 5% Swiggy ORNGE CB + C 97.15 l\n"
				+ "24/10/2026| 10:09 BPPY PYMT DP016297100901Ksgi64 (Ref# 938056864672993) + C 6,811.00 l\n15/11/2026| 13:17 SWIGGY E COMBANGALORE C 399.00 l\n"
				+ "20/11/2026| 11:36 PAY*SWIGGY FOODBANGALORE C 1,577.50 l\nSomething else without a date";
		var lines = StatementReader.lines(text);
		assertEquals(4, lines.size());
		assertEquals("2026-10-23", lines.get(0).day());
		assertEquals("00:00", lines.get(0).time());
		assertEquals("10:09", lines.get(1).time(), "the time printed on the row is kept");
		assertEquals("5% Swiggy ORNGE CB", lines.get(0).description());
		assertEquals(new BigDecimal("97.15"), lines.get(0).amount());
		assertTrue(!lines.get(0).debit() && lines.get(0).sure(), "a + row is money in");
		assertEquals(new BigDecimal("6811.00"), lines.get(1).amount());
		assertTrue(lines.get(2).debit(), "a row without + is money out");
		assertEquals("SWIGGY E COMBANGALORE", lines.get(2).description());
		assertEquals(new BigDecimal("1577.50"), lines.get(3).amount());
	}

	@Test
	void aBillPaymentOnAnHdfcCardIsATransferAndCashbackStaysIncome() {
		var lines = StatementReader.lines("01/09/2026| 10:00 BPPY CC PAYMENT DP0162441203497R7bB (Ref# ST262450083000010358295) + C 1,478.00 l\n"
				+ "06/10/2026| 11:00 CREDIT CARD PAYMENTNet Banking (Ref# 00000000001006017184439) + C 627.00 l\n24/10/2026| 10:09 BPPY PYMT DP016297100901Ksgi64 (Ref# 938056864672993) + C 6,811.00 l\n"
				+ "23/10/2026| 00:00 5% Swiggy ORNGE CB + C 97.15 l\n25/10/2026| 12:00 CC PAYMENT SHOP C 50.00 l");
		assertEquals(5, lines.size());
		for (int i = 0; i < 3; i++) {
			assertEquals("transfer", lines.get(i).kind(), "money moved from the holder's bank account");
			assertTrue(!lines.get(i).debit() && lines.get(i).sure());
			assertTrue(lines.get(i).description().toLowerCase(java.util.Locale.ROOT).contains("payment"), "the card counts it as paid only with this word");
		}
		assertEquals("BPPY CC PAYMENT DP0162441203497R7bB (Ref# ST262450083000010358295)", lines.get(0).description());
		assertEquals(null, lines.get(3).kind(), "cashback stays income");
		assertEquals(null, lines.get(4).kind(), "a row without + is spending");
	}

	@Test
	void anotherLayoutIsReadByTheGeneralRuleAndNotMarkedSure() {
		var lines = StatementReader.lines("Txn Date Description Amount\n05-Nov-2026 UPI/PAYEE ONE/123 250.00 Dr\n06/11/2026 SALARY CREDIT 10,000.00 Cr\n07 Nov, 2026 CARD PURCHASE 99.50\n31-31-2026 BAD DATE 5.00 Dr");
		assertEquals(3, lines.size());
		assertEquals("2026-11-05", lines.get(0).day());
		assertTrue(lines.get(0).debit() && !lines.get(0).sure());
		assertTrue(!lines.get(1).debit() && lines.get(1).amount().compareTo(new BigDecimal("10000.00")) == 0);
		assertTrue(lines.get(2).debit(), "no Cr or Dr means money out, marked not sure");
		assertTrue(StatementReader.lines(null).isEmpty() && StatementReader.lines("nothing").isEmpty());
	}

	@Test
	void theStatementMailSearchIsWellFormedAndNamesEverySender() {
		String query = com.wealth.bss.constants.WealthServiceConstants.GMAIL_STATEMENT_QUERY.replace(com.wealth.bss.constants.WealthServiceConstants.GMAIL_DAYS_TOKEN, "180");
		assertTrue(query.contains("newer_than:180d "), "the days go into the search");
		assertTrue(java.util.regex.Pattern.compile("\\sOR\\sfrom:").matcher(query).find(), "senders are joined with spaces");
		assertTrue(!java.util.regex.Pattern.compile("\\SOR\\s").matcher(query).find(), "no OR is glued to the address before it");
		assertEquals(query.chars().filter(c -> c == '(').count(), query.chars().filter(c -> c == ')').count());
		for (String sender : new String[] { "noreply@slice.bank.in", "roar@unitybank.co.in", "customercommunication@unitybank.co.in", "Emailstatements.cards@hdfcbank.bank.in",
				"noreply-estatement@alerts.bankofindia.bank.in" }) {
			assertTrue(query.contains("from:" + sender + " ") || query.contains("from:" + sender + ")"), sender);
		}
		assertEquals(5, query.split("from:", -1).length - 1, "five senders");
	}

	@Test
	void textWithoutAnyKnownLabelGivesNothing() {
		assertTrue(StatementReader.figures("Nothing here but 1,000.00 and words").isEmpty());
		assertTrue(StatementReader.figures(null).isEmpty());
		assertNotNull(StatementReader.figures(""));
	}


	@Test
	void theAiFiguresKeepOnlyKnownLabelsWithARupeeAmountWrittenLikeTheFixedReader() {
		String answer = "{\"figures\":{\"Closing Balance\":\"Rs. 40,000.00 cr\",\"Total Amount Due\":\"₹1,234.50\",\"Credit Limit\":\"lots\",\"Invented\":\"₹1.00\",\"Opening Balance\":\"12.5\"},\"rows\":[]}";

		java.util.Map<String, String> figures = StatementReader.aiFigures(answer);

		org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of("Closing Balance", "Total Amount Due"), new java.util.ArrayList<>(figures.keySet()));
		org.junit.jupiter.api.Assertions.assertEquals("₹40,000.00 Cr", figures.get("Closing Balance"));
		org.junit.jupiter.api.Assertions.assertEquals("₹1,234.50", figures.get("Total Amount Due"));
	}

	@Test
	void theAiFiguresOfAFencedAnswerWorkAndAnythingElseGivesNone() {
		org.junit.jupiter.api.Assertions.assertEquals("₹10.00 Cr", StatementReader.aiFigures("```json\n{\"figures\":{\"Closing Balance\":\"₹10.00 Cr\"}}\n```").get("Closing Balance"));
		org.junit.jupiter.api.Assertions.assertTrue(StatementReader.aiFigures(null).isEmpty());
		org.junit.jupiter.api.Assertions.assertTrue(StatementReader.aiFigures("not json").isEmpty());
		org.junit.jupiter.api.Assertions.assertTrue(StatementReader.aiFigures("{\"rows\":[]}").isEmpty());
		org.junit.jupiter.api.Assertions.assertTrue(StatementReader.aiFigures("{\"figures\":[1,2]}").isEmpty());
	}


	// A made-up statement in slice's layout: a summary, then sections of "merchant amount" lines each followed by its date, with avatar letters and page headings repeated.
	private static String sliceText(String spends, String refunds, String cashback) {
		return String.join("\r\n", "Credit card statement", "21 SEP - 20 OCT", "Due on 5 Nov", "Statement summary", "Spends ₹" + spends, "Refunds & repayments ₹" + refunds, "Cashback ₹" + cashback, "Interest ₹0.00",
				"Total amount due ₹51,446.60", "Min amount due ₹2,572.33",
				"Spends", "Zepto ₹290.40", "20 Oct '26 • UPI", "Google ₹149", "19 Oct '26 • UPI", "Geetha ilaner sh… ₹80", "G", "19 Oct '26 • UPI",
				"Spends", "Mahammad shal… ₹10", "M", "10 Oct '26 • UPI", "Mahammad shal… ₹10", "M", "10 Oct '26 • UPI", "Cleartrip ₹1,780.89", "15 Oct '26 • UPI",
				"Refunds & repayments", "Repayment ₹9,792", "15 Oct '26", "Apollo ₹1", "4 Oct '26", "Cashback", "Bigbasket ₹80", "16 Oct '26", "Swiggy ₹75", "3 Oct '26",
				"GST details", "IGST ₹0", "CGST ₹0", "Glossary", "Spends", "All money you spent using your slice credit card");
	}

	@Test
	void aSliceStatementIsReadFromItsSectionsAndSureWhenTheRowsAddUpToItsPrintedTotals() {
		java.util.List<StatementReader.Line> rows = StatementReader.lines(sliceText("2,320.29", "9,793.00", "155.00"));

		org.junit.jupiter.api.Assertions.assertEquals(10, rows.size());
		org.junit.jupiter.api.Assertions.assertTrue(rows.stream().allMatch(StatementReader.Line::sure), "the rows add up to the printed totals");
		org.junit.jupiter.api.Assertions.assertEquals(new java.math.BigDecimal("2320.29"), rows.stream().filter(StatementReader.Line::debit).map(StatementReader.Line::amount).reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add));
		org.junit.jupiter.api.Assertions.assertEquals(new java.math.BigDecimal("9948.00"), rows.stream().filter(r -> !r.debit()).map(StatementReader.Line::amount).reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add));
		StatementReader.Line first = rows.get(0);
		org.junit.jupiter.api.Assertions.assertEquals("2026-10-20", first.day());
		org.junit.jupiter.api.Assertions.assertEquals("Zepto", first.description());
		org.junit.jupiter.api.Assertions.assertTrue(first.debit());
		StatementReader.Line repayment = rows.stream().filter(r -> r.description().equals("Repayment")).findFirst().orElseThrow();
		org.junit.jupiter.api.Assertions.assertFalse(repayment.debit());
		org.junit.jupiter.api.Assertions.assertEquals("2026-10-15", repayment.day(), "the date line after a row is that row's date");
		org.junit.jupiter.api.Assertions.assertEquals("2026-10-16", rows.stream().filter(r -> r.description().equals("Bigbasket")).findFirst().orElseThrow().day());
	}

	@Test
	void twoRealIdenticalRowsOfASliceStatementBothStayAndTheGstLinesAreNotRows() {
		java.util.List<StatementReader.Line> rows = StatementReader.lines(sliceText("2,320.29", "9,793.00", "155.00"));

		org.junit.jupiter.api.Assertions.assertEquals(2, rows.stream().filter(r -> r.description().startsWith("Mahammad")).count());
		org.junit.jupiter.api.Assertions.assertTrue(rows.stream().noneMatch(r -> r.description().contains("GST") || r.description().startsWith("IGST") || r.description().startsWith("Interest")));
	}

	@Test
	void aSliceStatementWhoseRowsDoNotAddUpIsReturnedButNotSure() {
		java.util.List<StatementReader.Line> rows = StatementReader.lines(sliceText("2,400.00", "9,793.00", "155.00"));

		org.junit.jupiter.api.Assertions.assertEquals(10, rows.size());
		org.junit.jupiter.api.Assertions.assertTrue(rows.stream().noneMatch(StatementReader.Line::sure), "a total that does not match is a warning: the rows wait for review");
	}

	@Test
	void aStatementThatIsNotInTheSliceLayoutIsNotTakenForOne() {
		org.junit.jupiter.api.Assertions.assertTrue(StatementReader.lines("Savings statement\r\nSpends ₹10.00\r\nZepto ₹5.00\r\n20 Oct '26").isEmpty());
	}


	@Test
	void aSliceStatementWithCardSpendsAndABankTransferReadsBothAndMarksTheTransfer() {
		String text = String.join("\r\n", "Credit card statement", "Statement summary", "Spends ₹300.00", "Bank transfers ₹5,000.00", "Interest ₹0.00", "Refunds & repayments ₹50.00", "Cashback ₹0.00", "Total amount due ₹5,250.00",
				"Spends", "Zepto ₹300", "20 Oct '26 • UPI", "Bank transfers", "To HDFC Bank ••1234 ₹5,000", "12 Oct '26", "Refunds & repayments", "Repayment ₹50", "15 Oct '26", "GST details", "IGST ₹0", "Glossary",
				"Bank transfers", "Money transferred from your slice credit card cash limit to your bank account ₹1", "5 Oct '26");

		java.util.List<StatementReader.Line> rows = StatementReader.lines(text);

		org.junit.jupiter.api.Assertions.assertEquals(3, rows.size(), "the glossary after the last section is not read");
		org.junit.jupiter.api.Assertions.assertTrue(rows.stream().allMatch(StatementReader.Line::sure), "debits 300 + 5,000 and credit 50 add up to the printed totals");
		StatementReader.Line transfer = rows.stream().filter(r -> r.description().startsWith("To HDFC")).findFirst().orElseThrow();
		org.junit.jupiter.api.Assertions.assertEquals("transfer", transfer.kind());
		org.junit.jupiter.api.Assertions.assertTrue(transfer.debit(), "money out of the card");
		org.junit.jupiter.api.Assertions.assertNull(rows.stream().filter(r -> r.description().equals("Zepto")).findFirst().orElseThrow().kind());
		org.junit.jupiter.api.Assertions.assertEquals("transfer", rows.stream().filter(r -> r.description().equals("Repayment")).findFirst().orElseThrow().kind(), "a card repayment is money moved from the holder's bank account");
	}

	@Test
	void aSliceStatementThatPrintsABankTransferTotalButNoRowForItIsNotSure() {
		String text = String.join("\r\n", "Statement summary", "Spends ₹300.00", "Bank transfers ₹5,000.00", "Refunds & repayments ₹0.00", "Cashback ₹0.00", "Spends", "Zepto ₹300", "20 Oct '26 • UPI", "Glossary");

		java.util.List<StatementReader.Line> rows = StatementReader.lines(text);

		org.junit.jupiter.api.Assertions.assertEquals(1, rows.size());
		org.junit.jupiter.api.Assertions.assertFalse(rows.get(0).sure(), "the printed transfer total is not covered by any row");
	}

	private static String savingsText(String closing, String lastBalance) {
		return String.join("\r\n", "Mr ASHA  KUMARAN", "Customer ID 1", "Savings account", "Opening balance Total credits Interest earned Total debits Closing balance", "+ + - =", "₹1,000 ₹5,000 ₹2.5 ₹2,800 ₹" + closing,
				"DATE DETAILS REF NO. AMOUNT BALANCE",
				"01 Oct '26 Interest Cr. for 30-Sep-2026 20261001229677401 ₹2.5 ₹1,002.5",
				"01 Oct '26 Account Transfer-Debit-REF 627400039584 20261001303332401 -₹300 ₹702.5", "-Payment",
				"02 Oct '26 UPI-Credit-217034030800-ASHA KUMAR-HDFC0001947-asha@ybl 20261002253676201 ₹5,000 ₹5,702.5",
				"03 Oct '26 UPI-Debit-216971934903-UNITY SMALL FINA 20261003412198601 -₹2,500 ₹3,202.5", "NCE -UTIB0001920-unity@axis-topup",
				"Need help? Contact our support team at help@slice.bank.in", "1 Oct '26 - 31 Oct '26", "7/8", "DATE DETAILS REF NO. AMOUNT BALANCE",
				"04 Oct '26 Round ups 1606529270 -₹1 ₹" + lastBalance,
				"Round ups atom", "Opening balance Total credits Interest earned Total debits Closing balance", "₹12 ₹1 ₹0 ₹0 ₹13", "DATE DETAILS REF NO. AMOUNT BALANCE", "04 Oct '26 Round ups 1606529270_1 ₹1 ₹13");
	}

	@Test
	void aSliceSavingsStatementIsReadFromItsBalanceColumnAndEveryRowIsSure() {
		java.util.List<StatementReader.Line> rows = StatementReader.lines(savingsText("3,201.5", "3,201.5"));

		org.junit.jupiter.api.Assertions.assertEquals(5, rows.size(), "the atom table is not read");
		org.junit.jupiter.api.Assertions.assertTrue(rows.stream().allMatch(StatementReader.Line::sure));
		org.junit.jupiter.api.Assertions.assertEquals("transfer", rows.get(1).kind(), "a card payment is not spending");
		org.junit.jupiter.api.Assertions.assertTrue(rows.get(1).debit());
		org.junit.jupiter.api.Assertions.assertEquals("UPI from ASHA KUMAR", rows.get(2).description());
		org.junit.jupiter.api.Assertions.assertEquals("transfer", rows.get(2).kind(), "money from the holder to the holder is not income");
		org.junit.jupiter.api.Assertions.assertFalse(rows.get(2).debit());
		org.junit.jupiter.api.Assertions.assertEquals("UPI to UNITY SMALL FINANCE", rows.get(3).description(), "the wrapped details are joined");
		org.junit.jupiter.api.Assertions.assertEquals("transfer", rows.get(4).kind(), "a round up goes to the user's own atom");
		org.junit.jupiter.api.Assertions.assertNull(rows.get(0).kind());
		org.junit.jupiter.api.Assertions.assertEquals("card", rows.get(1).pair(), "a payment to the credit card");
		org.junit.jupiter.api.Assertions.assertTrue(rows.stream().filter(r -> r != rows.get(1)).allMatch(r -> r.pair() == null));
		org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of("Closing Balance ₹3,201.50", "Opening Balance ₹1,000.00", "Card payments ₹300.00"), StatementReader.figures(savingsText("3,201.5", "3,201.5")));
	}

	@Test
	void aSliceSavingsStatementWhoseBalancesDoNotAddUpIsNotSure() {
		java.util.List<StatementReader.Line> rows = StatementReader.lines(savingsText("3,201.5", "3,205.5"));

		org.junit.jupiter.api.Assertions.assertEquals(5, rows.size());
		org.junit.jupiter.api.Assertions.assertTrue(rows.stream().noneMatch(StatementReader.Line::sure));
	}
}
