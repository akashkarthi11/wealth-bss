package com.wealth.bss.config;

import java.util.List;
import java.util.Locale;
import java.util.Set;

// The payee of a transaction from its description, so "SWIGGY*ORDER 8841" and "SWIGGY*ORDER 9920" are one payee. Pure: no database.
public final class PayeeKey {

	public static final int MAX_LENGTH = 80;
	private static final int WORDS = 3;
	private static final int MIN_WORD = 2;
	// Words that name the way of paying, not the payee.
	private static final Set<String> NOISE = Set.of("upi", "imps", "neft", "rtgs", "ach", "nach", "pos", "ecom", "txn", "ref", "payment", "paid", "to", "from", "via", "vpa", "debit", "credit",
			"dr", "cr", "trf", "tpt", "mob", "ybl", "ibl", "okaxis", "okhdfcbank", "oksbi", "okicici", "axl", "apl");

	// The two kinds a payment going out can sit in: a category belongs to one of them and can be moved to the other.
	public static final List<String> MONEY_OUT = List.of("expense", "investment");

	private PayeeKey() {
	}

	// The kind a rule is kept under: both money-out kinds share the rules of spending, so a payee has one rule whichever group its category sits in.
	public static String ruleKind(String kind) {
		return MONEY_OUT.contains(kind) ? MONEY_OUT.get(0) : kind;
	}

	// Lower case, letters and their marks only, noise words dropped, the first three words; null when nothing is left.
	public static String of(String description) {
		if (description == null) {
			return null;
		}
		StringBuilder key = new StringBuilder();
		int taken = 0;
		for (String word : description.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{M}]+")) {
			if (word.length() >= MIN_WORD && !NOISE.contains(word)) {
				key.append(taken == 0 ? "" : " ").append(word);
				if (++taken == WORDS) {
					break;
				}
			}
		}
		return key.length() == 0 ? null : key.length() > MAX_LENGTH ? key.substring(0, MAX_LENGTH) : key.toString();
	}
}
