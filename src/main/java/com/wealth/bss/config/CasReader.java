package com.wealth.bss.config;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Reads the text of a mutual fund Consolidated Account Statement (the CAS that CAMS and KFintech mail) into the funds held: one per ISIN, the folios of the same fund added up.
// Two layouts are read: the detailed one (a block per fund ending in "Closing Unit Balance") and the summary one (a table row per fund). The text is never logged.
public final class CasReader {

	// One fund held. navDay is YYYY-MM-DD or null; cost is null when the statement does not give it.
	public record Fund(String isin, String name, BigDecimal units, BigDecimal nav, String navDay, BigDecimal value, BigDecimal cost) {
	}

	private static final String NUMBER = "([\\d,]+(?:\\.\\d+)?)";
	private static final String DAY = "(\\d{1,2}-[A-Za-z]{3}-\\d{4})";
	private static final Pattern MARK = Pattern.compile("consolidated\\s+account\\s+statement", Pattern.CASE_INSENSITIVE);
	private static final Pattern ISIN = Pattern.compile("ISIN\\s*:?\\s*(INF[A-Z0-9]{9})");
	private static final Pattern CLOSING = Pattern.compile("Closing\\s+Unit\\s+Balance\\s*:?\\s*" + NUMBER, Pattern.CASE_INSENSITIVE);
	private static final Pattern NAV = Pattern.compile("NAV\\s+on\\s+" + DAY + "\\s*:?\\s*(?:INR|Rs\\.?)?\\s*" + NUMBER, Pattern.CASE_INSENSITIVE);
	private static final Pattern VALUE = Pattern.compile("(?:Valuation|Market\\s+Value)\\s+on\\s+" + DAY + "\\s*:?\\s*(?:INR|Rs\\.?)?\\s*" + NUMBER, Pattern.CASE_INSENSITIVE);
	private static final Pattern COST = Pattern.compile("Total\\s+Cost\\s+Value\\s*:?\\s*(?:INR|Rs\\.?)?\\s*" + NUMBER, Pattern.CASE_INSENSITIVE);
	// A summary row: ISIN, the fund's name, cost value, unit balance, NAV date, NAV, market value.
	private static final Pattern SUMMARY_ROW = Pattern.compile("(INF[A-Z0-9]{9})\\s+(.{3,160}?)\\s+" + NUMBER + "\\s+" + NUMBER + "\\s+" + DAY + "\\s+" + NUMBER + "\\s+" + NUMBER);
	private static final Pattern SCHEME_CODE = Pattern.compile("^[A-Z0-9]{2,10}\\s*-\\s*(?=[A-Za-z])");
	private static final Pattern NAME_TAIL = Pattern.compile("\\s*(?:\\((?:Non-?Demat|Demat|Advisor[^)]*|formerly[^)]*)\\)|-\\s*$|\\s+$)", Pattern.CASE_INSENSITIVE);
	private static final DateTimeFormatter CAS_DAY = new java.time.format.DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d-MMM-uuuu").toFormatter(Locale.ENGLISH);

	private CasReader() {
	}

	// Whether the text is a mutual fund statement this reader knows.
	public static boolean isCas(String text) {
		return text != null && MARK.matcher(text).find() && (ISIN.matcher(text).find() || SUMMARY_ROW.matcher(text).find());
	}

	// The funds with units above zero; empty when none could be read.
	public static List<Fund> funds(String text) {
		if (text == null) {
			return List.of();
		}
		Map<String, Fund> byIsin = new LinkedHashMap<>();
		Matcher isin = ISIN.matcher(text);
		List<int[]> marks = new ArrayList<>();
		List<String> codes = new ArrayList<>();
		while (isin.find()) {
			marks.add(new int[] { isin.start(), isin.end() });
			codes.add(isin.group(1));
		}
		for (int i = 0; i < marks.size(); i++) {
			String block = text.substring(marks.get(i)[1], i + 1 < marks.size() ? marks.get(i + 1)[0] : text.length());
			Matcher closing = CLOSING.matcher(block);
			if (!closing.find()) {
				continue;
			}
			Matcher nav = NAV.matcher(block);
			Matcher value = VALUE.matcher(block);
			Matcher cost = COST.matcher(block);
			boolean hasNav = nav.find(closing.start());
			add(byIsin, new Fund(codes.get(i), nameBefore(text, marks.get(i)[0]), number(closing.group(1)), hasNav ? number(nav.group(2)) : null, hasNav ? day(nav.group(1)) : null,
					value.find(closing.start()) ? number(value.group(2)) : null, cost.find(closing.start()) ? number(cost.group(1)) : null));
		}
		if (byIsin.isEmpty()) {
			Matcher row = SUMMARY_ROW.matcher(text);
			while (row.find()) {
				add(byIsin, new Fund(row.group(1), clean(row.group(2)), number(row.group(4)), number(row.group(6)), day(row.group(5)), number(row.group(7)), number(row.group(3))));
			}
		}
		return byIsin.values().stream().filter(f -> f.units() != null && f.units().signum() > 0).toList();
	}

	// The same fund in two folios is one holding: units, value and cost add up.
	private static void add(Map<String, Fund> byIsin, Fund fund) {
		if (fund.units() == null) {
			return;
		}
		Fund old = byIsin.get(fund.isin());
		byIsin.put(fund.isin(), old == null ? fund : new Fund(old.isin(), old.name().isEmpty() ? fund.name() : old.name(), old.units().add(fund.units()), old.nav() != null ? old.nav() : fund.nav(),
				old.navDay() != null ? old.navDay() : fund.navDay(), sum(old.value(), fund.value()), sum(old.cost(), fund.cost())));
	}

	private static BigDecimal sum(BigDecimal a, BigDecimal b) {
		return a == null ? b : b == null ? a : a.add(b);
	}

	// The fund's name is the text before "ISIN" on its line (and the line above when the name wrapped), without the registrar's scheme code in front.
	private static String nameBefore(String text, int isinStart) {
		int lineStart = text.lastIndexOf('\n', isinStart - 1) + 1;
		String name = text.substring(lineStart, isinStart);
		if (name.trim().length() < 8 && lineStart > 0) {
			int above = text.lastIndexOf('\n', lineStart - 2) + 1;
			name = text.substring(above, lineStart).trim() + " " + name;
		}
		return clean(name);
	}

	private static String clean(String raw) {
		String name = SCHEME_CODE.matcher(raw.replaceAll("\\s+", " ").trim()).replaceFirst("");
		String before;
		do {
			before = name;
			name = NAME_TAIL.matcher(name).replaceFirst("").trim();
		} while (!name.equals(before));
		return name.length() > 120 ? name.substring(0, 120) : name;
	}

	private static BigDecimal number(String text) {
		try {
			return new BigDecimal(text.replace(",", ""));
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static String day(String text) {
		try {
			return LocalDate.parse(text, CAS_DAY).toString();
		} catch (DateTimeParseException e) {
			return null;
		}
	}
}
