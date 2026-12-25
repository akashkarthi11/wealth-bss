package com.wealth.bss.config;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.common.logger.KarthiLogger;

// Opens a bank statement PDF in memory (nothing is written to disk) and reads the labelled amounts out of its text. The passwords and the text are never logged.
public final class StatementReader {

	private static final KarthiLogger LOGGER = new KarthiLogger(StatementReader.class);
	public static final int MAX_BYTES = 8_000_000;

	// The labels looked for, in the order shown. The first amount that follows a label is taken; Cr or Dr after it is kept.
	private static final List<String> LABELS = List.of("Closing Balance", "Opening Balance", "Total Amount Due", "Total Dues", "Minimum Amount Due", "Minimum Due",
			"Credit Limit", "Available Credit Limit", "Statement Balance");

	private StatementReader() {
	}

	// The text of the PDF, trying no password first and then each given one; null when none opens it (or the file is not a readable PDF).
	public static String text(byte[] pdf, List<String> passwords) {
		if (pdf == null || pdf.length == 0 || pdf.length > MAX_BYTES) {
			return null;
		}
		List<String> tries = new ArrayList<>();
		tries.add("");
		tries.addAll(passwords);
		for (String password : tries) {
			try (PDDocument document = Loader.loadPDF(pdf, password)) {
				PDFTextStripper stripper = new PDFTextStripper();
				stripper.setSortByPosition(true);
				return stripper.getText(document);
			} catch (IOException e) {
				LOGGER.info("A statement did not open with one password (" + e.getClass().getSimpleName() + ")");
			}
		}
		return null;
	}

	// HDFC credit card statement: the headings come first and the amounts follow in rows, with the rupee sign read as "C". Total amount due after "= ", then minimum due, due
	// date and the total, available and cash limits after "DUE DATE".
	private static final Pattern HDFC_TOTAL_DUE = Pattern.compile("TOTAL AMOUNT DUE.{0,120}?= C([\\d,]+\\.\\d{2})");
	private static final Pattern HDFC_MIN_AND_LIMITS = Pattern.compile("DUE DATE C([\\d,]+(?:\\.\\d{2})?) (\\d{1,2} [A-Za-z]{3}, \\d{4}) C([\\d,]+(?:\\.\\d{2})?) C([\\d,]+(?:\\.\\d{2})?) C([\\d,]+(?:\\.\\d{2})?)");

	private static List<String> hdfcCard(String body) {
		List<String> found = new ArrayList<>();
		Matcher due = HDFC_TOTAL_DUE.matcher(body);
		if (due.find()) {
			found.add("Total Amount Due ₹" + due.group(1));
		}
		Matcher rest = HDFC_MIN_AND_LIMITS.matcher(body);
		if (rest.find()) {
			found.add("Minimum Due ₹" + rest.group(1));
			found.add("Due Date " + rest.group(2));
			found.add("Total Credit Limit ₹" + rest.group(3));
			found.add("Available Credit Limit ₹" + rest.group(4));
		}
		return found;
	}

	private static final ObjectMapper AI_MAPPER = new ObjectMapper();
	private static final Pattern AI_PAN = Pattern.compile("\\b[A-Z]{5}[0-9]{4}[A-Z]\\b");
	private static final Pattern AI_EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
	private static final Pattern AI_LONG_DIGITS = Pattern.compile("(?<![\\d.,])\\d{9,}(?![\\d]|[.,]\\d)");
	private static final Pattern AI_FIGURE = Pattern.compile("^(?:Rs\\.?|INR|₹)?\\s*([\\d,]+\\.\\d{2})(?:\\s*(Cr|Dr))?$", Pattern.CASE_INSENSITIVE);
	private static final Pattern AI_ISO_DAY = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");

	// The statement text made safer to send out: the customer's name (words that start with the saved first letters), PAN, e-mail addresses and long numbers (card, account, phone) are replaced.
	// The merchants, dates and amounts stay, because they are what is read.
	public static String redact(String text, String namePrefix) {
		String safe = AI_EMAIL.matcher(text).replaceAll("[email]");
		safe = AI_PAN.matcher(safe).replaceAll("[pan]");
		safe = AI_LONG_DIGITS.matcher(safe).replaceAll("[number]");
		if (namePrefix != null && namePrefix.length() >= 3) {
			safe = Pattern.compile("(?i)\\b" + Pattern.quote(namePrefix) + "[A-Za-z]*").matcher(safe).replaceAll("[name]");
		}
		return safe;
	}

	// The question for the model: only the individual transactions, as strict JSON.
	public static String aiPrompt(String statementText) {
		return "You read the text of a bank or credit card statement. List every individual transaction in it (a purchase, payment, refund, fee, interest or cashback), one entry each. "
				+ "Do not list summary figures such as totals, limits, balances, minimum due or due dates. "
				+ "Answer with JSON only, in this shape: {\"rows\":[{\"day\":\"YYYY-MM-DD\",\"description\":\"merchant or narration\",\"amount\":123.45,\"direction\":\"debit\"}]}. "
				+ "direction is debit for money spent or paid out, credit for money received (refund, cashback, a payment made to the card). amount is a positive number. "
				+ "Use the statement's own dates, adding the year of the statement when a date has none. Never invent a row; when there is none answer {\"rows\":[]}.\n\nStatement text:\n" + statementText;
	}

	// The model's answer as rows. Anything that is not a valid row is dropped (a date that is not real or is in the future, an amount that is not a positive number of at most two decimals,
	// a direction other than debit or credit); at most AI_ROWS_MAX rows. Every row is marked not sure, so accepting it sends it to the Data quality review instead of saving it directly.
	public static List<Line> aiLines(String json, int max, int descriptionMax) {
		List<Line> rows = new ArrayList<>();
		if (json == null || json.isBlank()) {
			return rows;
		}
		JsonNode root;
		try {
			root = AI_MAPPER.readTree(json.trim().replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", ""));
		} catch (IOException e) {
			return rows;
		}
		JsonNode list = root == null ? null : (root.isArray() ? root : root.path("rows"));
		if (list == null || !list.isArray()) {
			return rows;
		}
		for (JsonNode item : list) {
			if (rows.size() >= max) {
				break;
			}
			String day = item.path("day").asText("");
			String description = item.path("description").asText("").replaceAll("\\s+", " ").trim();
			String direction = item.path("direction").asText("").toLowerCase(Locale.ROOT);
			BigDecimal amount = aiAmount(item.path("amount"));
			if (!AI_ISO_DAY.matcher(day).matches() || !validDay(day) || LocalDate.parse(day).isAfter(LocalDate.now().plusDays(1)) || description.isEmpty() || amount == null
					|| !("debit".equals(direction) || "credit".equals(direction))) {
				continue;
			}
			rows.add(new Line(day, null, description.length() > descriptionMax ? description.substring(0, descriptionMax) : description, amount, "debit".equals(direction), false));
		}
		return rows;
	}

	// The headline figures of the model's answer, only the labels this reader knows and only a value that is a rupee amount with two decimals (and Cr or Dr), written the way the fixed reader writes it.
	public static Map<String, String> aiFigures(String json) {
		Map<String, String> figures = new LinkedHashMap<>();
		if (json == null || json.isBlank()) {
			return figures;
		}
		JsonNode root;
		try {
			root = AI_MAPPER.readTree(json.trim().replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", ""));
		} catch (IOException e) {
			return figures;
		}
		JsonNode list = root == null ? null : root.path("figures");
		if (list == null || !list.isObject()) {
			return figures;
		}
		for (String label : LABELS) {
			Matcher match = AI_FIGURE.matcher(list.path(label).asText("").trim());
			if (match.matches()) {
				figures.put(label, "₹" + match.group(1) + (match.group(2) == null ? "" : " " + match.group(2).substring(0, 1).toUpperCase(Locale.ROOT) + match.group(2).substring(1).toLowerCase(Locale.ROOT)));
			}
		}
		return figures;
	}

	private static BigDecimal aiAmount(JsonNode node) {
		try {
			BigDecimal amount = new BigDecimal(node.asText("").replace(",", "").trim());
			if (amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 2) {
				return null;
			}
			return amount.setScale(2, RoundingMode.UNNECESSARY);
		} catch (NumberFormatException | ArithmeticException e) {
			return null;
		}
	}

	// One transaction row of a statement. day is yyyy-MM-dd; debit is money out; sure is false when the row was read by the general rule (a bank layout that is not known).
	// kind is null for an ordinary row (income or expense follows from the direction) and "transfer" for a bank transfer made from a credit card's cash limit, which is neither income nor spending.
	// pair is "card" for a payment made from a bank account to the holder's credit card: the card account gets the matching repayment.
	public record Line(String day, String time, String description, BigDecimal amount, boolean debit, boolean sure, String kind, String pair) {

		public Line(String day, String time, String description, BigDecimal amount, boolean debit, boolean sure, String kind) {
			this(day, time, description, amount, debit, sure, kind, null);
		}

		public Line(String day, String time, String description, BigDecimal amount, boolean debit, boolean sure) {
			this(day, time, description, amount, debit, sure, null, null);
		}

		Line sureCopy() {
			return new Line(day, time, description, amount, debit, true, kind, pair);
		}
	}

	// HDFC credit card row: "23/10/2026| 00:00 5% Swiggy ORNGE CB + C 97.15 l": the date and time, the description, "+" for money in (payments, cashback), the rupee sign read as "C".
	private static final Pattern HDFC_ROW = Pattern.compile("^\\s*(\\d{2})/(\\d{2})/(\\d{4})\\|\\s*(\\d{2}:\\d{2})\\s+(.+?)\\s+(\\+\\s+)?C\\s*([\\d,]+\\.\\d{2})(?:\\s+l)?\\s*$");
	// The bill payments among the "+" rows: "BPPY CC PAYMENT ...", "BPPY PYMT ...", "CREDIT CARD PAYMENTNet Banking ...". Cashback and refunds stay income.
	private static final Pattern HDFC_BILL_PAYMENT = Pattern.compile("^(?:(?:BPPY\\s+)?CC PAYMENT\\b|BPPY\\s+PYMT\\b|CREDIT CARD PAYMENT)", Pattern.CASE_INSENSITIVE);
	// The general rule: a row that starts with a date and ends with an amount (with Cr or Dr when the bank prints it).
	private static final Pattern GENERAL_ROW = Pattern.compile("^\\s*(\\d{2}[/-]\\d{2}[/-]\\d{4}|\\d{2}-[A-Za-z]{3}-\\d{2,4}|\\d{1,2} [A-Za-z]{3},? \\d{4})\\s+(.+?)\\s+(?:Rs\\.?|INR|₹)?\\s*([\\d,]+\\.\\d{2})\\s*(Cr|Dr|CR|DR)?\\s*$");
	private static final List<DateTimeFormatter> GENERAL_DATES = List.of(DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ENGLISH), DateTimeFormatter.ofPattern("dd-MM-uuuu", Locale.ENGLISH),
			DateTimeFormatter.ofPattern("dd-MMM-uuuu", Locale.ENGLISH), DateTimeFormatter.ofPattern("dd-MMM-uu", Locale.ENGLISH), DateTimeFormatter.ofPattern("d MMM, uuuu", Locale.ENGLISH),
			DateTimeFormatter.ofPattern("d MMM uuuu", Locale.ENGLISH));

	// slice credit card layout: a "Statement summary" with Spends, Refunds & repayments and Cashback totals, then sections of "merchant ₹amount" lines, each followed by its date ("20 Oct '26 • UPI"),
	// sometimes with a one letter avatar line between them. Spends are debits; refunds, repayments and cashback are credits.
	private static final Pattern SLICE_AMOUNT_LINE = Pattern.compile("^(.+?)\\s*₹\\s*([\\d,]+(?:\\.\\d{1,2})?)$");
	private static final Pattern SLICE_DATE = Pattern.compile("^(\\d{1,2}) ([A-Za-z]{3}) '(\\d{2})(?:\\s*[•·].*)?$");
	// The same statement can carry card spends and bank transfers (money moved from the card's cash limit to a bank account), and charges (interest, surcharge, fees) when there are any: all money out of the card.
	private static final Pattern SLICE_SECTION = Pattern.compile("^(Spends|Bank transfers|Interest|Surcharge|Flat fee|Late fee|Foreclosure charge|Refunds & repayments|Cashback)$");
	private static final List<String> SLICE_CREDIT_SECTIONS = List.of("Refunds & repayments", "Cashback");
	private static final Pattern SLICE_END = Pattern.compile("^(GST details|Glossary|Payment obligations)$");
	private static final Pattern SLICE_AVATAR = Pattern.compile("^\\S$");

	// The rows of a slice statement, read from its own layout and checked against the totals its summary prints: when the debit rows add up to Spends and the credit rows to Refunds & repayments plus
	// Cashback the rows are sure, otherwise they are returned not sure. Empty when the text is not this layout.
	static List<Line> sliceLines(String text) {
		List<Line> rows = new ArrayList<>();
		String[] lines = text.split("\\R");
		Map<String, BigDecimal> printed = new LinkedHashMap<>();
		boolean summary = false;
		String section = null;
		BigDecimal debit = BigDecimal.ZERO;
		BigDecimal credit = BigDecimal.ZERO;
		for (int i = 0; i < lines.length; i++) {
			String line = lines[i].trim();
			if (line.equals("Statement summary")) {
				summary = true;
				continue;
			}
			if (SLICE_SECTION.matcher(line).matches()) {
				section = line;
				summary = false;
				continue;
			}
			if (SLICE_END.matcher(line).matches()) {
				section = null;
				if (line.equals("Glossary")) {
					break;
				}
				continue;
			}
			Matcher amountLine = SLICE_AMOUNT_LINE.matcher(line);
			if (!amountLine.matches()) {
				continue;
			}
			BigDecimal amount = number(amountLine.group(2));
			if (summary && amount != null) {
				printed.putIfAbsent(amountLine.group(1).trim(), amount);
				continue;
			}
			if (section == null || amount == null || amount.signum() <= 0) {
				continue;
			}
			Matcher date = null;
			for (int j = i + 1; j < Math.min(lines.length, i + 3); j++) {
				String next = lines[j].trim();
				if (SLICE_AVATAR.matcher(next).matches()) {
					continue;
				}
				date = SLICE_DATE.matcher(next);
				break;
			}
			if (date == null || !date.matches()) {
				continue;
			}
			String day = sliceDay(date.group(1), date.group(2), date.group(3));
			if (day == null) {
				continue;
			}
			boolean isDebit = !SLICE_CREDIT_SECTIONS.contains(section);
			String name = amountLine.group(1).trim();
			boolean repayment = section.equals("Refunds & repayments") && name.startsWith("Repayment");
			rows.add(new Line(day, null, name, amount.setScale(2, RoundingMode.HALF_UP), isDebit, false, section.equals("Bank transfers") || repayment ? "transfer" : null));
			if (isDebit) {
				debit = debit.add(amount);
			} else {
				credit = credit.add(amount);
			}
		}
		BigDecimal out = BigDecimal.ZERO;
		BigDecimal back = BigDecimal.ZERO;
		for (Map.Entry<String, BigDecimal> total : printed.entrySet()) {
			if (SLICE_CREDIT_SECTIONS.contains(total.getKey())) {
				back = back.add(total.getValue());
			} else if (SLICE_SECTION.matcher(total.getKey()).matches()) {
				out = out.add(total.getValue());
			}
		}
		boolean sure = !rows.isEmpty() && printed.containsKey("Spends") && debit.compareTo(out) == 0 && credit.compareTo(back) == 0;
		if (!sure) {
			return rows;
		}
		List<Line> checked = new ArrayList<>();
		for (Line row : rows) {
			checked.add(row.sureCopy());
		}
		return checked;
	}

	private static String sliceDay(String day, String month, String year) {
		try {
			return LocalDate.parse(day + " " + month + " 20" + year, DateTimeFormatter.ofPattern("d MMM uuuu", Locale.ENGLISH)).toString();
		} catch (DateTimeParseException e) {
			return null;
		}
	}

	// slice savings account layout: a summary line "Opening balance, Total credits, Interest earned, Total debits, Closing balance" (five rupee amounts), then rows "DD Mon 'YY details ref ±₹amount ₹balance"
	// whose details can wrap onto the next lines. Reading stops at the atoms (their own tables); the savings side of a round up is already in the rows.
	private static final Pattern SAVINGS_HEADER = Pattern.compile("^DATE DETAILS REF NO\\. AMOUNT BALANCE$");
	private static final Pattern SAVINGS_ROW = Pattern.compile("^(\\d{1,2}) ([A-Za-z]{3}) '(\\d{2}) (.+?) (\\d{8,}(?:_\\d+)?) (-?)₹([\\d,]+(?:\\.\\d+)?) ₹([\\d,]+(?:\\.\\d+)?)$");
	private static final Pattern SAVINGS_SUMMARY = Pattern.compile("^₹[\\d,]+(?:\\.\\d+)?(?: ₹[\\d,]+(?:\\.\\d+)?){4}$");
	private static final Pattern SAVINGS_NOISE = Pattern.compile("^(Need help\\?.*|For grievance.*|\\d{1,2} [A-Za-z]{3} '\\d{2} - \\d{1,2} [A-Za-z]{3} '\\d{2}|\\d+/\\d+|Generated on.*)$");
	private static final Pattern SAVINGS_ATOM = Pattern.compile("^.+ atom$");
	private static final Pattern SAVINGS_HOLDER = Pattern.compile("^(?:Mr|Mrs|Ms|Mx|Dr)\\.? (.+)$");
	private static final Pattern SAVINGS_UPI = Pattern.compile("^UPI-(Debit|Credit)-\\d+-(.+?)-[A-Za-z]{4}0[A-Za-z0-9]{6}-.*$");

	private static List<BigDecimal> savingsSummary(String[] lines) {
		for (int i = 0; i < lines.length; i++) {
			if (lines[i].trim().startsWith("Opening balance Total credits Interest earned Total debits Closing balance")) {
				for (int j = i + 1; j < Math.min(lines.length, i + 4); j++) {
					if (SAVINGS_SUMMARY.matcher(lines[j].trim()).matches()) {
						List<BigDecimal> amounts = new ArrayList<>();
						for (String part : lines[j].trim().split(" ")) {
							amounts.add(number(part.replace("₹", "")));
						}
						return amounts.contains(null) ? null : amounts;
					}
				}
			}
		}
		return null;
	}

	private static String savingsDescription(String details) {
		String joined = details.replace("​", "").trim();
		Matcher upi = SAVINGS_UPI.matcher(joined);
		if (upi.matches()) {
			return (upi.group(1).equals("Debit") ? "UPI to " : "UPI from ") + upi.group(2).trim();
		}
		return joined;
	}

	// The rows of a slice savings statement, each checked against the balance printed after it: the opening balance plus the signed amounts must reach every printed balance and the closing balance.
	// All rows are sure when that holds from the first row to the last; otherwise they are returned not sure. Account transfers (card payments) and round ups are transfers. Empty when the text is not this layout.
	static List<Line> savingsLines(String text) {
		String[] lines = text.split("\\R");
		List<BigDecimal> summary = savingsSummary(lines);
		List<Line> rows = new ArrayList<>();
		if (summary == null) {
			return rows;
		}
		String holder = savingsHolder(lines);
		List<BigDecimal> balances = new ArrayList<>();
		List<BigDecimal> signed = new ArrayList<>();
		StringBuilder details = null;
		String day = null;
		boolean debit = false;
		BigDecimal amount = null;
		boolean inTable = false;
		for (String raw : lines) {
			String line = raw.trim();
			if (SAVINGS_HEADER.matcher(line).matches()) {
				inTable = true;
				continue;
			}
			if (!inTable) {
				continue;
			}
			if (SAVINGS_ATOM.matcher(line).matches()) {
				break;
			}
			Matcher row = SAVINGS_ROW.matcher(line);
			if (row.matches()) {
				if (day != null) {
					rows.add(savingsRow(day, details.toString(), amount, debit, holder));
				}
				day = sliceDay(row.group(1), row.group(2), row.group(3));
				details = new StringBuilder(row.group(4));
				debit = !row.group(6).isEmpty();
				amount = number(row.group(7));
				BigDecimal balance = number(row.group(8));
				if (day == null || amount == null || balance == null) {
					return new ArrayList<>();
				}
				signed.add(debit ? amount.negate() : amount);
				balances.add(balance);
			} else if (day != null && !line.isEmpty() && !SAVINGS_NOISE.matcher(line).matches()) {
				details.append(line);
			}
		}
		if (day != null) {
			rows.add(savingsRow(day, details.toString(), amount, debit, holder));
		}
		BigDecimal running = summary.get(0);
		boolean sure = !rows.isEmpty();
		for (int i = 0; i < rows.size(); i++) {
			running = running.add(signed.get(i));
			sure = sure && running.compareTo(balances.get(i)) == 0;
		}
		sure = sure && running.compareTo(summary.get(4)) == 0;
		if (!sure) {
			return rows;
		}
		List<Line> checked = new ArrayList<>();
		for (Line row : rows) {
			checked.add(row.sureCopy());
		}
		return checked;
	}

	private static String savingsHolder(String[] lines) {
		for (String line : lines) {
			Matcher holder = SAVINGS_HOLDER.matcher(line.trim());
			if (holder.matches()) {
				return holder.group(1).replaceAll("\\s+", " ").trim().toUpperCase(Locale.ROOT);
			}
			if (SAVINGS_HEADER.matcher(line.trim()).matches()) {
				break;
			}
		}
		return "";
	}

	// A UPI row whose other party is the account holder (the printed name can be cut short) moves money between the holder's own accounts.
	private static boolean savingsOwnTransfer(String holder, String details) {
		Matcher upi = SAVINGS_UPI.matcher(details.replace("​", "").trim());
		if (holder.isEmpty() || !upi.matches()) {
			return false;
		}
		String other = upi.group(2).replaceAll("\\s+", " ").trim().toUpperCase(Locale.ROOT);
		return other.length() >= 8 && holder.startsWith(other);
	}

	private static Line savingsRow(String day, String details, BigDecimal amount, boolean debit, String holder) {
		boolean transfer = details.startsWith("Account Transfer") || details.startsWith("Round ups") || savingsOwnTransfer(holder, details);
		boolean cardPayment = debit && details.startsWith("Account Transfer-Debit") && details.trim().endsWith("-Payment");
		return new Line(day, null, savingsDescription(details), amount.setScale(2, RoundingMode.HALF_UP), debit, false, transfer ? "transfer" : null, cardPayment ? "card" : null);
	}

	// Every transaction row of the statement, in order. The HDFC card layout is known (sure); the slice layout is read from its sections and checked against its printed totals; any other row that
	// looks like a dated amount is read by the general rule (not sure).
	public static List<Line> lines(String text) {
		List<Line> found = new ArrayList<>();
		if (text == null) {
			return found;
		}
		List<Line> slice = sliceLines(text);
		if (!slice.isEmpty()) {
			return slice;
		}
		List<Line> savings = savingsLines(text);
		if (!savings.isEmpty()) {
			return savings;
		}
		for (String raw : text.split("\\R")) {
			Matcher card = HDFC_ROW.matcher(raw);
			if (card.matches()) {
				BigDecimal amount = number(card.group(7));
				String day = card.group(3) + "-" + card.group(2) + "-" + card.group(1);
				if (amount != null && amount.signum() > 0 && validDay(day)) {
					boolean debit = card.group(6) == null;
					String name = card.group(5).trim();
					boolean billPayment = !debit && HDFC_BILL_PAYMENT.matcher(name).find();
					// The word "payment" makes the card count a transfer as paid, and HDFC sometimes prints only PYMT.
					if (billPayment && !name.toLowerCase(Locale.ROOT).contains("payment")) {
						name = "Card payment " + name;
					}
					found.add(new Line(day, card.group(4), name, amount, debit, true, billPayment ? "transfer" : null));
				}
				continue;
			}
			Matcher general = GENERAL_ROW.matcher(raw);
			if (general.matches()) {
				BigDecimal amount = number(general.group(3));
				String day = generalDay(general.group(1));
				String sign = general.group(4);
				if (amount != null && amount.signum() > 0 && day != null) {
					found.add(new Line(day, "", general.group(2).trim(), amount, sign == null || sign.equalsIgnoreCase("Dr"), false));
				}
			}
		}
		return found;
	}

	private static BigDecimal number(String text) {
		try {
			return new BigDecimal(text.replace(",", ""));
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static boolean validDay(String day) {
		try {
			LocalDate.parse(day);
			return true;
		} catch (DateTimeParseException e) {
			return false;
		}
	}

	private static String generalDay(String text) {
		for (DateTimeFormatter format : GENERAL_DATES) {
			try {
				return LocalDate.parse(text, format).toString();
			} catch (DateTimeParseException e) {
				// try the next layout
			}
		}
		return null;
	}

	private static final Pattern LABEL_AND_VALUE =Pattern.compile("^(.+?) (₹[\\d,]+(?:\\.\\d+)?(?: (?:Cr|Dr))?|\\d{1,2} [A-Za-z]{3}, \\d{4})$");

	// The same figures as label to value ("Closing Balance" to "₹40,000.00 Cr"), in the same order: what is saved for a statement, whatever labels its bank uses.
	public static Map<String, String> figureMap(String text) {
		Map<String, String> map = new LinkedHashMap<>();
		for (String figure : figures(text)) {
			Matcher match = LABEL_AND_VALUE.matcher(figure);
			if (match.matches()) {
				map.put(match.group(1), match.group(2));
			}
		}
		return map;
	}

	// "Closing Balance ₹40,000.00 Cr" per label found, in label order; empty when the text has none of them.
	public static List<String> figures(String text) {
		List<String> found = new ArrayList<>();
		if (text == null) {
			return found;
		}
		List<BigDecimal> savings = savingsSummary(text.split("\\R"));
		if (savings != null) {
			found.add(String.format(Locale.ENGLISH, "Closing Balance ₹%,.2f", savings.get(4)));
			found.add(String.format(Locale.ENGLISH, "Opening Balance ₹%,.2f", savings.get(0)));
			BigDecimal paid = savingsLines(text).stream().filter(row -> "card".equals(row.pair())).map(Line::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
			if (paid.signum() > 0) {
				found.add(String.format(Locale.ENGLISH, "Card payments ₹%,.2f", paid));
			}
			return found;
		}
		String body = text.replaceAll("\\s+", " ");
		List<String> card = hdfcCard(body);
		if (!card.isEmpty()) {
			return card;
		}
		for (String label : LABELS) {
			Matcher match = Pattern.compile(Pattern.quote(label) + "[^0-9₹]{0,40}?(?:Rs\\.?|INR|₹)?\\s*([\\d,]+\\.\\d{2})(?:\\s*(Cr|Dr)\\b)?", Pattern.CASE_INSENSITIVE).matcher(body);
			if (match.find()) {
				found.add(label + " ₹" + match.group(1) + (match.group(2) == null ? "" : " " + match.group(2).substring(0, 1).toUpperCase(Locale.ROOT) + match.group(2).substring(1).toLowerCase(Locale.ROOT)));
			}
		}
		return found;
	}
}
