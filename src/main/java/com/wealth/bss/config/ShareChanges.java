package com.wealth.bss.config;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

// Splits, bonuses and demergers. From the ex-date on a share trades at another price per share, while a result filed before it still gives the earnings per old share: a price may only be divided by
// earnings per share after the filed figure is brought to today's share. (2026-12-25: Bosch, 20 shares for 1, was shown at a P/E of 3.2; it was 64.6.)
public final class ShareChanges {

	// The shared evidence row (one per share) that keeps what NSE lists.
	public static final String TYPE = "corporate_action";

	private static final Pattern SPLIT = Pattern.compile("from\\s+r[es]\\.?\\s*([0-9]+(?:\\.[0-9]+)?).*?to\\s+r[es]\\.?\\s*([0-9]+(?:\\.[0-9]+)?)", Pattern.CASE_INSENSITIVE);
	private static final Pattern BONUS = Pattern.compile("bonus[^0-9]*?([0-9]+)\\s*:\\s*([0-9]+)", Pattern.CASE_INSENSITIVE);

	// One change: how many shares one old share became (20 for a 1:5 split with a 3:1 bonus), or null when the old and the new share cannot be compared (a demerger, or a text that could not be read).
	public record ShareChange(LocalDate exDate, BigDecimal factor, String subject) {
	}

	private ShareChanges() {
	}

	// The change an NSE "subject" describes, or null when it does not touch the share itself (a dividend, a meeting, bonus debentures).
	public static ShareChange parse(LocalDate exDate, String subject) {
		String text = subject == null ? "" : subject.trim();
		String low = text.toLowerCase(Locale.ROOT);
		if (low.contains("demerger") || low.contains("de-merger") || low.contains("spin off") || low.contains("spin-off")) {
			return new ShareChange(exDate, null, text);
		}
		boolean split = low.contains("split") || low.contains("sub-division") || low.contains("subdivision") || low.contains("consolidation");
		boolean bonus = low.contains("bonus") && !low.contains("debenture") && !low.contains("preference") && !low.contains("ncd");
		if (!split && !bonus) {
			return null;
		}
		BigDecimal factor = BigDecimal.ONE;
		if (split) {
			Matcher m = SPLIT.matcher(text);
			if (!m.find() || new BigDecimal(m.group(1)).signum() <= 0 || new BigDecimal(m.group(2)).signum() <= 0) {
				return new ShareChange(exDate, null, text);
			}
			factor = factor.multiply(new BigDecimal(m.group(1)).divide(new BigDecimal(m.group(2)), MathContext.DECIMAL64));
		}
		if (bonus) {
			Matcher m = BONUS.matcher(text);
			if (!m.find() || new BigDecimal(m.group(2)).signum() <= 0) {
				return new ShareChange(exDate, null, text);
			}
			// "Bonus 3:1" is three new shares for each one held: four shares for one
			BigDecimal held = new BigDecimal(m.group(2));
			factor = factor.multiply(new BigDecimal(m.group(1)).add(held).divide(held, MathContext.DECIMAL64));
		}
		return new ShareChange(exDate, factor, text);
	}

	// How many of the share as it trades on day one share of a figure filed on filedOn has become: 1 when nothing changed in between, null when the two cannot be compared.
	public static BigDecimal factor(List<ShareChange> changes, LocalDate filedOn, LocalDate day) {
		BigDecimal factor = BigDecimal.ONE;
		for (ShareChange change : changes) {
			if (change.exDate().isAfter(filedOn) && !change.exDate().isAfter(day)) {
				if (change.factor() == null) {
					return null;
				}
				factor = factor.multiply(change.factor(), MathContext.DECIMAL64);
			}
		}
		return factor;
	}

	// Which changes are in force on day, as one text: a stored figure carries the text it was worked out with, so a later split shows at once that it is out of date. "" when there are none.
	public static String inForce(List<ShareChange> changes, LocalDate day) {
		List<String> parts = new ArrayList<>();
		for (ShareChange change : changes) {
			if (!change.exDate().isAfter(day)) {
				parts.add(change.exDate() + "x" + (change.factor() == null ? "?" : change.factor().stripTrailingZeros().toPlainString()));
			}
		}
		parts.sort(Comparator.naturalOrder());
		return String.join(",", parts);
	}

	public static void write(ArrayNode rows, List<ShareChange> changes) {
		for (ShareChange change : changes) {
			ObjectNode row = rows.addObject();
			row.put("ex_date", change.exDate().toString());
			if (change.factor() == null) {
				row.putNull("shares_for_one");
			} else {
				row.put("shares_for_one", change.factor());
			}
			row.put("subject", change.subject());
		}
	}

	// The changes of a stored evidence row; a row that cannot be read counts as a change that cannot be compared.
	public static List<ShareChange> read(JsonNode evidence) {
		List<ShareChange> changes = new ArrayList<>();
		for (JsonNode row : evidence.path("changes")) {
			try {
				JsonNode factor = row.path("shares_for_one");
				changes.add(new ShareChange(LocalDate.parse(row.path("ex_date").asText("")), factor.isNumber() ? new BigDecimal(factor.asText()) : null, row.path("subject").asText("")));
			} catch (DateTimeParseException e) {
				changes.add(new ShareChange(LocalDate.EPOCH, null, "unreadable"));
			}
		}
		return changes;
	}

	// True when a price series steps by this many times or more between two neighbouring closes, up or down.
	public static boolean steps(double[] closes, int from, double times) {
		for (int i = Math.max(1, from); i < closes.length; i++) {
			double ratio = closes[i] / closes[i - 1];
			if (ratio >= times || ratio <= 1 / times) {
				return true;
			}
		}
		return false;
	}
}
