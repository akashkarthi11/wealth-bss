package com.wealth.bss.config;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Reads one bank alert mail (its sender and text) into a transaction. Only the alert wordings below are known (HDFC UPI debit and credit card debit, slice debit, slice credit card spend,
// slice UPI and NEFT credit); anything else is not an alert and gives null. A balance is returned only when the alert itself states it (slice UPI credit: Avl. Bal.).
public final class BankAlertParser {

	public static final String EXPENSE = "expense";
	public static final String INCOME = "income";

	// kind is expense (money out) or income (money in); lastDigits are the last four of the account or card; date is yyyy-MM-dd; party is the payee, merchant or sender.
	public record Alert(String bank, String kind, BigDecimal amount, String lastDigits, String date, String party, BigDecimal balance) {
	}

	private static final String AMOUNT = "([\\d,]+(?:\\.\\d{1,2})?)";
	private static final int FLAGS = Pattern.CASE_INSENSITIVE;
	private static final DateTimeFormatter DAY_MONTH_YEAR = DateTimeFormatter.ofPattern("dd-MM-yy", Locale.ENGLISH);
	private static final DateTimeFormatter DAY_MON_YEAR = DateTimeFormatter.ofPattern("dd-MMM-yy", Locale.ENGLISH);
	private static final DateTimeFormatter CARD_DATE = DateTimeFormatter.ofPattern("d MMM, yyyy", Locale.ENGLISH);

	private static final Pattern HDFC_UPI = Pattern.compile("Rs\\.?\\s?" + AMOUNT + " is debited from your account ending (\\d{4}) towards (.+?) on (\\d{2}-\\d{2}-\\d{2})\\b", FLAGS);
	private static final Pattern HDFC_CARD = Pattern.compile("Rs\\.?\\s?" + AMOUNT + " (?:is|has been) debited from your HDFC Bank Credit Card ending (\\d{4}) towards (.+?) on (\\d{1,2} [A-Za-z]{3}, \\d{4})", FLAGS);
	private static final Pattern SLICE_DEBIT = Pattern.compile("₹\\s?" + AMOUNT + " (?:debited from|spent on) your slice (?:bank account|account|a/c|credit card) xx(\\d{4}) via \\w+\\.? Transaction date (\\d{2}-[A-Za-z]{3}-\\d{2}) To (.+?) RRN", FLAGS);
	private static final Pattern SLICE_UPI_CREDIT =Pattern.compile("received ₹\\s?" + AMOUNT + " via UPI in your slice bank account xx(\\d{4})\\. Avl\\. Bal\\. ₹\\s?" + AMOUNT
			+ " Transaction date (\\d{2}-[A-Za-z]{3}-\\d{2}) From (.+?) RRN", FLAGS);
	private static final Pattern SLICE_NEFT_CREDIT = Pattern.compile("received ₹\\s?" + AMOUNT + " via NEFT in your slice bank a/c xx(\\d{4})!? Transaction Date (\\d{2}-[A-Za-z]{3}-\\d{2}) Sender Name (.+?) NEFT Ref", FLAGS);

	private BankAlertParser() {
	}

	// The senders whose mails are read at all, as the part of the From address that names them.
	public static final List<String> SENDERS = List.of("hdfcbank", "slice.bank.in");

	// Other Indian banks: sender domain (the address ends with it) and the bank name shown. Their alerts are read by the general reader below.
	public static final Map<String, String> BANK_DOMAINS = bankDomains();

	private static Map<String, String> bankDomains() {
		String[][] rows = { { "ICICI", "icicibank.com" }, { "SBI", "sbi.co.in", "sbi.bank.in" }, { "SBI Card", "sbicard.com" },
				{ "Axis", "axisbank.com", "axis.bank.in", "axisbank.co.in" }, { "Kotak", "kotak.com", "kotak.bank.in" }, { "YES", "yesbank.in", "yes.bank.in" },
				{ "IDFC FIRST", "idfcfirstbank.com", "idfcfirst.bank.in" }, { "IndusInd", "indusind.com", "indusind.bank.in" }, { "PNB", "pnb.co.in", "pnb.bank.in" },
				{ "Bank of Baroda", "bankofbaroda.com", "bankofbaroda.co.in", "bob.bank.in" }, { "Canara", "canarabank.com", "canarabank.bank.in" },
				{ "Union Bank", "unionbankofindia.co.in", "unionbank.bank.in" }, { "Bank of India", "bankofindia.co.in", "boi.bank.in" },
				{ "Federal", "federalbank.co.in", "federal.bank.in" }, { "RBL", "rblbank.com", "rbl.bank.in" }, { "AU", "aubank.in", "au.bank.in" },
				{ "Bandhan", "bandhanbank.com", "bandhan.bank.in" }, { "IDBI", "idbibank.in", "idbi.bank.in" }, { "Indian Bank", "indianbank.co.in", "indianbank.bank.in" },
				{ "Central Bank", "centralbank.co.in" }, { "UCO", "ucobank.com" }, { "Bank of Maharashtra", "bankofmaharashtra.in" }, { "South Indian", "southindianbank.com" },
				{ "Karur Vysya", "kvb.co.in" }, { "City Union", "cityunionbank.com" }, { "DCB", "dcbbank.com" }, { "TMB", "tmb.in" }, { "CSB", "csb.co.in" },
				{ "J&K Bank", "jkbank.com" }, { "Paytm Bank", "paytmbank.com" }, { "Airtel Bank", "airtelbank.com" }, { "Equitas", "equitasbank.com" },
				{ "Ujjivan", "ujjivansfb.in" }, { "Unity Bank", "unitybank.co.in", "unity.bank.in" }, { "Jupiter", "jupiter.money" }, { "Fi", "fi.money" }, { "HSBC", "hsbc.co.in" }, { "Citi", "citi.com" },
				{ "Standard Chartered", "sc.com" }, { "Amex", "americanexpress.com" }, { "Dhanlaxmi", "dhanbank.com" }, { "Nainital", "nainitalbank.co.in" },
				{ "Suryoday", "suryodaybank.com" }, { "Utkarsh", "utkarsh.bank" }, { "Jana", "janabank.com" }, { "ESAF", "esafbank.com" }, { "Capital", "capitalbank.co.in" },
				{ "Fincare", "fincarebank.com" }, { "Shivalik", "shivalikbank.com" }, { "India Post Payments Bank", "ippbonline.in" }, { "NSDL Payments Bank", "nsdlbank.com" },
				{ "Jio Payments Bank", "jiopaymentsbank.com" }, { "Punjab & Sind", "psb.co.in" }, { "DBS", "dbs.com" }, { "Karnataka Bank", "ktkbank.com" }, { "Deutsche", "db.com" } };
		Map<String, String> out = new LinkedHashMap<>();
		for (String[] row : rows) {
			for (int i = 1; i < row.length; i++) {
				out.put(row[i], row[0]);
			}
		}
		return out;
	}

	private static final Pattern AMOUNT_ANY = Pattern.compile("(?:rs\\.?|inr|₹)\\s?" + AMOUNT, FLAGS);
	private static final Pattern BALANCE_WORDS = Pattern.compile("(?:bal(?:ance)?|limit|avl|avail(?:able)?|outstanding|due|minimum)\\W{0,12}(?:is\\W{0,3})?$", FLAGS);
	private static final Pattern OUT_WORD = Pattern.compile("\\b(debited|spent|withdrawn|paid|purchase[ds]?|sent|transferred)\\b", FLAGS);
	private static final Pattern IN_WORD = Pattern.compile("\\b(credited|received|deposited|refund(?:ed)?)\\b", FLAGS);
	// Mails that mention money but are not a posted transaction.
	private static final Pattern NOT_A_POSTING = Pattern.compile("\\b(?:(?:your|the|use|enter)\\s+(?:otp|one[- ]time)|otp\\s+(?:is|for|to)|is\\s+(?:your\\s+)?otp|failed|declined|unsuccessful|insufficient|will be debited|to be debited|mandate|due date|minimum due|reward points)\\b", FLAGS);
	private static final Pattern DIGITS = Pattern.compile("(?:a/c|acct|account|card|ac)\\W{0,12}(?:no\\.?|number|ending(?: with| in)?)?\\W{0,6}[xX*]*\\s?(\\d{4})\\b|ending (?:with |in )?[xX*]*(\\d{4})\\b", FLAGS);
	private static final Pattern PARTY = Pattern.compile("\\b(?:towards|trf to|to|at|from|by)\\s+(?:VPA\\s+)?(.+?)(?=\\s+(?:on|via|ref|upi|rrn|info|avl|bal|using|through|dated)\\b|[.;(]|\\s\\d{1,2}[-/ ]|$)", FLAGS);
	// The bank's own transaction line, "Transaction Info: UPI/P2A/204701532317/NAME" (Axis), up to the help text or the end of the sentence.
	private static final Pattern INFO = Pattern.compile("\\binfo\\s*:\\s*(.+?)(?=\\s+(?:if (?:this|the|you|not)|feel free|for any|always open|please|to block|not you|call us|regards|avl|available)\\b|(?<!\\b(?:mr|mrs|ms|dr))\\.(?:\\s|$)|$)", FLAGS);
	// Parts of that line which are not a name: the kind of payment and its reference number.
	private static final Pattern INFO_CODE = Pattern.compile("(?:UPI|P2A|P2M|P2P|IMPS|NEFT|RTGS|ACH|POS|ECOM|\\S*\\d{5,}\\S*)", FLAGS);
	// Where the help text of an alert starts; a name is never taken from it ("initiated by you: To block UPI").
	private static final Pattern HELP_TEXT = Pattern.compile("\\b(?:if (?:this|the) transaction|if not (?:done|initiated)|if you (?:have|did) not|not (?:done|initiated) by you|feel free to|to block|to report|call us)\\b", FLAGS);
	private static final Pattern BALANCE_AFTER = Pattern.compile("(?:avl\\.?|available)\\s*bal(?:ance)?\\W{0,12}(?:rs\\.?|inr|₹)\\s?" + AMOUNT, FLAGS);
	private static final String[][] DATE_FORMATS = { { "\\b(\\d{2}-\\d{2}-\\d{4})\\b", "dd-MM-yyyy" }, { "\\b(\\d{2}/\\d{2}/\\d{4})\\b", "dd/MM/yyyy" },
			{ "\\b(\\d{2}-[A-Za-z]{3}-\\d{4})\\b", "dd-MMM-yyyy" }, { "\\b(\\d{2}-[A-Za-z]{3}-\\d{2})\\b", "dd-MMM-yy" }, { "\\b(\\d{1,2} [A-Za-z]{3},? \\d{4})\\b", "d MMM yyyy" },
			{ "\\b(\\d{2}-\\d{2}-\\d{2})\\b", "dd-MM-yy" }, { "\\b(\\d{2}/\\d{2}/\\d{2})\\b", "dd/MM/yy" } };

	public static Alert parse(String from, String text) {
		return parse(from, text, null);
	}

	// fallbackDay (yyyy-MM-dd, the day the mail arrived) is used by the general reader when the alert states no date.
	public static Alert parse(String from, String text, String fallbackDay) {
		if (from == null || text == null) {
			return null;
		}
		String sender = from.toLowerCase(Locale.ROOT);
		String body = text.replace('|', ' ').replaceAll("\\s+", " ");
		if (sender.contains("hdfcbank")) {
			Alert known = hdfc(body);
			return known != null ? known : general("HDFC", body, fallbackDay);
		}
		if (sender.contains("slice.bank.in")) {
			Alert known = slice(body);
			return known != null ? known : general("slice", body, fallbackDay);
		}
		String bank = bankOf(sender);
		return bank == null ? null : general(bank, body, fallbackDay);
	}

	private static String bankOf(String sender) {
		Matcher address = Pattern.compile("@([a-z0-9.\\-]+)").matcher(sender);
		if (!address.find()) {
			return null;
		}
		String domain = address.group(1);
		for (Map.Entry<String, String> bank : BANK_DOMAINS.entrySet()) {
			if (domain.equals(bank.getKey()) || domain.endsWith("." + bank.getKey())) {
				return bank.getValue();
			}
		}
		// Every bank now has an address under bank.in (RBI): any such sender is a bank, named by the label before bank.in.
		Matcher rbi = Pattern.compile("(?:^|\\.)([a-z0-9\\-]+)\\.bank\\.in$").matcher(domain);
		return rbi.find() ? rbi.group(1).toUpperCase(Locale.ROOT) : null;
	}

	// Any other alert wording: one posted debit or credit, read by its words. Needs a rupee amount that is not a balance and a clear direction; without them it is not read.
	private static Alert general(String bank, String body, String fallbackDay) {
		if (NOT_A_POSTING.matcher(body).find()) {
			return null;
		}
		Matcher money = AMOUNT_ANY.matcher(body);
		BigDecimal amount = null;
		int at = -1;
		while (money.find()) {
			if (!BALANCE_WORDS.matcher(body.substring(Math.max(0, money.start() - 25), money.start())).find()) {
				amount = money(money.group(1));
				at = money.start();
				break;
			}
		}
		if (amount == null || amount.signum() <= 0) {
			return null;
		}
		int out = nearest(OUT_WORD.matcher(body), at);
		int in = nearest(IN_WORD.matcher(body), at);
		if (out == Integer.MAX_VALUE && in == Integer.MAX_VALUE) {
			return null;
		}
		String kind = in < out ? INCOME : EXPENSE;
		Matcher digits = DIGITS.matcher(body);
		String last = digits.find() ? (digits.group(1) != null ? digits.group(1) : digits.group(2)) : "";
		String date = dateIn(body);
		if (date == null) {
			date = fallbackDay;
		}
		String party = partyIn(body.substring(Math.min(body.length(), at)));
		Matcher bal = BALANCE_AFTER.matcher(body);
		BigDecimal balance = bal.find() ? money(bal.group(1)) : null;
		return build(bank, kind, amount.toPlainString(), last, date, party.isBlank() ? bank + " alert" : party, balance);
	}

	// The other side of the payment: the name in the bank's transaction line when there is one, else the words before the help text. Empty when neither gives a name.
	private static String partyIn(String text) {
		Matcher info = INFO.matcher(text);
		if (info.find()) {
			for (String part : info.group(1).split("/")) {
				if (!part.isBlank() && !INFO_CODE.matcher(part.trim()).matches()) {
					return part.trim();
				}
			}
		}
		Matcher help = HELP_TEXT.matcher(text);
		Matcher who = PARTY.matcher(help.find() ? text.substring(0, help.start()) : text);
		return who.find() ? who.group(1).trim() : "";
	}

	private static int nearest(Matcher words, int at) {
		int best = Integer.MAX_VALUE;
		while (words.find()) {
			best = Math.min(best, Math.abs(words.start() - at));
		}
		return best;
	}

	private static String dateIn(String body) {
		for (String[] pattern : DATE_FORMATS) {
			Matcher found = Pattern.compile(pattern[0]).matcher(body);
			if (found.find()) {
				String day = day(found.group(1).replace(",", ""), DateTimeFormatter.ofPattern(pattern[1], Locale.ENGLISH));
				if (day != null) {
					return day;
				}
			}
		}
		return null;
	}

	private static Alert hdfc(String body) {
		Matcher upi = HDFC_UPI.matcher(body);
		if (upi.find()) {
			return build("HDFC", EXPENSE, upi.group(1), upi.group(2), day(upi.group(4), DAY_MONTH_YEAR), upi.group(3), null);
		}
		Matcher card = HDFC_CARD.matcher(body);
		if (card.find()) {
			return build("HDFC", EXPENSE, card.group(1), card.group(2), day(card.group(4), CARD_DATE), card.group(3), null);
		}
		return null;
	}

	private static Alert slice(String body) {
		Matcher debit = SLICE_DEBIT.matcher(body);
		if (debit.find()) {
			return build("slice", EXPENSE, debit.group(1), debit.group(2), day(debit.group(3), DAY_MON_YEAR), debit.group(4), null);
		}
		Matcher upi = SLICE_UPI_CREDIT.matcher(body);
		if (upi.find()) {
			return build("slice", INCOME, upi.group(1), upi.group(2), day(upi.group(4), DAY_MON_YEAR), upi.group(5), money(upi.group(3)));
		}
		Matcher neft = SLICE_NEFT_CREDIT.matcher(body);
		if (neft.find()) {
			return build("slice", INCOME, neft.group(1), neft.group(2), day(neft.group(3), DAY_MON_YEAR), neft.group(4), null);
		}
		return null;
	}

	private static Alert build(String bank, String kind, String amount, String lastDigits, String date, String party, BigDecimal balance) {
		BigDecimal value = money(amount);
		return date == null || value == null || value.signum() <= 0 ? null : new Alert(bank, kind, value, lastDigits, date, party.trim(), balance);
	}

	private static BigDecimal money(String text) {
		try {
			return new BigDecimal(text.replace(",", ""));
		} catch (NumberFormatException e) {
			return null;
		}
	}

	// yyyy-MM-dd, or null when the date does not read.
	private static String day(String text, DateTimeFormatter format) {
		try {
			return LocalDate.parse(text, format).toString();
		} catch (DateTimeParseException e) {
			return null;
		}
	}
}
