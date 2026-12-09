package com.wealth.bss.config;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.wealth.common.model.dto.life.LifeFindingDto;
import com.wealth.common.model.dto.life.LifeGroupDto;
import com.wealth.common.model.dto.life.LifeMonthDto;
import com.wealth.common.model.dto.life.LifeViewDto;

// AI Life's arithmetic: what each row was for, which rows tell one payment twice, the last 30 days against the usual 30 days, and the findings a plan is made from.
// Pure: no database, no clock, no AI. Every figure on the screen and in a plan comes from here.
public final class LifeEngine {

	private LifeEngine() {
	}

	public static final int WINDOW_DAYS = 30;
	public static final int USUAL_WINDOWS = 3;
	public static final int MONTHS_SHOWN = 6;
	// How far back the rows are read: the months shown and the four 30-day windows.
	public static final int READ_DAYS = 200;

	public static final String TYPE_NEED = "need";
	public static final String TYPE_WANT = "want";
	public static final String TYPE_COST = "cost";
	public static final String TYPE_PEOPLE = "people";
	public static final String TYPE_OTHER = "other";
	public static final String GROUP_PEOPLE = "people";
	public static final String GROUP_OTHER = "other";
	public static final String GROUP_FEES = "fees";

	public static final String LEVEL_ACT = "act";
	public static final String LEVEL_WATCH = "watch";
	public static final String LEVEL_GOOD = "good";

	private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
	// A group is "above the usual" from 30% and 1,000 rupees more.
	private static final BigDecimal HIGH_RATIO = new BigDecimal("1.30");
	private static final BigDecimal HIGH_FLOOR = BigDecimal.valueOf(1000);
	private static final BigDecimal BIG_STEP = BigDecimal.valueOf(5000);
	// Below this a group has no usual to speak of: its spending is new, not "above the usual".
	private static final BigDecimal SEEN_FLOOR = BigDecimal.valueOf(500);
	// Common guides: keep 20% of income, wants within 30% of income, cards used under 30%, 3 months of spending in the bank.
	private static final BigDecimal KEEP_GUIDE = BigDecimal.valueOf(20);
	private static final BigDecimal WANTS_GUIDE = BigDecimal.valueOf(30);
	private static final BigDecimal CARD_USE_GUIDE = BigDecimal.valueOf(30);
	private static final BigDecimal CASH_MONTHS_GUIDE = BigDecimal.valueOf(3);
	private static final BigDecimal SHARE_GUIDE = BigDecimal.valueOf(25);
	private static final BigDecimal PEOPLE_SHARE = BigDecimal.valueOf(20);
	private static final BigDecimal SHARE_FLOOR = BigDecimal.valueOf(3000);
	private static final BigDecimal HOLDING_SHARE = BigDecimal.valueOf(25);
	private static final BigDecimal HOLDING_FLOOR = BigDecimal.valueOf(10000);
	private static final int TOP_PAYEES = 3;
	private static final int PAYEE_MAX_LENGTH = 40;
	private static final int KEY_MIN_LENGTH = 5;

	// One stored row as the engine reads it. source is where it came from (sms, gmail, stmt, or empty for a row typed in).
	public record Row(String kind, String category, String description, BigDecimal amount, LocalDate day, String accountId, String source, boolean pending) {
	}

	// The user's own names, and a test that says whether a description names someone on their People page (null when there is none).
	public record Names(List<String> own, Predicate<String> person) {
	}

	// OFFSET is money that came back against a group: a refund, or a person paying their share. It lowers that group and is not income.
	enum Bucket {
		SPEND, OFFSET, INVEST, DEBT, OWN, INCOME, SKIP
	}

	record Placed(Bucket bucket, String group) {
	}

	private record Group(String key, String label, String type, String[] words) {
	}

	// A word ending in * matches the start of a word; any other key matches whole words only. The first group that matches wins, needs before wants.
	private static final List<Group> GROUPS = List.of(
			new Group("rent", "Rent and home", TYPE_NEED, new String[] { "rent", "rental", "house rent", "maintenance", "society", "nobroker", "landlord", "lease" }),
			new Group("groceries", "Groceries", TYPE_NEED,
					new String[] { "grocer*", "zepto*", "blinkit*", "bigbasket*", "instamart*", "dmart", "jiomart*", "supermarket*", "hypermarket*", "provision*", "vegetable*", "fruits", "milk",
							"dairy", "farm fresh", "meat", "meats", "chicken", "kirana", "more retail", "reliance fresh", "reliance smart", "nilgiris", "licious", "country delight", "departmental" }),
			new Group("bills", "Bills and recharges", TYPE_NEED,
					new String[] { "bills", "bill", "recharge*", "jio", "airtel", "vodafone", "bsnl", "electricity", "tneb", "tangedco", "tnpdcl", "bescom", "broadband", "fibernet", "dth",
							"tata play", "indane", "hp gas", "bharat gas", "gas", "water", "postpaid", "prepaid", "bbps" }),
			new Group("fuel", "Fuel and vehicle", TYPE_NEED,
					new String[] { "fuel", "petrol", "diesel", "petroleum", "indian oil", "iocl", "bpcl", "hpcl", "nayara", "fastag", "toll", "parking", "motors", "vehicle", "automobile*", "tyre",
							"tyres", "garage", "service centre", "service center", "car wash" }),
			new Group("health", "Health", TYPE_NEED,
					new String[] { "medic*", "medi", "pharma*", "apollo", "hospital*", "clinic*", "dental", "toothsi", "doctor", "diagnostic*", "labs", "1mg", "pharmeasy", "netmeds", "medplus",
							"health", "healthcare", "optical*" }),
			new Group("insurance", "Insurance", TYPE_NEED, new String[] { "insur*", "lic", "policy", "star health", "hdfc ergo", "icici lombard", "acko", "policybazaar" }),
			new Group("education", "Education", TYPE_NEED, new String[] { "school*", "college", "tuition*", "course", "udemy", "coursera", "education", "books", "stationery", "exam" }),
			new Group("work", "Work and office", TYPE_NEED, new String[] { "awfis", "wework", "coworking", "workspace", "office" }),
			new Group("food", "Food and eating out", TYPE_WANT,
					new String[] { "food*", "dining", "dine", "swiggy*", "zomato*", "kfc", "mcdonald*", "domino*", "pizza*", "burger*", "restaur*", "family res", "hotel", "hotels", "cafe", "coffee",
							"tea", "bakery", "bakers", "sweets", "juice", "biryani", "kitchen", "mess", "tiffin*", "canteen", "eatery", "dhaba", "bhavan", "veg", "starbucks", "subway", "a2b",
							"ice cream", "cream", "scoop", "chai", "snacks", "eatsure", "barbeque", "bbq", "grill", "atho", "parotta", "cuis*", "bites", "meals", "lunch", "dinner", "breakfast" }),
			new Group("shopping", "Shopping", TYPE_WANT,
					new String[] { "shopping", "amazon*", "flipkart*", "myntra*", "ajio", "meesho", "nykaa", "tata cliq", "trends", "max retail", "max fashion", "pothys", "retail", "mall",
							"decathlon", "croma", "reliance digital", "lifestyle", "pantaloons", "westside", "zudio", "textile*", "silks", "garments", "fashion", "footwear", "electronics", "mobiles",
							"furniture", "ikea", "lenskart", "jewel*", "crackers" }),
			new Group("travel", "Travel and stays", TYPE_WANT,
					new String[] { "travel*", "ixigo", "redbus", "cleartrip", "makemytrip", "easemytrip", "goibibo", "yatra", "irctc", "abhibus", "uber", "ola", "rapido", "namma yatri", "indigo",
							"air india", "vistara", "akasa", "spicejet", "airlines", "airways", "railway*", "metro", "cmrl", "bus", "cab", "taxi", "residency", "lodge", "guest house", "resort", "oyo",
							"treebo", "airbnb", "stay", "adventu*", "tours", "holidays", "trip", "flight*" }),
			new Group("fun", "Entertainment and subscriptions", TYPE_WANT,
					new String[] { "entertainment", "bookmyshow", "netflix", "spotify", "hotstar", "prime video", "youtube", "google", "apple", "cinema*", "pvr", "inox", "movie*", "theatre",
							"gaming", "playstation", "steam", "subscription*", "zee5", "sonyliv", "jiocinema", "audible", "kindle", "openai", "chatgpt", "claude", "anthropic" }),
			new Group("care", "Personal care", TYPE_WANT, new String[] { "salon", "saloon", "spa", "parlour", "parlor", "mckingstown", "barber", "beauty", "grooming", "gym", "fitness", "laundry" }),
			new Group("gifts", "Gifts and giving", TYPE_WANT, new String[] { "gift*", "donation*", "temple", "charity", "church", "mosque" }),
			new Group(GROUP_FEES, "Bank fees and charges", TYPE_COST,
					new String[] { "bank charges", "charges", "late fee", "fee", "fees", "penalty", "finance charge*", "interest charged", "surcharge", "markup" }),
			new Group(GROUP_PEOPLE, "Sent to people", TYPE_PEOPLE, new String[0]), new Group(GROUP_OTHER, "Not grouped yet", TYPE_OTHER, new String[0]));

	private static final String[] INVEST_WORDS = { "angel one", "zerodha", "upstox", "groww*", "indmoney", "indstocks", "kuvera", "smallcase", "paytm money", "paytm gold", "mmtc", "pamp", "safegold",
			"digital gold", "digital silver", "gold purchase", "silver purchase", "mutual fund*", "sip", "nps", "ppf", "investment*", "funds added", "iccl", "bse star", "goldbees" };
	private static final String[] DEBT_WORDS = { "cred club", "credit card payment*", "credit card repayment*", "card repayment*", "card bill", "cc payment", "cc bill", "loan emi", "emi",
			"loan repayment*" };
	private static final String[] OWN_WORDS = { "self transfer", "own transfer", "own account", "to self" };
	private static final String[] OWN_CATEGORY_WORDS = { "self" };
	// Money that lands on a card as its bill payment, or the other half of an own payment: not income.
	private static final String[] CARD_CREDIT_WORDS = { "cc payment", "credit card payment*", "card payment*", "bppy", "own payment received" };
	// Money that comes back for something bought: it lowers the spending, it is not income.
	private static final String[] REFUND_WORDS = { "refund*", "reversal*", "reversed", "cashback*", "chargeback*" };
	// The label of where a row came from, used as its category when the bank message gave no better one.
	private static final Set<String> SOURCE_LABELS = Set.of("bank sms", "bank alert", "bank statement");
	// Ways of paying, not who was paid.
	private static final String[] RAIL_PHRASES = { " google pay ", " amazon pay ", " paytm upi " };
	private static final Set<String> PERSON_TITLES = Set.of("mr", "mrs", "ms", "miss", "smt", "shri", "kumari", "selvi", "thiru");
	private static final Set<String> RAIL_WORDS = Set.of("upi", "to", "from", "vpa", "paid", "payment", "neft", "imps", "rtgs", "transfer", "slice", "statement", "hdfc", "ref", "card");
	private static final Set<String> BUSINESS_WORDS = Set.of("enterprises", "enterprise", "traders", "trading", "stores", "store", "shop", "agencies", "agency", "pvt", "ltd", "limited", "bank",
			"finance", "technologies", "technologi", "services", "service", "solutions", "india", "group", "company", "co", "corp", "llp", "mart", "world", "centre", "center", "foods", "guest",
			"house", "hotel", "hotels", "lodge", "residency", "palace", "mall", "motors", "jewellers", "restaurant", "cafe", "bakery", "medicals", "pharmacy", "textiles", "silks", "fashions",
			"electronics", "mobiles", "travels", "tours", "industries", "international", "associates", "systems", "infotech", "software", "digital", "retail", "supermarket", "petroleum", "fuels",
			"garage", "salon", "studio", "clinic", "hospital", "school", "college", "trust", "foundation", "society", "club", "temple", "juice", "tea", "sweets", "canteen", "mess");
	// Words that say nothing about who was paid, so they never become the key a group is remembered by.
	private static final Set<String> KEY_STOP = Set.of("payment", "paytm", "razorpay", "slice", "rupay", "credit", "debit", "statement", "transfer", "order", "purchase", "online", "india",
			"limited", "private", "bangalore", "bengaluru", "chennai", "mumbai", "received", "cashback", "refund", "enterprises", "traders", "agencies", "stores", "store", "services", "world",
			"intent", "afternoon", "morning", "evening", "night", "monthly", "weekly", "hotel", "hotels", "foods", "retail", "digital", "national", "fresh", "policy", "prepaid", "postpaid", "alert",
			"foreign", "black", "white", "green", "royal", "grand", "super", "great", "indian", "south", "north", "madras", "kerala", "tamil", "madurai", "coimbatore", "hyderabad", "delhi", "cream",
			"juice", "womens", "ladies", "urban", "motors", "jewellers", "jewellery", "cinema", "cinemas", "bakery", "canteen", "petrol", "console", "restaurant", "family", "house", "guest",
			"residency", "palace", "medical", "medicals", "pharmacy", "hospital", "clinic", "agency", "mobile", "mobiles", "electronics", "textiles", "fashion", "subscription", "recharge", "premium",
			"booking", "ticket", "tickets", "charges", "towards", "against", "trading", "company", "technologies", "solutions", "international", "industries", "bites", "sweets", "snacks", "kitchen",
			"credited", "debited", "repayment", "liability", "outstanding", "service", "centre", "center", "station", "point", "corner", "plaza", "tower", "towers", "street", "nagar");
	private static final Pattern SPLIT = Pattern.compile("[^a-z0-9]+");
	private static final Pattern VPA_NAME = Pattern.compile("^VPA\\s+\\S+\\s*\\(([^)]+)\\)", Pattern.CASE_INSENSITIVE);
	// "UPI to" in front, or the letter a statement prints before a name that starts with the same letter.
	private static final Pattern PAYEE_HEAD = Pattern.compile("^(?:UPI\\s+(?:payment\\s+)?(?:to|from)\\s+|([A-Za-z])\\s+(?=\\1))", Pattern.CASE_INSENSITIVE);
	private static final Pattern PAYEE_TAIL = Pattern.compile("\\s*(?:·|—|;|\\(|\\s-\\s).*$");

	static List<String> words(String text) {
		List<String> out = new ArrayList<>();
		if (text == null) {
			return out;
		}
		for (String word : SPLIT.split(text.toLowerCase(Locale.ROOT))) {
			if (!word.isEmpty()) {
				out.add(word);
			}
		}
		return out;
	}

	private static String padded(List<String> words) {
		String text = " " + String.join(" ", words) + " ";
		for (String rail : RAIL_PHRASES) {
			text = text.replace(rail, " ");
		}
		return text;
	}

	private static boolean has(String padded, String[] keys) {
		for (String key : keys) {
			if (key.endsWith("*") ? padded.contains(" " + key.substring(0, key.length() - 1)) : padded.contains(" " + key + " ")) {
				return true;
			}
		}
		return false;
	}

	private static String groupIn(String padded) {
		for (Group group : GROUPS) {
			if (has(padded, group.words())) {
				return group.key();
			}
		}
		return null;
	}

	// Every word of the name (3 letters or more) is in the text: the same word, one the start of the other (5 letters or more), or only its first letter as an initial. One full word at least.
	static boolean named(List<String> text, String name) {
		List<String> parts = words(name).stream().filter(word -> word.length() >= 3).toList();
		int full = 0;
		for (String part : parts) {
			boolean whole = text.stream()
					.anyMatch(word -> word.equals(part) || (word.length() >= KEY_MIN_LENGTH && part.startsWith(word)) || (part.length() >= KEY_MIN_LENGTH && word.startsWith(part)));
			if (whole) {
				full++;
			} else if (text.stream().noneMatch(word -> word.length() == 1 && word.charAt(0) == part.charAt(0))) {
				return false;
			}
		}
		return full > 0;
	}

	// The first word that can name who was paid: 5 letters or more, no digit, not a word every description has.
	static String payeeKey(List<String> words) {
		for (String word : words) {
			if (word.length() >= KEY_MIN_LENGTH && word.chars().allMatch(Character::isLetter) && !KEY_STOP.contains(word)) {
				return word;
			}
		}
		return null;
	}

	// A person's name: on the People page, with a title, or with an initial at the end or in front (a statement prints the first letter of the name in front, which is not an initial).
	private static boolean person(String description, List<String> words, Names names) {
		if (names.person() != null && description != null && names.person().test(description)) {
			return true;
		}
		if (words.stream().anyMatch(PERSON_TITLES::contains)) {
			return true;
		}
		List<String> name = new ArrayList<>(words.stream().filter(word -> !RAIL_WORDS.contains(word) && word.chars().allMatch(Character::isLetter)).toList());
		// a description cut short ends in part of a word, which is not an initial
		if (description != null && (description.trim().endsWith("…") || description.trim().endsWith("...")) && !name.isEmpty()) {
			name.remove(name.size() - 1);
		}
		if (name.size() < 2 || name.size() > 4 || name.stream().anyMatch(BUSINESS_WORDS::contains)) {
			return false;
		}
		if (name.get(name.size() - 1).length() == 1) {
			return true;
		}
		return name.get(0).length() == 1 && name.get(1).charAt(0) != name.get(0).charAt(0);
	}

	private static boolean labelled(List<String> categoryWords) {
		return !categoryWords.isEmpty() && !SOURCE_LABELS.contains(String.join(" ", categoryWords));
	}

	// A category says what a payment was for unless it is the label of its source or the payee's own name again ("Zepto" on a payment to Zepto).
	static boolean explicit(List<String> categoryWords, List<String> descriptionWords, String key) {
		return labelled(categoryWords) && !categoryWords.equals(descriptionWords) && (key == null || !categoryWords.contains(key));
	}

	// A category can name two groups ("Shopping / groceries"): the one written first is meant.
	private static String categoryGroup(String padded) {
		String best = null;
		int at = Integer.MAX_VALUE;
		for (Group group : GROUPS) {
			for (String key : group.words()) {
				int index = key.endsWith("*") ? padded.indexOf(" " + key.substring(0, key.length() - 1)) : padded.indexOf(" " + key + " ");
				if (index >= 0 && index < at) {
					at = index;
					best = group.key();
				}
			}
		}
		return best;
	}

	// The group the owner gave the same payee in other rows, else the group the payee's own words name.
	private static String taught(String key, String description, Map<String, String> learned) {
		String group = key == null ? null : learned.get(key);
		return group != null && !group.isEmpty() ? group : groupIn(description);
	}

	// Where one row counts. The owner's own category comes first, then the group they gave the same payee elsewhere, then what the payee's name says, then whether it is a person.
	static Placed place(Row row, Names names, Map<String, String> learned) {
		List<String> categoryWords = words(row.category());
		List<String> descriptionWords = words(row.description());
		boolean labelled = labelled(categoryWords);
		String category = labelled ? padded(categoryWords) : " ";
		String description = padded(descriptionWords);
		if (has(category, OWN_WORDS) || has(category, OWN_CATEGORY_WORDS) || has(description, OWN_WORDS)
				|| names.own().stream().anyMatch(name -> named(descriptionWords, name) || (labelled && named(categoryWords, name)))) {
			return new Placed(Bucket.OWN, null);
		}
		String kind = row.kind() == null ? "" : row.kind();
		String key = payeeKey(descriptionWords);
		boolean explicit = explicit(categoryWords, descriptionWords, key);
		String told = explicit ? categoryGroup(category) : null;
		if ("income".equals(kind)) {
			if (has(category, CARD_CREDIT_WORDS) || has(description, CARD_CREDIT_WORDS)) {
				return new Placed(Bucket.SKIP, null);
			}
			if (has(category, REFUND_WORDS) || has(description, REFUND_WORDS)) {
				String group = told != null ? told : taught(key, description, learned);
				return new Placed(Bucket.OFFSET, group == null ? GROUP_OTHER : group);
			}
			// money from a person with no category of its own is their share or a loan coming back, not income
			if (!explicit && person(row.description(), descriptionWords, names)) {
				return new Placed(Bucket.OFFSET, GROUP_PEOPLE);
			}
			return new Placed(Bucket.INCOME, null);
		}
		if ("investment".equals(kind)) {
			return new Placed(Bucket.INVEST, null);
		}
		if ("liability".equals(kind)) {
			return new Placed(category.contains(" outstanding ") || description.contains(" outstanding ") ? Bucket.SKIP : Bucket.DEBT, null);
		}
		if (!"expense".equals(kind)) {
			return new Placed(Bucket.SKIP, null);
		}
		if (has(category, DEBT_WORDS)) {
			return new Placed(Bucket.DEBT, null);
		}
		if (has(category, INVEST_WORDS)) {
			return new Placed(Bucket.INVEST, null);
		}
		if (told != null) {
			return new Placed(Bucket.SPEND, told);
		}
		if (has(description, DEBT_WORDS)) {
			return new Placed(Bucket.DEBT, null);
		}
		if (has(description, INVEST_WORDS)) {
			return new Placed(Bucket.INVEST, null);
		}
		String group = taught(key, description, learned);
		if (group != null) {
			return new Placed(Bucket.SPEND, group);
		}
		return new Placed(Bucket.SPEND, person(row.description(), descriptionWords, names) ? GROUP_PEOPLE : GROUP_OTHER);
	}

	// What the owner's own categories teach: the payee of a row they grouped names that group for their other rows. A category that names two groups, or only the payee, teaches nothing;
	// a payee they put in two groups goes with the clear majority, or teaches nothing.
	static Map<String, String> learn(List<Row> rows) {
		Map<String, Map<String, Integer>> seen = new HashMap<>();
		for (Row row : rows) {
			if (!"expense".equals(row.kind())) {
				continue;
			}
			List<String> categoryWords = words(row.category());
			List<String> descriptionWords = words(row.description());
			String key = payeeKey(descriptionWords);
			if (key == null || !explicit(categoryWords, descriptionWords, key)) {
				continue;
			}
			String category = padded(categoryWords);
			if (has(category, DEBT_WORDS) || has(category, INVEST_WORDS)) {
				continue;
			}
			List<String> groups = GROUPS.stream().filter(group -> has(category, group.words())).map(Group::key).toList();
			if (groups.size() == 1) {
				seen.computeIfAbsent(key, k -> new HashMap<>()).merge(groups.get(0), 1, Integer::sum);
			}
		}
		Map<String, String> learned = new HashMap<>();
		seen.forEach((key, counts) -> {
			int total = counts.values().stream().mapToInt(Integer::intValue).sum();
			Map.Entry<String, Integer> top = counts.entrySet().stream().max(Map.Entry.<String, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey())).orElseThrow();
			learned.put(key, top.getValue() >= 2 * (total - top.getValue()) ? top.getKey() : "");
		});
		return learned;
	}

	private static int sourceRank(String source) {
		if (source == null || source.isEmpty()) {
			return 0;
		}
		return switch (source) {
		case "stmt" -> 1;
		case "gmail" -> 2;
		default -> 3;
		};
	}

	// Rows of one direction, one day and one amount that came from different sources tell one payment twice (an SMS and the mail about it): the better told rows are kept, the rest are copies.
	// Two rows from the same source, or on two known accounts, are two payments.
	static boolean[] copies(List<Row> rows) {
		boolean[] copy = new boolean[rows.size()];
		Map<String, List<Integer>> same = new LinkedHashMap<>();
		for (int i = 0; i < rows.size(); i++) {
			Row row = rows.get(i);
			if (row.amount() == null || row.day() == null) {
				continue;
			}
			String key = ("income".equals(row.kind()) ? "in" : "out") + "|" + row.day() + "|" + row.amount().stripTrailingZeros().toPlainString();
			same.computeIfAbsent(key, k -> new ArrayList<>()).add(i);
		}
		for (List<Integer> group : same.values()) {
			if (group.size() < 2) {
				continue;
			}
			Set<String> accounts = new HashSet<>();
			Map<Integer, Integer> perSource = new HashMap<>();
			for (int index : group) {
				Row row = rows.get(index);
				if (row.accountId() != null && !row.accountId().isBlank()) {
					accounts.add(row.accountId());
				}
				perSource.merge(sourceRank(row.source()), 1, Integer::sum);
			}
			if (accounts.size() > 1 || perSource.size() < 2) {
				continue;
			}
			int keep = perSource.values().stream().mapToInt(Integer::intValue).max().orElse(group.size());
			List<Integer> ordered = new ArrayList<>(group);
			ordered.sort(Comparator.comparingInt((Integer index) -> sourceRank(rows.get(index).source())).thenComparingInt(Integer::intValue));
			for (int i = keep; i < ordered.size(); i++) {
				copy[ordered.get(i)] = true;
			}
		}
		return copy;
	}

	// Who was paid, as the screen shows it: the name inside a UPI line, without the bank's wording around it.
	static String payee(Row row) {
		String text = row.description() == null ? "" : row.description().trim();
		Matcher vpa = VPA_NAME.matcher(text);
		if (vpa.find()) {
			text = vpa.group(1);
		}
		text = PAYEE_TAIL.matcher(PAYEE_HEAD.matcher(text).replaceFirst("")).replaceFirst("").replaceAll("\\s+", " ").trim();
		if (text.isEmpty()) {
			text = row.category() == null ? "" : row.category().trim();
		}
		return text.length() > PAYEE_MAX_LENGTH ? text.substring(0, PAYEE_MAX_LENGTH) : text;
	}

	// The amount in rupees with Indian grouping (12,34,567), no paise.
	static String rupees(BigDecimal amount) {
		long value = amount == null ? 0 : amount.setScale(0, RoundingMode.HALF_UP).longValue();
		String digits = Long.toString(Math.abs(value));
		StringBuilder out = new StringBuilder();
		int head = digits.length() - 3;
		for (int i = 0; i < head; i++) {
			out.append(digits.charAt(i));
			if ((head - 1 - i) % 2 == 0) {
				out.append(',');
			}
		}
		out.append(digits.substring(Math.max(0, head)));
		return (value < 0 ? "-" : "") + "₹" + out;
	}

	private static BigDecimal money(BigDecimal value) {
		return value.setScale(2, RoundingMode.HALF_UP);
	}

	private static BigDecimal percent(BigDecimal part, BigDecimal whole) {
		return whole == null || whole.signum() <= 0 ? null : part.multiply(HUNDRED).divide(whole, 1, RoundingMode.HALF_UP);
	}

	private static BigDecimal sum(BigDecimal[] windows, int from, int count) {
		BigDecimal total = BigDecimal.ZERO;
		for (int i = from; i < from + count && i < windows.length; i++) {
			total = total.add(windows[i]);
		}
		return total;
	}

	private static BigDecimal[] zeros(int size) {
		BigDecimal[] out = new BigDecimal[size];
		java.util.Arrays.fill(out, BigDecimal.ZERO);
		return out;
	}

	// The figures of the rows: months, the last 30 days against the usual 30 days, the spending groups and what was left out. Where the money stands is added by the caller; conclude() then finds what matters.
	public static LifeViewDto figures(List<Row> rows, LocalDate today, Names names) {
		Map<String, String> learned = learn(rows);
		boolean[] copy = copies(rows);
		int windows = USUAL_WINDOWS + 1;
		BigDecimal[] income = zeros(windows);
		BigDecimal[] spending = zeros(windows);
		BigDecimal[] invested = zeros(windows);
		BigDecimal[] debt = zeros(windows);
		Map<String, BigDecimal[]> groupSpend = new HashMap<>();
		Map<String, Integer> groupCount = new HashMap<>();
		Map<String, Map<String, BigDecimal>> groupPayees = new HashMap<>();
		Map<YearMonth, BigDecimal[]> months = new LinkedHashMap<>();
		YearMonth thisMonth = YearMonth.from(today);
		for (int back = MONTHS_SHOWN - 1; back >= 0; back--) {
			months.put(thisMonth.minusMonths(back), zeros(4));
		}
		LifeViewDto view = new LifeViewDto();
		int copies = 0;
		int own = 0;
		int pending = 0;
		int read = 0;
		BigDecimal fromPeople = BigDecimal.ZERO;
		BigDecimal refunds = BigDecimal.ZERO;
		Map<String, BigDecimal> groupBack = new HashMap<>();
		BigDecimal copiesAmount = BigDecimal.ZERO;
		BigDecimal ownAmount = BigDecimal.ZERO;
		LocalDate oldest = today;
		for (int i = 0; i < rows.size(); i++) {
			Row row = rows.get(i);
			if (row.amount() == null || row.day() == null || row.day().isAfter(today)) {
				continue;
			}
			read++;
			if (row.pending()) {
				pending++;
			}
			int window = (int) (ChronoUnit.DAYS.between(row.day(), today) / WINDOW_DAYS);
			Placed placed = place(row, names, learned);
			if (placed.bucket() == Bucket.SKIP) {
				continue;
			}
			if (row.day().isBefore(oldest)) {
				oldest = row.day();
			}
			if (copy[i]) {
				if (window == 0) {
					copies++;
					copiesAmount = copiesAmount.add(row.amount());
				}
				continue;
			}
			if (placed.bucket() == Bucket.OWN) {
				if (window == 0) {
					own++;
					ownAmount = ownAmount.add(row.amount());
				}
				continue;
			}
			if (placed.bucket() == Bucket.OFFSET) {
				boolean fromPerson = GROUP_PEOPLE.equals(placed.group());
				if (window == 0) {
					if (fromPerson) {
						fromPeople = fromPeople.add(row.amount());
						groupBack.merge(GROUP_PEOPLE, row.amount(), BigDecimal::add);
					} else {
						refunds = refunds.add(row.amount());
					}
				}
				// a refund lowers what was spent on that group; a person paying back is shown beside "Sent to people", which stays gross
				if (!fromPerson && window < windows) {
					spending[window] = spending[window].subtract(row.amount());
					BigDecimal[] group = groupSpend.computeIfAbsent(placed.group(), key -> zeros(windows));
					group[window] = group[window].subtract(row.amount());
				}
				continue;
			}
			BigDecimal[] month = months.get(YearMonth.from(row.day()));
			int slot = switch (placed.bucket()) {
			case INCOME -> 0;
			case SPEND -> 1;
			case INVEST -> 2;
			default -> 3;
			};
			if (month != null) {
				month[slot] = month[slot].add(row.amount());
			}
			if (window >= windows) {
				continue;
			}
			BigDecimal[] target = switch (placed.bucket()) {
			case INCOME -> income;
			case SPEND -> spending;
			case INVEST -> invested;
			default -> debt;
			};
			target[window] = target[window].add(row.amount());
			if (placed.bucket() == Bucket.SPEND) {
				BigDecimal[] group = groupSpend.computeIfAbsent(placed.group(), key -> zeros(windows));
				group[window] = group[window].add(row.amount());
				if (window == 0) {
					groupCount.merge(placed.group(), 1, Integer::sum);
					groupPayees.computeIfAbsent(placed.group(), key -> new HashMap<>()).merge(payee(row), row.amount(), BigDecimal::add);
				}
			}
		}
		int historyDays = (int) ChronoUnit.DAYS.between(oldest, today) + 1;
		// a window before the last 30 days counts as usual only when the history covers all of it
		int usualWindows = Math.max(0, Math.min(USUAL_WINDOWS, historyDays / WINDOW_DAYS - 1));
		BigDecimal divisor = BigDecimal.valueOf(Math.max(1, usualWindows));
		view.setHistoryDays(historyDays);
		view.setFromDay(today.minusDays(WINDOW_DAYS - 1L).toString());
		view.setToDay(today.toString());
		view.setIncome30(money(income[0]));
		view.setSpending30(money(spending[0]));
		view.setInvested30(money(invested[0]));
		view.setDebtPaid30(money(debt[0]));
		view.setFromPeople30(money(fromPeople));
		view.setRefunds30(money(refunds));
		view.setUsualIncome(usualWindows == 0 ? null : sum(income, 1, usualWindows).divide(divisor, 2, RoundingMode.HALF_UP));
		view.setUsualSpending(usualWindows == 0 ? null : sum(spending, 1, usualWindows).divide(divisor, 2, RoundingMode.HALF_UP));
		// what is kept is measured over the last 90 days once there is that much history, so one unusual month does not decide it
		int rateWindows = historyDays >= 3 * WINDOW_DAYS ? 3 : 1;
		BigDecimal rateIncome = sum(income, 0, rateWindows);
		BigDecimal rateSpending = sum(spending, 0, rateWindows);
		view.setRateDays(rateWindows * WINDOW_DAYS);
		view.setIncomePerMonth(rateIncome.divide(BigDecimal.valueOf(rateWindows), 2, RoundingMode.HALF_UP));
		view.setSpendingPerMonth(rateSpending.divide(BigDecimal.valueOf(rateWindows), 2, RoundingMode.HALF_UP));
		view.setSavingsRate(percent(rateIncome.subtract(rateSpending), rateIncome));
		view.setCopies(copies);
		view.setCopiesAmount(money(copiesAmount));
		view.setOwnTransfers(own);
		view.setOwnTransfersAmount(money(ownAmount));
		view.setPendingReview(pending);
		view.setRowsRead(read);
		for (Map.Entry<YearMonth, BigDecimal[]> entry : months.entrySet()) {
			LifeMonthDto month = new LifeMonthDto();
			month.setMonth(entry.getKey().toString());
			month.setIncome(money(entry.getValue()[0]));
			month.setSpending(money(entry.getValue()[1]));
			month.setInvested(money(entry.getValue()[2]));
			month.setDebtPaid(money(entry.getValue()[3]));
			month.setPartial(entry.getKey().equals(thisMonth));
			view.getMonths().add(month);
		}
		for (Group group : GROUPS) {
			BigDecimal[] spent = groupSpend.get(group.key());
			if (spent == null) {
				continue;
			}
			BigDecimal usual = usualWindows == 0 ? null : sum(spent, 1, usualWindows).divide(divisor, 2, RoundingMode.HALF_UP);
			if (spent[0].signum() == 0 && (usual == null || usual.signum() == 0)) {
				continue;
			}
			LifeGroupDto dto = new LifeGroupDto();
			dto.setKey(group.key());
			dto.setLabel(group.label());
			dto.setType(group.type());
			dto.setLast30(money(spent[0]));
			dto.setBack(money(groupBack.getOrDefault(group.key(), BigDecimal.ZERO)));
			dto.setUsual(usual);
			BigDecimal share = percent(spent[0], spending[0]);
			dto.setShare(share == null ? BigDecimal.ZERO : share);
			dto.setCount(groupCount.getOrDefault(group.key(), 0));
			boolean judged = TYPE_NEED.equals(group.type()) || TYPE_WANT.equals(group.type()) || TYPE_COST.equals(group.type());
			dto.setHigh(judged && usual != null && usual.compareTo(SEEN_FLOOR) >= 0 && spent[0].compareTo(usual.multiply(HIGH_RATIO)) >= 0 && spent[0].subtract(usual).compareTo(HIGH_FLOOR) >= 0);
			groupPayees.getOrDefault(group.key(), Map.of()).entrySet().stream()
					.sorted(Map.Entry.<String, BigDecimal>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey())).limit(TOP_PAYEES)
					.forEach(entry -> dto.getTop().add(entry.getKey() + " " + rupees(entry.getValue())));
			view.getGroups().add(dto);
			if (GROUP_OTHER.equals(group.key())) {
				view.setUngroupedAmount(dto.getLast30());
				view.setUngroupedShare(dto.getShare());
			}
		}
		view.getGroups().sort(Comparator.comparing(LifeGroupDto::getLast30).reversed().thenComparing(LifeGroupDto::getLabel));
		if (view.getUngroupedAmount() == null) {
			view.setUngroupedAmount(money(BigDecimal.ZERO));
			view.setUngroupedShare(BigDecimal.ZERO);
		}
		return view;
	}

	// One payee as the AI sees it: what was paid over the last 90 days (30 days apart), how many times, and the last day. People are one line with no names.
	public record Ledger(String payee, String group, int count, BigDecimal last30, BigDecimal last90, String lastDay) {
	}

	private static final class Acc {
		final String payee;
		final String group;
		int count;
		BigDecimal last30 = BigDecimal.ZERO;
		BigDecimal last90 = BigDecimal.ZERO;
		LocalDate last;

		Acc(String payee, String group, LocalDate day) {
			this.payee = payee;
			this.group = group;
			this.last = day;
		}
	}

	public static final int LEDGER_DAYS = 90;
	public static final int LEDGER_MAX = 60;
	private static final String PEOPLE_LABEL = "People (names withheld)";

	// The spending of the last 90 days by payee, biggest first, for the AI to read. Own transfers, investing, card payments and repeated copies are left out; long numbers in a payee are hidden.
	public static List<Ledger> ledger(List<Row> rows, LocalDate today, Names names) {
		Map<String, String> learned = learn(rows);
		boolean[] copy = copies(rows);
		Map<String, Acc> acc = new LinkedHashMap<>();
		for (int i = 0; i < rows.size(); i++) {
			Row row = rows.get(i);
			if (copy[i] || row.amount() == null || row.day() == null || row.day().isAfter(today)) {
				continue;
			}
			long days = ChronoUnit.DAYS.between(row.day(), today);
			Placed placed = place(row, names, learned);
			if (days >= LEDGER_DAYS || placed.bucket() != Bucket.SPEND) {
				continue;
			}
			String shown = GROUP_PEOPLE.equals(placed.group()) ? PEOPLE_LABEL : payee(row).replaceAll("\\d{5,}", "#").trim();
			String name = shown.isEmpty() ? "(no payee)" : shown;
			Acc item = acc.computeIfAbsent(placed.group() + "|" + name.toLowerCase(Locale.ROOT), key -> new Acc(name, placed.group(), row.day()));
			item.count++;
			item.last90 = item.last90.add(row.amount());
			if (days < WINDOW_DAYS) {
				item.last30 = item.last30.add(row.amount());
			}
			if (row.day().isAfter(item.last)) {
				item.last = row.day();
			}
		}
		return acc.values().stream().sorted(Comparator.comparing((Acc item) -> item.last90).reversed().thenComparing(item -> item.payee)).limit(LEDGER_MAX)
				.map(item -> new Ledger(item.payee, item.group, item.count, money(item.last30), money(item.last90), item.last.toString())).toList();
	}

	private static LifeFindingDto finding(String kind, String level, String title, String detail, BigDecimal amount, String group) {
		LifeFindingDto dto = new LifeFindingDto();
		dto.setKind(kind);
		dto.setLevel(level);
		dto.setTitle(title);
		dto.setDetail(detail);
		dto.setAmount(amount == null ? null : money(amount));
		dto.setGroup(group);
		return dto;
	}

	private static BigDecimal orZero(BigDecimal value) {
		return value == null ? BigDecimal.ZERO : value;
	}

	private static String number(BigDecimal value) {
		return value.setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
	}

	// Within a level: a bill with a date first, then money going out faster than it comes in, then the groups, then where the money stands, then the checks of the rows themselves.
	private static final List<String> KIND_ORDER = List.of("card_due", "overspend", "group_high", "cash_low", "owed", "savings_low", "save_target", "wants_share", "group_share", "people_large", "card_use",
			"fees", "concentration", "ungrouped", "copies", "pending_review", "savings_good", "cash_ok", "investing");

	private static int levelRank(String level) {
		return LEVEL_ACT.equals(level) ? 0 : LEVEL_WATCH.equals(level) ? 1 : 2;
	}

	// Called once the caller has set where the money stands: works out how long the bank balance lasts and lists what the figures show, most pressing first. Rules only; no AI.
	public static void conclude(LifeViewDto view) {
		List<LifeFindingDto> out = new ArrayList<>();
		BigDecimal monthSpend = view.getUsualSpending() != null && view.getUsualSpending().signum() > 0 ? view.getUsualSpending() : view.getSpendingPerMonth();
		BigDecimal monthIncome = orZero(view.getIncomePerMonth());
		BigDecimal cash = orZero(view.getCash());
		view.setCashMonths(view.getCash() == null || monthSpend == null || monthSpend.signum() <= 0 ? null : cash.divide(monthSpend, 1, RoundingMode.HALF_UP));

		if (view.getPendingReview() > 0) {
			out.add(finding("pending_review", LEVEL_WATCH, view.getPendingReview() + (view.getPendingReview() == 1 ? " transaction waits" : " transactions wait") + " for your review",
					"They are counted here already. Accept or dismiss them in To review so the figures are sure.", null, null));
		}
		if (view.getCopies() > 0) {
			out.add(finding("copies", LEVEL_WATCH, view.getCopies() + (view.getCopies() == 1 ? " payment looks" : " payments look") + " recorded twice",
					rupees(view.getCopiesAmount()) + " in the last 30 days came in from two sources on the same day for the same amount. They are counted once here; check them in Transactions.",
					view.getCopiesAmount(), null));
		}
		if (view.getUngroupedShare().compareTo(SHARE_GUIDE) >= 0 && view.getUngroupedAmount().compareTo(HIGH_FLOOR) >= 0) {
			out.add(finding("ungrouped", LEVEL_WATCH, number(view.getUngroupedShare()) + "% of your spending has no group yet",
					rupees(view.getUngroupedAmount()) + " in the last 30 days could not be matched to a group, so the advice covers the rest. A category on those payments in Transactions makes it sharper.",
					view.getUngroupedAmount(), GROUP_OTHER));
		}

		BigDecimal kept = monthIncome.subtract(orZero(view.getSpendingPerMonth()));
		if (view.getSavingsRate() != null) {
			String days = "Over the last " + view.getRateDays() + " days ";
			if (view.getSavingsRate().signum() < 0) {
				out.add(finding("overspend", LEVEL_ACT, "You spent more than came in",
						days + "about " + rupees(view.getSpendingPerMonth()) + " a month went out and " + rupees(monthIncome) + " came in: " + rupees(kept.negate()) + " a month more than you received.",
						kept.negate(), null));
			} else if (view.getSavingsRate().compareTo(KEEP_GUIDE) < 0) {
				BigDecimal gap = monthIncome.multiply(KEEP_GUIDE).divide(HUNDRED, 2, RoundingMode.HALF_UP).subtract(kept);
				out.add(finding("savings_low", LEVEL_WATCH, "You keep " + number(view.getSavingsRate()) + "% of what comes in",
						days + "you kept about " + rupees(kept) + " a month. A common guide is to keep at least 20%, which is " + rupees(gap) + " a month more.", gap, null));
			} else {
				out.add(finding("savings_good", LEVEL_GOOD, "You keep " + number(view.getSavingsRate()) + "% of what comes in",
						days + "you kept about " + rupees(kept) + " a month, above the common 20% guide.", kept, null));
			}
		}

		// How much to keep and where it goes first: 20% of income a month; the bank up to 3 months of spending, then investing. Common guides, worked out here.
		if (monthIncome.signum() > 0) {
			BigDecimal goal = monthIncome.multiply(KEEP_GUIDE).divide(HUNDRED, 2, RoundingMode.HALF_UP);
			BigDecimal gap = view.getCash() == null || monthSpend == null ? BigDecimal.ZERO : monthSpend.multiply(CASH_MONTHS_GUIDE).subtract(cash).max(BigDecimal.ZERO);
			view.setKeepGoal(goal);
			view.setEmergencyGap(money(gap));
			view.setEmergencyMonths(gap.signum() > 0 ? gap.divide(goal, 0, RoundingMode.UP) : BigDecimal.ZERO);
			String billed0 = orZero(view.getCardBilled()).signum() > 0 ? " Pay the card bill first." : "";
			String invested = view.getInvested30().signum() > 0 ? " You put " + rupees(view.getInvested30()) + " into investments in the last 30 days." : "";
			String detail = gap.signum() > 0
					? "A common guide is to keep 20% of income: " + rupees(goal) + " a month. Your bank balance is " + rupees(gap) + " short of 3 months of spending, so put that " + rupees(goal) + " into the bank for about "
							+ view.getEmergencyMonths().toPlainString() + (view.getEmergencyMonths().compareTo(BigDecimal.ONE) == 0 ? " month" : " months") + " first; after that " + rupees(goal) + " a month can go into investments."
					: "A common guide is to keep 20% of income: " + rupees(goal) + " a month. Your bank balance already covers 3 months of spending, so " + rupees(goal) + " a month can go into investments.";
			boolean enough = kept.compareTo(goal) >= 0;
			out.add(finding("save_target", enough ? LEVEL_GOOD : LEVEL_WATCH, "Save about " + rupees(goal) + " a month", detail + billed0 + invested
					+ (enough ? "" : " You kept about " + rupees(kept.max(BigDecimal.ZERO)) + " a month lately."), goal, null));
		}

		BigDecimal wants = BigDecimal.ZERO;
		for (LifeGroupDto group : view.getGroups()) {
			if (TYPE_WANT.equals(group.getType())) {
				wants = wants.add(group.getLast30());
			}
			if (group.isHigh()) {
				BigDecimal more = group.getLast30().subtract(group.getUsual());
				boolean big = more.compareTo(BIG_STEP) >= 0 || (monthIncome.signum() > 0 && more.multiply(BigDecimal.valueOf(20)).compareTo(monthIncome) >= 0);
				out.add(finding("group_high", big ? LEVEL_ACT : LEVEL_WATCH, group.getLabel() + ": " + rupees(more) + " above your usual",
						rupees(group.getLast30()) + " in the last 30 days against a usual " + rupees(group.getUsual()) + " for 30 days.", more, group.getKey()));
			} else if (TYPE_WANT.equals(group.getType()) && group.getShare().compareTo(SHARE_GUIDE) >= 0 && group.getLast30().compareTo(SHARE_FLOOR) >= 0) {
				out.add(finding("group_share", LEVEL_WATCH, group.getLabel() + " takes " + number(group.getShare()) + "% of your spending",
						rupees(group.getLast30()) + " of the " + rupees(view.getSpending30()) + " spent in the last 30 days.", group.getLast30(), group.getKey()));
			}
			if (GROUP_PEOPLE.equals(group.getKey()) && group.getShare().compareTo(PEOPLE_SHARE) >= 0 && group.getLast30().compareTo(BIG_STEP) >= 0) {
				out.add(finding("people_large", LEVEL_WATCH, rupees(group.getLast30()) + " went to people",
						"That is " + number(group.getShare()) + "% of the money out in the last 30 days. If part of it is a loan, add it in People so it is tracked and asked back.",
						group.getLast30(), group.getKey()));
			}
			if (GROUP_FEES.equals(group.getKey()) && group.getLast30().signum() > 0) {
				out.add(finding("fees", LEVEL_WATCH, rupees(group.getLast30()) + " paid in bank fees and charges", "Fees and late charges in the last 30 days.", group.getLast30(),
						group.getKey()));
			}
		}
		BigDecimal wantsCap = monthIncome.multiply(WANTS_GUIDE).divide(HUNDRED, 2, RoundingMode.HALF_UP);
		if (monthIncome.signum() > 0 && wants.compareTo(wantsCap) > 0) {
			out.add(finding("wants_share", LEVEL_WATCH, "Wants take " + number(percent(wants, monthIncome)) + "% of your income",
					"Eating out, shopping, travel, entertainment and the like came to " + rupees(wants) + " in the last 30 days. A common guide is 30% of income, which is " + rupees(wantsCap) + ".",
					wants.subtract(wantsCap), null));
		}

		BigDecimal billed = orZero(view.getCardBilled());
		if (billed.signum() > 0) {
			String by = view.getNextCardDue() == null || view.getNextCardDue().isBlank() ? "" : " by " + view.getNextCardDue();
			out.add(finding("card_due", LEVEL_ACT, rupees(billed) + " card bill to pay" + by,
					cash.compareTo(billed) >= 0 ? "Your bank balance covers it. A bill paid in full carries no card interest."
							: "Your bank balance of " + rupees(cash) + " does not cover it in full. What stays unpaid carries card interest.",
					billed, null));
		}
		BigDecimal limit = orZero(view.getCardLimit());
		BigDecimal used = orZero(view.getCardUsed());
		BigDecimal cardUse = percent(used, limit);
		if (cardUse != null && cardUse.compareTo(CARD_USE_GUIDE) >= 0) {
			out.add(finding("card_use", LEVEL_WATCH, "Your cards are " + number(cardUse) + "% used",
					rupees(used) + " owed against a limit of " + rupees(limit) + ". Lenders commonly read use above 30% as a sign of strain.",
					used.subtract(limit.multiply(CARD_USE_GUIDE).divide(HUNDRED, 2, RoundingMode.HALF_UP)), null));
		}
		if (view.getCashMonths() != null) {
			String title = "Your bank balance covers " + number(view.getCashMonths()) + (view.getCashMonths().compareTo(BigDecimal.ONE) == 0 ? " month" : " months") + " of spending";
			if (view.getCashMonths().compareTo(CASH_MONTHS_GUIDE) < 0) {
				out.add(finding("cash_low", view.getCashMonths().compareTo(BigDecimal.ONE) < 0 ? LEVEL_ACT : LEVEL_WATCH, title,
						rupees(cash) + " in bank accounts against about " + rupees(monthSpend) + " spent a month. A common guide is 3 to 6 months kept aside.",
						monthSpend.multiply(CASH_MONTHS_GUIDE).subtract(cash), null));
			} else {
				out.add(finding("cash_ok", LEVEL_GOOD, title, rupees(cash) + " in bank accounts against about " + rupees(monthSpend) + " spent a month, inside or above the common 3 to 6 month guide.",
						cash, null));
			}
		}
		BigDecimal owed = orZero(view.getOwedToYou());
		if (owed.signum() > 0) {
			boolean late = view.getOverduePeople() > 0;
			out.add(finding("owed", late ? LEVEL_ACT : LEVEL_WATCH, rupees(owed) + " is owed to you",
					late ? view.getOverduePeople() + (view.getOverduePeople() == 1 ? " person is" : " people are") + " past the due date. Remind them from People." : "Tracked in People; nobody is past a due date.",
					owed, null));
		}
		if (view.getLargestHoldingShare() != null && view.getLargestHoldingShare().compareTo(HOLDING_SHARE) >= 0 && orZero(view.getHoldingsValue()).compareTo(HOLDING_FLOOR) >= 0) {
			out.add(finding("concentration", LEVEL_WATCH, view.getLargestHolding() + " is " + number(view.getLargestHoldingShare()) + "% of your investments",
					"One holding carries a large part of the total, so its price moves your wealth more than the rest together.", null, null));
		}
		if (view.getInvested30().signum() > 0) {
			BigDecimal part = percent(view.getInvested30(), view.getIncome30());
			out.add(finding("investing", LEVEL_GOOD, rupees(view.getInvested30()) + " invested in the last 30 days",
					part == null ? "Money moved into investments." : "That is " + number(part) + "% of what came in.", view.getInvested30(), null));
		}

		out.sort(Comparator.comparingInt((LifeFindingDto item) -> levelRank(item.getLevel())).thenComparingInt(item -> KIND_ORDER.indexOf(item.getKind()))
				.thenComparing(item -> orZero(item.getAmount()), Comparator.reverseOrder()));
		for (int i = 0; i < out.size(); i++) {
			out.get(i).setId("F" + (i + 1));
		}
		view.setFindings(out);
	}
}
