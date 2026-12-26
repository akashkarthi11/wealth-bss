package com.wealth.bss.config;

import java.util.List;
import java.util.regex.Pattern;

// Which filings are worth opening: fixed rules on the category NSE gives and on alarm words, the same order the AI agent uses to pick what a debate reads (lib/relevance.js there).
// A filing of results is never opened: those figures are read from the filed XBRL, and a scanned table can be misread.
public final class FilingImportance {

	// from this weight a filing's document is read
	public static final double WORTH_READING = 3;

	private record Rule(double weight, Pattern category) {
	}

	private static final List<Rule> RULES = List.of(
			rule(5, "fraud|forensic|insolvency|resignation of statutory auditor|delayed/non-submission|closure of operations"),
			rule(4, "change in auditors|orders? passed|litigation|key licenses|disruption of operations|strikes|rescission|postponement|credit rating|orders?/contracts?|order\\(s\\)/contract\\(s\\)|acquisition|amalgamation|demerger|"
					+ "scheme of arrangement|restructuring|sale or disposal|disinvestment|open offer|changed regulatory"),
			rule(1, "esop|options to purchase|committee meeting|amendment|address change|company secretary|trading plan|struct\\w* digital|corrigendum|addendum|registrar|corporate governance|extension of annual|spurt in volume|"
					+ "price movement|authorised capital"),
			rule(3, "buyback|buy back|qualified institutional|rights issue|preferential|issue of securities|offer for sale|capacity addition|commencement of commercial|change in management|material issue|guarantees|monthly business|"
					+ "product launch|new line|tie up|agreements|deviation|related party"),
			rule(2.5, "board meeting"));
	private static final Pattern ALARM = Pattern.compile("\\b(fraud|insolvency|forensic|downgrad\\w*|raid|search and seizure|show cause|import alert|warning letter|explosion|fire (?:at|in|incident)|shut ?down|"
			+ "suspension of (?:operations|production))\\b", Pattern.CASE_INSENSITIVE);
	private static final Pattern RESULTS = Pattern.compile("financial results|integrated filing", Pattern.CASE_INSENSITIVE);

	private FilingImportance() {
	}

	private static Rule rule(double weight, String category) {
		return new Rule(weight, Pattern.compile(category, Pattern.CASE_INSENSITIVE));
	}

	public static double weight(String category, String text) {
		String kind = category == null ? "" : category;
		String words = text == null ? "" : text;
		if (RESULTS.matcher(kind + " " + words).find()) {
			return 0;
		}
		double weight = RULES.stream().filter(rule -> rule.category().matcher(kind).find()).findFirst().map(Rule::weight).orElse(2.0);
		return ALARM.matcher(words).find() ? Math.max(weight, 4.5) : weight;
	}
}
