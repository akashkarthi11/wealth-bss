package com.wealth.bss.config;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wealth.common.model.dto.invest.BondLookupDto;
import com.wealth.common.model.dto.invest.BondPartDto;
import com.wealth.common.model.dto.invest.BondSourceDto;
import com.wealth.common.model.dto.invest.BondTermsDto;

// Reads what the pages of a web search say about one bond and keeps, field by field, the value most pages agree on. Pure: no network, nothing saved.
public final class BondTermsReader {

	public static final Pattern ISIN = Pattern.compile("^[A-Z]{2}[A-Z0-9]{9}[0-9]$");
	public static final List<String> FREQUENCIES = List.of("monthly", "quarterly", "half_yearly", "yearly", "on_maturity");
	public static final List<String> COUPON_TYPES = List.of("fixed", "floating", "zero");
	public static final List<String> SENIORITIES = List.of("senior", "subordinated");
	public static final int ISSUER_MAX = 120;
	public static final int RATING_MAX = 40;
	public static final int AGENCY_MAX = 60;

	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final BigDecimal HUNDRED = new BigDecimal("100");
	private static final int FIRST_YEAR = 1990;
	private static final int LAST_YEAR = 2150;

	private BondTermsReader() {
	}

	public static String searchQuery(String query) {
		return query + " bond NCD ISIN coupon rate interest payment frequency maturity date face value credit rating";
	}

	public static String summaryQuestion(String query) {
		return "From this page only, give the terms of the bond or non-convertible debenture \"" + query + "\". Use null for anything the page does not state; do not guess. "
				+ "couponPercent is the yearly coupon (interest) rate in percent, not the yield. Dates are YYYY-MM-DD. "
				+ "If the principal is repaid in instalments before maturity (amortising), list every instalment in repaymentParts; if it is repaid once at maturity, leave repaymentParts null.";
	}

	// The shape asked of each page's summary.
	public static ObjectNode schema() {
		ObjectNode schema = MAPPER.createObjectNode();
		schema.put("type", "object");
		ObjectNode fields = schema.putObject("properties");
		field(fields, "isin", "string", "The ISIN of this bond, 12 characters");
		field(fields, "issuer", "string", "The company or body that issued the bond");
		field(fields, "faceValue", "number", "Face value of one bond in rupees");
		field(fields, "couponPercent", "number", "Yearly coupon rate in percent, for example 9.75");
		field(fields, "couponType", "string", "fixed, floating or zero").putArray("enum").add("fixed").add("floating").add("zero");
		ObjectNode paid = field(fields, "payoutFrequency", "string", "How often the interest is paid");
		FREQUENCIES.forEach(paid.putArray("enum")::add);
		field(fields, "issueDate", "string", "Issue or allotment date, YYYY-MM-DD");
		field(fields, "maturityDate", "string", "Maturity or redemption date, YYYY-MM-DD");
		field(fields, "repayment", "string", "at_maturity when the whole principal is repaid on the maturity date, in_parts when it is repaid in instalments before or at maturity")
				.putArray("enum").add("at_maturity").add("in_parts");
		ObjectNode parts = field(fields, "repaymentParts", "array", "Only when the principal is repaid in instalments: every instalment, with its date and its share of the face value in percent "
				+ "(convert a rupee amount using the face value); null otherwise");
		ObjectNode part = parts.putObject("items");
		part.put("type", "object");
		ObjectNode partFields = part.putObject("properties");
		field(partFields, "date", "string", "The date of the instalment, YYYY-MM-DD");
		field(partFields, "percent", "number", "The share of the face value repaid that day, in percent");
		field(fields, "secured", "boolean", "True when the bond is secured");
		field(fields, "seniority", "string", "senior or subordinated").putArray("enum").add("senior").add("subordinated");
		field(fields, "rating", "string", "Credit rating, for example A or AA-");
		field(fields, "ratingAgency", "string", "The agency that gave the rating");
		return schema;
	}

	private static ObjectNode field(ObjectNode fields, String name, String type, String description) {
		ObjectNode field = fields.putObject(name);
		field.put("type", type);
		field.put("description", description);
		return field;
	}

	// One page of the search: its address, its title and the terms its summary states (null when the summary is missing, is not JSON or states none).
	public static BondSourceDto page(JsonNode result) {
		BondSourceDto page = new BondSourceDto();
		// Only a web address is passed on: the screen shows it as a link.
		String url = result.path("url").asText("").trim();
		page.setUrl(url.startsWith("https://") || url.startsWith("http://") ? url : "");
		page.setTitle(result.path("title").asText(""));
		JsonNode said = summary(result.path("summary"));
		if (said == null) {
			return page;
		}
		BondTermsDto terms = new BondTermsDto();
		String isin = text(said, "isin", RATING_MAX);
		terms.setIsin(isin != null && ISIN.matcher(isin.toUpperCase(Locale.ROOT)).matches() ? isin.toUpperCase(Locale.ROOT) : null);
		terms.setIssuer(text(said, "issuer", ISSUER_MAX));
		BigDecimal face = number(said, "faceValue");
		terms.setFaceValue(face != null && face.signum() > 0 ? face : null);
		BigDecimal coupon = number(said, "couponPercent");
		terms.setCouponPercent(coupon != null && coupon.signum() >= 0 && coupon.compareTo(HUNDRED) < 0 ? coupon : null);
		terms.setCouponType(oneOf(text(said, "couponType", RATING_MAX), COUPON_TYPES));
		terms.setPayoutFrequency(frequency(text(said, "payoutFrequency", RATING_MAX)));
		terms.setIssueDate(day(text(said, "issueDate", RATING_MAX)));
		terms.setMaturityDate(day(text(said, "maturityDate", RATING_MAX)));
		terms.setRepayment(oneOf(text(said, "repayment", RATING_MAX), List.of("at_maturity", "in_parts")));
		terms.setParts(parts(said.path("repaymentParts")));
		terms.setSecured(said.path("secured").isBoolean() ? said.path("secured").asBoolean() : null);
		terms.setSeniority(seniority(text(said, "seniority", RATING_MAX)));
		terms.setRating(text(said, "rating", RATING_MAX));
		terms.setRatingAgency(text(said, "ratingAgency", AGENCY_MAX));
		boolean any = terms.getIsin() != null || terms.getIssuer() != null || terms.getFaceValue() != null || terms.getCouponPercent() != null || terms.getPayoutFrequency() != null
				|| terms.getIssueDate() != null || terms.getMaturityDate() != null || terms.getRating() != null || !terms.getParts().isEmpty();
		page.setTerms(any ? terms : null);
		return page;
	}

	// Fills terms, unconfirmed, disagreements and found from the pages already in the result. When an ISIN was looked up, a page that states another ISIN is not counted.
	public static void agree(BondLookupDto result, String wantedIsin) {
		List<BondTermsDto> said = new ArrayList<>();
		List<String> urls = new ArrayList<>();
		for (BondSourceDto page : result.getSources()) {
			BondTermsDto terms = page.getTerms();
			if (terms != null && (wantedIsin == null || terms.getIsin() == null || wantedIsin.equals(terms.getIsin()))) {
				said.add(terms);
				if (!page.getUrl().isEmpty()) {
					urls.add(page.getUrl());
				}
			}
		}
		BondTermsDto agreed = new BondTermsDto();
		List<String> one = result.getUnconfirmed();
		List<String> differ = result.getDisagreements();
		agreed.setIsin(wantedIsin != null ? wantedIsin : pick("ISIN", said, BondTermsDto::getIsin, value -> value, one, differ));
		agreed.setFaceValue(pick("Face value", said, BondTermsDto::getFaceValue, BondTermsReader::plain, one, differ));
		agreed.setCouponPercent(pick("Coupon rate", said, BondTermsDto::getCouponPercent, value -> plain(value) + "%", one, differ));
		agreed.setPayoutFrequency(pick("Interest paid", said, BondTermsDto::getPayoutFrequency, value -> value.replace('_', ' '), one, differ));
		agreed.setMaturityDate(pick("Maturity date", said, BondTermsDto::getMaturityDate, value -> value, one, differ));
		agreed.setIssueDate(pick("Issue date", said, BondTermsDto::getIssueDate, value -> value, one, differ));
		// A list of parts stated by pages: the one most pages give. Its presence means the principal is repaid in parts.
		List<BondPartDto> parts = pick("Principal repayment parts", said, page -> page.getParts().isEmpty() ? null : page.getParts(), BondTermsReader::partsKey, one, differ);
		agreed.setParts(parts == null ? new ArrayList<>() : parts);
		String repayment = pick(null, said, BondTermsDto::getRepayment, value -> value, one, differ);
		agreed.setRepayment(parts != null ? "in_parts" : repayment);
		// Names and ratings are written many ways: the commonest wording is kept and no difference is reported.
		agreed.setIssuer(pick(null, said, BondTermsDto::getIssuer, BondTermsReader::letters, one, differ));
		agreed.setCouponType(pick(null, said, BondTermsDto::getCouponType, value -> value, one, differ));
		agreed.setSecured(pick(null, said, BondTermsDto::getSecured, value -> value ? "yes" : "no", one, differ));
		agreed.setSeniority(pick(null, said, BondTermsDto::getSeniority, value -> value, one, differ));
		agreed.setRating(pick(null, said, BondTermsDto::getRating, BondTermsReader::letters, one, differ));
		agreed.setRatingAgency(pick(null, said, BondTermsDto::getRatingAgency, BondTermsReader::letters, one, differ));
		agreed.setSourceUrls(urls);
		result.setTerms(agreed);
		result.setFound(agreed.getFaceValue() != null || agreed.getCouponPercent() != null || agreed.getPayoutFrequency() != null || agreed.getMaturityDate() != null);
	}

	// The value most pages give (the earliest page wins a tie). With a label, a field only one page states is listed as unconfirmed and a field with two values as a disagreement.
	private static <T> T pick(String label, List<BondTermsDto> pages, Function<BondTermsDto, T> field, Function<T, String> shown, List<String> unconfirmed, List<String> disagreements) {
		Map<String, Integer> counts = new LinkedHashMap<>();
		Map<String, T> values = new LinkedHashMap<>();
		int stated = 0;
		for (BondTermsDto page : pages) {
			T value = field.apply(page);
			if (value != null) {
				String key = shown.apply(value);
				counts.merge(key, 1, Integer::sum);
				values.putIfAbsent(key, value);
				stated++;
			}
		}
		String best = null;
		for (Map.Entry<String, Integer> entry : counts.entrySet()) {
			if (best == null || entry.getValue() > counts.get(best)) {
				best = entry.getKey();
			}
		}
		if (label != null && stated == 1) {
			unconfirmed.add(label);
		}
		if (label != null && counts.size() > 1) {
			List<String> parts = new ArrayList<>();
			counts.forEach((key, count) -> parts.add(key + " on " + count + (count == 1 ? " page" : " pages")));
			disagreements.add(label + ": " + String.join(", ", parts));
		}
		return best == null ? null : values.get(best);
	}

	// The instalments a page states, oldest first: each needs a believable date and a percent above 0 up to 100, else the whole list is dropped (a half-read list would be wrong).
	static List<BondPartDto> parts(JsonNode node) {
		List<BondPartDto> parts = new ArrayList<>();
		if (!node.isArray()) {
			return parts;
		}
		for (JsonNode item : node) {
			String due = day(text(item, "date", RATING_MAX));
			BigDecimal percent = number(item, "percent");
			if (due == null || percent == null || percent.signum() <= 0 || percent.compareTo(HUNDRED) > 0) {
				return new ArrayList<>();
			}
			BondPartDto part = new BondPartDto();
			part.setDueOn(due);
			part.setPercent(percent);
			parts.add(part);
		}
		parts.sort(Comparator.comparing(BondPartDto::getDueOn));
		return parts;
	}

	private static String partsKey(List<BondPartDto> parts) {
		List<String> keys = new ArrayList<>();
		parts.forEach(part -> keys.add(part.getDueOn() + " " + plain(part.getPercent())));
		return String.join(", ", keys);
	}

	// The summary as JSON: Exa sends it as text holding JSON; an object is taken as it is. Null when it is neither.
	private static JsonNode summary(JsonNode summary) {
		if (summary.isObject()) {
			return summary;
		}
		String text = summary.asText("").trim();
		int open = text.indexOf('{');
		int close = text.lastIndexOf('}');
		if (open < 0 || close <= open) {
			return null;
		}
		try {
			JsonNode read = MAPPER.readTree(text.substring(open, close + 1));
			return read != null && read.isObject() ? read : null;
		} catch (JsonProcessingException e) {
			return null;
		}
	}

	private static String text(JsonNode said, String name, int max) {
		JsonNode node = said.path(name);
		String value = node.isTextual() || node.isNumber() ? node.asText("").trim() : "";
		boolean empty = value.isEmpty() || value.length() > max || "null".equalsIgnoreCase(value) || "n/a".equalsIgnoreCase(value) || "unknown".equalsIgnoreCase(value);
		return empty ? null : value;
	}

	// A number, or text holding one ("9.75%", "10,000"); null when it is neither.
	private static BigDecimal number(JsonNode said, String name) {
		JsonNode node = said.path(name);
		if (node.isNumber()) {
			return node.decimalValue();
		}
		String digits = node.isTextual() ? node.asText("").replaceAll("[^0-9.]", "") : "";
		try {
			return digits.isEmpty() ? null : new BigDecimal(digits);
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static String oneOf(String value, List<String> allowed) {
		String lower = value == null ? "" : value.toLowerCase(Locale.ROOT);
		return allowed.contains(lower) ? lower : null;
	}

	// Half-yearly and semi-annual are tested before yearly and annual, which they contain.
	static String frequency(String value) {
		String lower = value == null ? "" : value.toLowerCase(Locale.ROOT);
		if (lower.contains("half") || lower.contains("semi")) {
			return "half_yearly";
		}
		if (lower.contains("quarter")) {
			return "quarterly";
		}
		if (lower.contains("month")) {
			return "monthly";
		}
		if (lower.contains("annual") || lower.contains("year")) {
			return "yearly";
		}
		return lower.contains("maturity") || lower.contains("cumulative") ? "on_maturity" : null;
	}

	private static String seniority(String value) {
		String lower = value == null ? "" : value.toLowerCase(Locale.ROOT);
		if (lower.contains("subordinat")) {
			return "subordinated";
		}
		return lower.contains("senior") ? "senior" : null;
	}

	// YYYY-MM-DD of a believable year, else null.
	public static String day(String value) {
		if (value == null) {
			return null;
		}
		try {
			LocalDate day = LocalDate.parse(value.trim());
			return day.getYear() < FIRST_YEAR || day.getYear() > LAST_YEAR ? null : day.toString();
		} catch (DateTimeParseException e) {
			return null;
		}
	}

	private static String plain(BigDecimal value) {
		return value.stripTrailingZeros().toPlainString();
	}

	// Letters and digits only, lower case: "B.N. Agritech Limited" and "BN Agritech Ltd" count as the same name.
	private static String letters(String value) {
		return value.toLowerCase(Locale.ROOT).replace("limited", "ltd").replaceAll("[^a-z0-9]", "");
	}
}
