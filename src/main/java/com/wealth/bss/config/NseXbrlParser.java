package com.wealth.bss.config;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

// Reads the headline figures of an NSE Integrated Filing (Financials) from the exchange's filed XBRL instance document, and from nothing else (not the readable HTML, not a web page, not a third party).
// The XML is read with DTDs and external entities off. A document that is too big, not XBRL, or without a reporting-period context with numeric facts is refused with IllegalArgumentException.
public final class NseXbrlParser {

	private static final int MAX_CHARS = 5 * 1024 * 1024;

	// the figure name used here, and the XBRL element names it may be filed under (the first one present wins)
	private static final Map<String, List<String>> FACTS = new LinkedHashMap<>();
	static {
		FACTS.put("revenue", List.of("RevenueFromOperations", "TotalRevenueFromOperations"));
		FACTS.put("interest_earned", List.of("InterestEarned"));
		FACTS.put("total_income", List.of("Income", "TotalIncome"));
		FACTS.put("profit_before_tax", List.of("ProfitBeforeTax", "TotalProfitBeforeTax", "ProfitLossBeforeTax"));
		FACTS.put("net_profit", List.of("ProfitLossForPeriod", "ProfitLossForThePeriod", "NetProfitLossForThePeriodFromContinuingOperations", "NetProfitLossForPeriodFromContinuingOperations",
				"ProfitLossAfterTaxAndExtraordinaryItems", "ProfitLossAfterTax"));
		FACTS.put("eps", List.of("BasicEarningsLossPerShareFromContinuingAndDiscontinuedOperations", "BasicEarningsLossPerShareFromContinuingOperations", "BasicEarningsLossPerShare",
				"BasicEarningsPerShare", "EarningsPerShareBasic",
				// life insurers file one figure for basic and diluted
				"BasicAndDilutedEPSAfterExtraordinaryItemsNetOfTaxExpenseForThePeriodNotToBeAnnualized", "BasicAndDilutedEPSBeforeExtraordinaryItemsNetOfTaxExpenseForThePeriodNotToBeAnnualized"));
		FACTS.put("total_assets", List.of("Assets", "TotalAssets"));
		FACTS.put("total_equity", List.of("Equity", "TotalEquity", "ShareholdersFunds"));
		FACTS.put("operating_cash_flow", List.of("NetCashFlowsFromUsedInOperatingActivities", "NetCashFlowsFromOperatingActivities", "NetCashFlowFromUsedInOperatingActivities"));
	}
	private static final List<String> PERIOD_FIGURES = List.of("revenue", "interest_earned", "total_income", "profit_before_tax", "net_profit", "eps");
	private static final List<String> BALANCE_FIGURES = List.of("total_assets", "total_equity");
	private static final List<String> SYMBOL_ELEMENTS = List.of("NSESymbol", "TradingSymbol", "Symbol");

	// One number from the filing, as filed.
	public record Figure(BigDecimal value, String raw, String unit, String decimals, String contextRef, String element) {
	}

	// period = the month the reporting period ends (2026-09); symbol is what the filing itself says (null when it does not say).
	public record Statement(String period, LocalDate periodStart, LocalDate periodEnd, String contextRef, String symbol, Map<String, Figure> figures) {
	}

	private record Fact(String name, String qualified, String context, String unit, String decimals, String raw, BigDecimal value) {
	}

	private record Context(String id, LocalDate start, LocalDate end, boolean instant, boolean dimensional) {
	}

	private NseXbrlParser() {
	}

	// One business segment of the reporting quarter as the company filed it: revenue, the result before tax and finance costs.
	public record Segment(String name, BigDecimal revenue, BigDecimal result) {
	}

	// What the shareholding filing says about promoter shares that are pledged: pledged = the filed yes/no declaration (null when the filing has none), figures = any filed pledge numbers by element.
	public record Pledge(Boolean pledged, Map<String, BigDecimal> figures) {
	}

	// The ISIN the filing itself names (upper case), null when it names none. It stays the same when a company changes its trading symbol.
	public static String isin(String xmlText) {
		List<Fact> texts = new ArrayList<>();
		walk(rootOf(xmlText), new HashMap<>(), new ArrayList<>(), new HashMap<>(), texts);
		return texts.stream().filter(text -> "ISIN".equals(text.name())).map(text -> text.raw().toUpperCase(Locale.ROOT)).findFirst().orElse(null);
	}

	private static Element rootOf(String xmlText) {
		String xml = xmlText == null ? "" : xmlText;
		if (xml.isBlank() || xml.length() > MAX_CHARS) {
			throw new IllegalArgumentException("XBRL document is empty or exceeds the 5 MB safety limit.");
		}
		String upper = xml.toUpperCase(Locale.ROOT);
		if (upper.contains("<!DOCTYPE") || upper.contains("<!ENTITY")) {
			throw new IllegalArgumentException("DTD and entity declarations are not accepted in NSE XBRL documents.");
		}
		Document document = read(xml);
		Element root = document.getDocumentElement();
		if (root == null || !"xbrl".equalsIgnoreCase(local(root))) {
			throw new IllegalArgumentException("Response is not an XBRL instance document (xbrl root not found).");
		}
		return root;
	}

	// The segment table of the quarter: the segments of the financial filing that carry a name and a revenue or a result, in the order the company filed them. Empty for a company that reports one segment.
	public static List<Segment> segments(String xmlText) {
		Element root = rootOf(xmlText);
		Map<String, Context> contexts = new HashMap<>();
		List<Fact> facts = new ArrayList<>();
		List<Fact> texts = new ArrayList<>();
		walk(root, contexts, facts, new HashMap<>(), texts);
		Context current = facts.isEmpty() ? null : currentDuration(contexts, facts);
		if (current == null) {
			return List.of();
		}
		Map<Integer, String> names = new java.util.TreeMap<>();
		for (Fact text : texts) {
			if ("DescriptionOfReportableSegment".equals(text.name()) && index(text.context()) > 0) {
				names.putIfAbsent(index(text.context()), text.raw());
			}
		}
		Map<Integer, BigDecimal> revenue = new HashMap<>();
		Map<Integer, BigDecimal> result = new HashMap<>();
		for (Fact fact : facts) {
			Context context = contexts.get(fact.context());
			int index = index(fact.context());
			if (context == null || !context.dimensional() || index <= 0) {
				continue;
			}
			boolean quarter = !context.instant() && current.start().equals(context.start()) && current.end().equals(context.end());
			switch (fact.name()) {
			case "SegmentRevenue" -> {
				if (quarter) {
					revenue.putIfAbsent(index, fact.value());
				}
			}
			case "SegmentProfitLossBeforeTaxAndFinanceCosts" -> {
				if (quarter) {
					result.putIfAbsent(index, fact.value());
				}
			}
			default -> {
			}
			}
		}
		List<Segment> found = new ArrayList<>();
		for (Map.Entry<Integer, String> name : names.entrySet()) {
			BigDecimal sales = revenue.get(name.getKey());
			BigDecimal profit = result.get(name.getKey());
			if (sales != null && sales.signum() != 0 || profit != null && profit.signum() != 0) {
				found.add(new Segment(name.getValue(), sales, profit));
			}
		}
		return found;
	}

	// The number a segment context id ends with ("OneReportable3D" is 3), 0 when it has none.
	private static int index(String contextId) {
		String id = contextId == null ? "" : contextId;
		int end = id.length();
		while (end > 0 && (id.charAt(end - 1) == 'D' || id.charAt(end - 1) == 'I')) {
			end--;
		}
		int start = end;
		while (start > 0 && Character.isDigit(id.charAt(start - 1))) {
			start--;
		}
		return start == end || end - start > 3 ? 0 : Integer.parseInt(id.substring(start, end));
	}

	// The pledge declaration of a shareholding filing. Empty figures and a null declaration when the filing says nothing about pledges.
	public static Pledge pledge(String xmlText) {
		Element root = rootOf(xmlText);
		List<Fact> facts = new ArrayList<>();
		List<Fact> texts = new ArrayList<>();
		walk(root, new HashMap<>(), facts, new HashMap<>(), texts);
		Boolean pledged = null;
		for (Fact text : texts) {
			if (text.name().startsWith("WhetherAnySharesHeldByPromotersAreEncumberedUnderPledged")) {
				boolean yes = "true".equalsIgnoreCase(text.raw());
				pledged = pledged == null ? yes : pledged || yes;
			}
		}
		Map<String, BigDecimal> figures = new LinkedHashMap<>();
		for (Fact fact : facts) {
			if (fact.name().toLowerCase(Locale.ROOT).contains("pledg") && figures.size() < 12) {
				figures.putIfAbsent(fact.name() + "@" + fact.context(), fact.value());
			}
		}
		return new Pledge(pledged, figures);
	}

	public static Statement parse(String xmlText) {
		Element root = rootOf(xmlText);
		Map<String, Context> contexts = new HashMap<>();
		List<Fact> facts = new ArrayList<>();
		Map<String, String> symbolFacts = new HashMap<>();
		walk(root, contexts, facts, symbolFacts, new ArrayList<>());
		if (contexts.isEmpty() || facts.isEmpty()) {
			throw new IllegalArgumentException("XBRL structure changed: no usable contexts or numeric facts were found.");
		}
		Context current = currentDuration(contexts, facts);
		if (current == null) {
			throw new IllegalArgumentException("XBRL structure changed: no non-dimensional reporting-period context with numeric facts was found.");
		}
		Map<String, Figure> figures = new LinkedHashMap<>();
		for (String field : PERIOD_FIGURES) {
			add(figures, field, facts, current.id());
		}
		Context balance = instantFor(contexts, facts, "OneI", current.end());
		if (balance != null) {
			for (String field : BALANCE_FIGURES) {
				add(figures, field, facts, balance.id());
			}
		}
		Context cashFlow = contexts.get("FourD");
		if (cashFlow != null && cashFlow.end() != null && cashFlow.end().equals(current.end()) && !cashFlow.dimensional() && hasFacts(facts, "FourD")) {
			add(figures, "operating_cash_flow", facts, "FourD");
		}
		if (figures.isEmpty()) {
			throw new IllegalArgumentException("XBRL structure changed: none of the supported headline financial facts were present in the reporting-period contexts.");
		}
		String symbol = null;
		for (String name : SYMBOL_ELEMENTS) {
			if (symbolFacts.containsKey(name)) {
				symbol = symbolFacts.get(name);
				break;
			}
		}
		return new Statement(current.end().toString().substring(0, 7), current.start(), current.end(), current.id(), symbol, figures);
	}

	private static Document read(String xml) {
		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setNamespaceAware(true);
			factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
			factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
			factory.setXIncludeAware(false);
			factory.setExpandEntityReferences(false);
			DocumentBuilder builder = factory.newDocumentBuilder();
			return builder.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
		} catch (Exception e) {
			throw new IllegalArgumentException("The XBRL document could not be read as XML.");
		}
	}

	private static String local(Node node) {
		String name = node.getLocalName() != null ? node.getLocalName() : node.getNodeName();
		int colon = name.indexOf(':');
		return colon >= 0 ? name.substring(colon + 1) : name;
	}

	private static void walk(Element element, Map<String, Context> contexts, List<Fact> facts, Map<String, String> symbolFacts, List<Fact> texts) {
		if ("context".equals(local(element)) && element.hasAttribute("id")) {
			contexts.put(element.getAttribute("id"), context(element));
			return;
		}
		if (element.hasAttribute("contextRef")) {
			String name = local(element);
			String raw = element.getTextContent() == null ? "" : element.getTextContent().trim();
			String nil = element.getAttributeNS("http://www.w3.org/2001/XMLSchema-instance", "nil");
			if (!raw.isEmpty() && !"true".equals(nil) && !"1".equals(nil)) {
				if (SYMBOL_ELEMENTS.contains(name)) {
					symbolFacts.putIfAbsent(name, raw.toUpperCase(Locale.ROOT));
				}
				BigDecimal value = number(raw);
				if (value != null) {
					String scale = element.getAttribute("scale");
					if (!scale.isEmpty()) {
						try {
							value = value.scaleByPowerOfTen(Integer.parseInt(scale));
						} catch (NumberFormatException e) {
							// an unreadable scale: the value stays as filed
						}
					}
					String sign = element.getAttribute("sign");
					if ("-".equals(sign) || "−".equals(sign)) {
						value = value.abs().negate();
					}
					facts.add(new Fact(name, element.getNodeName(), element.getAttribute("contextRef"), blankToNull(element.getAttribute("unitRef")), blankToNull(element.getAttribute("decimals")), raw, value));
				} else {
					texts.add(new Fact(name, element.getNodeName(), element.getAttribute("contextRef"), null, null, raw, null));
				}
			}
		}
		NodeList children = element.getChildNodes();
		for (int i = 0; i < children.getLength(); i++) {
			if (children.item(i) instanceof Element child) {
				walk(child, contexts, facts, symbolFacts, texts);
			}
		}
	}

	private static Context context(Element element) {
		String[] found = new String[3];
		boolean[] dimensional = { false };
		scan(element, found, dimensional);
		LocalDate start = date(found[0]);
		LocalDate end = date(found[2] != null ? found[2] : found[1]);
		boolean instant = found[2] != null;
		return new Context(element.getAttribute("id"), start, end, instant, dimensional[0]);
	}

	// found[0] = start date, found[1] = end date, found[2] = instant
	private static void scan(Element element, String[] found, boolean[] dimensional) {
		NodeList children = element.getChildNodes();
		for (int i = 0; i < children.getLength(); i++) {
			if (children.item(i) instanceof Element child) {
				String name = local(child);
				switch (name) {
				case "startDate" -> found[0] = child.getTextContent().trim();
				case "endDate" -> found[1] = child.getTextContent().trim();
				case "instant" -> found[2] = child.getTextContent().trim();
				case "explicitMember", "typedMember" -> dimensional[0] = true;
				default -> {
				}
				}
				scan(child, found, dimensional);
			}
		}
	}

	private static LocalDate date(String text) {
		if (text == null || !text.matches("\\d{4}-\\d{2}-\\d{2}")) {
			return null;
		}
		try {
			return LocalDate.parse(text);
		} catch (DateTimeParseException e) {
			return null;
		}
	}

	private static BigDecimal number(String text) {
		String value = text.replace(",", "").trim();
		if (!value.matches("[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?")) {
			return null;
		}
		try {
			return new BigDecimal(value);
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static String blankToNull(String text) {
		return text == null || text.isBlank() ? null : text;
	}

	private static boolean hasFacts(List<Fact> facts, String contextId) {
		return facts.stream().anyMatch(f -> f.context().equals(contextId));
	}

	// The context of the reporting period itself: OneD when it is a clean period with facts, else the shortest clean period that has facts (the latest when equal).
	private static Context currentDuration(Map<String, Context> contexts, List<Fact> facts) {
		Context oneD = contexts.get("OneD");
		if (oneD != null && oneD.start() != null && oneD.end() != null && !oneD.instant() && !oneD.dimensional() && hasFacts(facts, "OneD")) {
			return oneD;
		}
		return contexts.values().stream().filter(c -> c.start() != null && c.end() != null && !c.instant() && !c.dimensional() && !c.end().isBefore(c.start()) && hasFacts(facts, c.id()))
				.min(Comparator.comparingLong((Context c) -> c.end().toEpochDay() - c.start().toEpochDay()).thenComparing(Context::end, Comparator.reverseOrder())).orElse(null);
	}

	// The balance sheet date: the preferred context when it is a clean instant on the period's last day, else any such instant that has facts.
	private static Context instantFor(Map<String, Context> contexts, List<Fact> facts, String preferred, LocalDate periodEnd) {
		Context p = contexts.get(preferred);
		if (p != null && p.instant() && periodEnd.equals(p.end()) && !p.dimensional() && hasFacts(facts, preferred)) {
			return p;
		}
		return contexts.values().stream().filter(c -> c.instant() && periodEnd.equals(c.end()) && !c.dimensional() && hasFacts(facts, c.id())).findFirst().orElse(null);
	}

	private static void add(Map<String, Figure> figures, String field, List<Fact> facts, String contextId) {
		for (String alias : FACTS.get(field)) {
			for (Fact fact : facts) {
				if (fact.context().equals(contextId) && fact.name().equals(alias)) {
					figures.put(field, new Figure(fact.value(), fact.raw(), fact.unit(), fact.decimals(), fact.context(), fact.qualified()));
					return;
				}
			}
		}
	}
}
