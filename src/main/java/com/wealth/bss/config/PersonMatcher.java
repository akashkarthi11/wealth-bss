package com.wealth.bss.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

// Finds which person of the Lend list a transaction description names: by one of the person's names or aliases appearing in it as whole words, or by a UPI id (an alias with an @) appearing in it.
// The longest match wins; two different people matching with the same length is no match (the user is not asked about a guess).
public final class PersonMatcher {

	// A UPI id such as arun@okhdfc: letters, digits, dots, dashes and underscores, an @, then letters.
	public static final Pattern UPI_ID = Pattern.compile("[A-Za-z0-9._-]{2,}@[A-Za-z][A-Za-z0-9]{1,}");
	private static final int MIN_NAME_LENGTH = 3;

	private record Key(String text, String personId, Pattern words) {
	}

	private final List<Key> keys = new ArrayList<>();

	// text: a name key (lower case, titles removed) or a UPI id; short names are ignored because they would match inside other words.
	public PersonMatcher add(String text, String personId) {
		if (text == null || personId == null) {
			return this;
		}
		String key = text.trim().toLowerCase(Locale.ROOT);
		boolean upi = key.contains("@");
		if (key.isEmpty() || (!upi && key.length() < MIN_NAME_LENGTH)) {
			return this;
		}
		keys.add(new Key(key, personId, upi ? null : Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(key) + "(?![\\p{L}\\p{N}])")));
		return this;
	}

	// The id of the person the description names, or null.
	public String find(String description) {
		if (description == null || description.isBlank()) {
			return null;
		}
		String text = description.toLowerCase(Locale.ROOT);
		String best = null;
		int bestLength = 0;
		boolean tie = false;
		for (Key key : keys) {
			boolean hit = key.words() == null ? text.contains(key.text()) : key.words().matcher(text).find();
			if (!hit) {
				continue;
			}
			int length = key.text().length();
			if (length > bestLength) {
				best = key.personId();
				bestLength = length;
				tie = false;
			} else if (length == bestLength && !key.personId().equals(best)) {
				tie = true;
			}
		}
		return tie ? null : best;
	}

	// The first UPI id in a text, lower case, or null.
	public static String upiIn(String description) {
		if (description == null) {
			return null;
		}
		java.util.regex.Matcher m = UPI_ID.matcher(description);
		return m.find() ? m.group().toLowerCase(Locale.ROOT) : null;
	}
}
