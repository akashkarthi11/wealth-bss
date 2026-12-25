package com.wealth.bss.config;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Reads one bank SMS (its sender name and text) into a transaction. Banks are told apart by the sender name; the wording is read by general rules (amount, debit or credit word, last four
// digits, date, payee), not by one fixed text. Anything that is not clearly a money movement (an OTP, a reminder, a mandate, an offer) gives null. A message that is a transaction but is missing a
// detail (no last digits, no date in the text, both debit and credit words, no payee) comes back with sure = false, so the import sends it to review instead of saving it at once.
public final class SmsAlertParser {

	public static final String TRANSFER = "transfer";
	// Money paid out of a bank account to a credit card bill: not spending, and it still leaves the bank balance.
	public static final String LIABILITY = "liability";
	public static final String CARD_PAYMENT_CATEGORY = "Credit card repayment";

	public record Alert(String bank, String kind, BigDecimal amount, String lastDigits, String date, String party, boolean sure, BigDecimal balance) {
	}

	// A notice of money due later (a card bill, an EMI, an autopay): kind is card, emi or autopay; dueDate is the day it is due (YYYY-MM-DD); what names it for the Bills screen.
	public record Due(String bank, String kind, BigDecimal amount, String lastDigits, String dueDate, String what) {
	}

	public static final String DUE_CARD = "card";
	public static final String DUE_EMI = "emi";
	public static final String DUE_AUTOPAY = "autopay";
	private static final int DUE_AHEAD_DAYS = 60;
	private static final Pattern DUE_NOTICE = Pattern.compile("\\b(?:total|min(?:imum)?|amount|amt|payment|emi|instal?lment)\\b.{0,30}\\bdue\\b|\\bdue (?:on|by|date)\\b|\\bwill be debited\\b|\\be-?mandate\\b|\\bauto-?pay\\b|\\bbill (?:is )?generated\\b|\\bstatement (?:is )?generated\\b",
			Pattern.CASE_INSENSITIVE);
	private static final Pattern DUE_TOTAL = Pattern.compile("\\b(?:total|bill|statement)\\b.{0,30}?(?:Rs\\.?|INR|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)", Pattern.CASE_INSENSITIVE);
	private static final Pattern DUE_CARD_WORD = Pattern.compile("\\bcard\\b", Pattern.CASE_INSENSITIVE);
	// The words of a real card bill; an autopay or a mandate on the card is not one, so it never sets the billed amount.
	private static final Pattern CARD_BILL_WORDS = Pattern.compile("\\btotal\\s+(?:(?:amount|amt\\.?|payment|outstanding)\\s+)?(?:is\\s+)?due\\b|\\b(?:bill|statement)\\b.{0,30}\\b(?:generated|ready)\\b", Pattern.CASE_INSENSITIVE);
	private static final Pattern DUE_EMI_WORD = Pattern.compile("\\bemi\\b|\\bloan\\b|\\binstal?lment\\b", Pattern.CASE_INSENSITIVE);
	private static final Pattern OTP = Pattern.compile("\\botp\\b|one[- ]time|verification", Pattern.CASE_INSENSITIVE);

	// Reads a due notice: null when the text is not one, is an autopay on a card, has no amount, or names no day between the arrival day and sixty days on.
	public static Due parseDue(String bank, String text, LocalDate received) {
		if (bank == null || text == null || received == null) {
			return null;
		}
		String body = text.replace('|', ' ').replaceAll("\\s+", " ").trim();
		if (OTP.matcher(body).find() || COMPLETED.matcher(body).find() || !DUE_NOTICE.matcher(body).find()) {
			return null;
		}
		Matcher total = DUE_TOTAL.matcher(body);
		boolean hasTotal = total.find();
		boolean onCard = DUE_CARD_WORD.matcher(body).find();
		boolean cardBill = onCard && hasTotal && CARD_BILL_WORDS.matcher(body).find();
		if (onCard && !cardBill && !DUE_EMI_WORD.matcher(body).find()) {
			return null;
		}
		Matcher any = AMOUNT.matcher(body);
		BigDecimal amount = hasTotal ? money(total.group(1)) : any.find() ? money(any.group(1)) : null;
		if (amount == null || amount.signum() <= 0) {
			return null;
		}
		String due = dueDayIn(body, received);
		if (due == null) {
			return null;
		}
		Matcher digits = DIGITS.matcher(body);
		String last = digits.find() ? digits.group(1) : "";
		String kind = cardBill ? DUE_CARD : DUE_EMI_WORD.matcher(body).find() ? DUE_EMI : DUE_AUTOPAY;
		String what;
		if (DUE_EMI.equals(kind)) {
			what = "EMI";
		} else if (DUE_CARD.equals(kind)) {
			what = "Credit card bill";
		} else {
			Matcher named = DUE_FOR.matcher(body);
			what = named.find() ? named.group(1).trim() : "Autopay";
		}
		return new Due(bank, kind, amount, last, due, what);
	}

	// The first day in the text from the arrival day to sixty days on (a due date lies ahead, unlike a transaction's day).
	private static String dueDayIn(String body, LocalDate received) {
		Matcher first = DAY_FIRST.matcher(body);
		while (first.find()) {
			String day = ahead(first.group(3), first.group(2), first.group(1), received);
			if (day != null) {
				return day;
			}
		}
		Matcher name = DAY_MONTH_NAME.matcher(body);
		while (name.find()) {
			try {
				LocalDate date = LocalDate.parse(Integer.parseInt(name.group(1)) + " " + capital(name.group(2)) + " " + year(name.group(3)), MONTH_NAME);
				if (!date.isBefore(received) && !date.isAfter(received.plusDays(DUE_AHEAD_DAYS))) {
					return date.toString();
				}
			} catch (DateTimeParseException | NumberFormatException e) {
				// not a date: look at the next one
			}
		}
		return null;
	}

	private static String ahead(String year, String month, String day, LocalDate received) {
		try {
			LocalDate date = LocalDate.of(Integer.parseInt(year(year)), Integer.parseInt(month), Integer.parseInt(day));
			return date.isBefore(received) || date.isAfter(received.plusDays(DUE_AHEAD_DAYS)) ? null : date.toString();
		} catch (java.time.DateTimeException | NumberFormatException e) {
			return null;
		}
	}

	// The balance the text states after the transaction ("Avl Bal Rs 1,234.56", "Available balance: INR 500"); a card's available limit is not a balance.
	private static final Pattern BALANCE = Pattern.compile("\\b(?:avl\\.?|avail(?:able)?\\.?|avbl\\.?|a/c|account|closing|current)?\\s*bal(?:ance)?\\.?\\s*(?:is|:|-)?\\s*(?:Rs\\.?|INR|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)",
			Pattern.CASE_INSENSITIVE);

	// The sender name (VM-HDFCBK-S, AX-SLICEB-S, JX-SLCBNK-S, JM-UNTBNK-S ...) holds one of these letters; the right side is the bank name used on accounts.
	private static final List<String[]> BANKS = List.of(new String[] { "HDFC", "HDFC" }, new String[] { "SLICE", "slice" }, new String[] { "SLCBNK", "slice" }, new String[] { "UNTBNK", "Unity Bank" });

	private static final Pattern NOT_A_TRANSACTION = Pattern.compile("\\botp\\b|one[- ]time|verification|will be debited|has been requested|requested|reminder|payment due|is due|due (?:on|by|date)",
			Pattern.CASE_INSENSITIVE);
	// An autopay or e-mandate notice is not a transaction, unless it says the payment went through ("Successfully paid Rs. 199 ... via UPI AutoPay").
	private static final Pattern MANDATE_WORDS = Pattern.compile("e-?mandate|auto-?pay", Pattern.CASE_INSENSITIVE);
	private static final Pattern COMPLETED = Pattern.compile("\\bsuccessfully (?:paid|debited|charged)\\b|\\bhas been (?:debited|paid|charged)\\b", Pattern.CASE_INSENSITIVE);
	private static final Pattern AMOUNT = Pattern.compile("(?:Rs\\.?|INR|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)", Pattern.CASE_INSENSITIVE);
	// A card bill paid: "Repayment of Rs.20,000 received for the slice credit card". It is a transfer into the card, not income.
	private static final Pattern CARD_REPAYMENT = Pattern.compile("\\brepayment\\b.{0,60}\\bcard\\b", Pattern.CASE_INSENSITIVE);
	private static final Pattern CARD_BILL_PAID = Pattern.compile("\\b(?:credit\\s*card\\s*(?:repayment|bill\\s*payment|payment)|repayment\\s+of\\s+(?:the\\s+)?credit\\s*card)\\b", Pattern.CASE_INSENSITIVE);
	private static final Pattern CREDIT = Pattern.compile("credited|received|deposited|refund", Pattern.CASE_INSENSITIVE);
	private static final Pattern DEBIT = Pattern.compile("debited|spent|\\bsent\\b|withdrawn|\\bpaid\\b|purchase", Pattern.CASE_INSENSITIVE);
	private static final Pattern DIGITS = Pattern.compile("(?:a/c|acct|account|card)(?:\\s*(?:no\\.?|number))?(?:\\s*ending(?:\\s*(?:with|in))?)?\\s*[:\\-]?\\s*(?:[xX*•]*)(\\d{4})\\b", Pattern.CASE_INSENSITIVE);
	private static final Pattern DAY_FIRST = Pattern.compile("\\b(\\d{1,2})[-/](\\d{1,2})[-/](\\d{4}|\\d{2})\\b");
	private static final Pattern DAY_MONTH_NAME = Pattern.compile("\\b(\\d{1,2})[- ]([A-Za-z]{3})[- ,]*(\\d{4}|\\d{2})\\b");
	private static final Pattern ISO = Pattern.compile("\\b(\\d{4})-(\\d{2})-(\\d{2})\\b");
	private static final String STOP = "(?=\\s+(?:on|ref|upi|via|using|txn|avl|bal|not you|if not|call|info)\\b|\\s*[.(\\n]|\\s+\\d{1,2}[-/]|$)";
	private static final Pattern DUE_FOR = Pattern.compile("\\b(?:for|towards|to)\\s+(?:your\\s+)?(.{2,60}?)" + STOP, Pattern.CASE_INSENSITIVE);
	private static final Pattern PARTY_DEBIT = Pattern.compile("\\b(?:to|at|towards)\\s+(?:VPA\\s+)?(.{2,80}?)" + STOP, Pattern.CASE_INSENSITIVE);
	private static final Pattern PARTY_CREDIT = Pattern.compile("\\b(?:from|by)\\s+(?:VPA\\s+)?(.{2,80}?)" + STOP, Pattern.CASE_INSENSITIVE);
	private static final DateTimeFormatter MONTH_NAME = DateTimeFormatter.ofPattern("d MMM uuuu", Locale.ENGLISH);

	private SmsAlertParser() {
	}

	// The bank name for a sender, or null when the sender is not one we read.
	public static String bankOf(String sender) {
		if (sender == null) {
			return null;
		}
		String upper = sender.toUpperCase(Locale.ROOT);
		for (String[] bank : BANKS) {
			if (upper.contains(bank[0])) {
				return bank[1];
			}
		}
		return null;
	}

	// received is the day the SMS arrived: the date to use when the text has none, and what a date in the text is checked against.
	public static Alert parse(String sender, String text, LocalDate received) {
		return parseAs(bankOf(sender), text, received);
	}

	// The same reader with the bank already known (from the shared sender names); a null bank is a sender we do not read.
	public static Alert parseAs(String bank, String text, LocalDate received) {
		if (bank == null || text == null || received == null) {
			return null;
		}
		String body = text.replace('|', ' ').replaceAll("\\s+", " ").trim();
		if (NOT_A_TRANSACTION.matcher(body).find() || (MANDATE_WORDS.matcher(body).find() && !COMPLETED.matcher(body).find())) {
			return null;
		}
		Matcher stated = BALANCE.matcher(body);
		BigDecimal balance = stated.find() ? money(stated.group(1)) : null;
		Matcher amount = AMOUNT.matcher(body);
		boolean credit = CREDIT.matcher(body).find();
		boolean debit = DEBIT.matcher(body).find();
		// The transaction amount is the first amount that is not the stated balance.
		boolean found = amount.find();
		if (found && balance != null && amount.start() >= stated.start() && amount.end() <= stated.end()) {
			found = amount.find();
		}
		if (!found || (!credit && !debit)) {
			return null;
		}
		BigDecimal value = money(amount.group(1));
		if (value == null || value.signum() <= 0) {
			return null;
		}
		if (credit && !debit && CARD_REPAYMENT.matcher(body).find()) {
			Matcher card = DIGITS.matcher(body);
			String day = dayIn(body, received);
			return new Alert(bank, TRANSFER, value, card.find() ? card.group(1) : "", day == null ? received.toString() : day, "Card repayment", true, null);
		}
		boolean both = credit && debit;
		boolean income = credit && (!debit || indexOf(CREDIT, body) < indexOf(DEBIT, body));
		Matcher digits = DIGITS.matcher(body);
		String last = digits.find() ? digits.group(1) : "";
		String day = dayIn(body, received);
		String party = party(body, income);
		String kind = income ? BankAlertParser.INCOME : CARD_BILL_PAID.matcher(body).find() ? LIABILITY : BankAlertParser.EXPENSE;
		boolean sure = !both && !last.isEmpty() && day != null && party != null;
		return new Alert(bank, kind, value, last, day == null ? received.toString() : day, party == null ? "" : party, sure, balance);
	}

	private static int indexOf(Pattern pattern, String body) {
		Matcher matcher = pattern.matcher(body);
		return matcher.find() ? matcher.start() : Integer.MAX_VALUE;
	}

	private static String party(String body, boolean income) {
		Matcher matcher = (income ? PARTY_CREDIT : PARTY_DEBIT).matcher(body);
		if (!matcher.find()) {
			return null;
		}
		String name = matcher.group(1).trim();
		return name.isEmpty() ? null : name;
	}

	// The first date in the text that is a real day no more than a year before the SMS arrived and not after it; null when there is none.
	private static String dayIn(String body, LocalDate received) {
		Matcher iso = ISO.matcher(body);
		if (iso.find()) {
			String day = valid(iso.group(1), iso.group(2), iso.group(3), received);
			if (day != null) {
				return day;
			}
		}
		Matcher first = DAY_FIRST.matcher(body);
		while (first.find()) {
			String day = valid(year(first.group(3)), first.group(2), first.group(1), received);
			if (day != null) {
				return day;
			}
		}
		Matcher name = DAY_MONTH_NAME.matcher(body);
		while (name.find()) {
			try {
				String text = Integer.parseInt(name.group(1)) + " " + capital(name.group(2)) + " " + year(name.group(3));
				String day = valid(LocalDate.parse(text, MONTH_NAME), received);
				if (day != null) {
					return day;
				}
			} catch (DateTimeParseException | NumberFormatException e) {
				// not a date: look at the next one
			}
		}
		return null;
	}

	private static String year(String text) {
		return text.length() == 2 ? "20" + text : text;
	}

	private static String capital(String word) {
		return word.substring(0, 1).toUpperCase(Locale.ROOT) + word.substring(1).toLowerCase(Locale.ROOT);
	}

	private static String valid(String year, String month, String day, LocalDate received) {
		try {
			return valid(LocalDate.of(Integer.parseInt(year), Integer.parseInt(month), Integer.parseInt(day)), received);
		} catch (java.time.DateTimeException | NumberFormatException e) {
			return null;
		}
	}

	private static String valid(LocalDate date, LocalDate received) {
		return date.isAfter(received) || date.isBefore(received.minusYears(1)) ? null : date.toString();
	}

	private static BigDecimal money(String text) {
		try {
			return new BigDecimal(text.replace(",", ""));
		} catch (NumberFormatException e) {
			return null;
		}
	}
}
