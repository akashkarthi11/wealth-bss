package com.wealth.bss.serviceimplement;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthInvestmentDao;
import com.wealth.bss.common.model.dao.IfWealthResearchSourceDao;
import com.wealth.bss.common.model.entity.WealthDailyCloseEntity;
import com.wealth.bss.common.model.entity.WealthInstrumentEntity;
import com.wealth.bss.common.model.entity.WealthResearchSourceEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfStockAdvisorPackService;
import com.wealth.common.logger.KarthiLogger;

@Service
public class StockAdvisorPackServiceImple implements IfStockAdvisorPackService {

	private static final KarthiLogger LOGGER = new KarthiLogger(StockAdvisorPackServiceImple.class);
	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final Set<String> GOLD = Set.of("TATAGOLD", "GOLDBEES", "GOLDIETF", "GOLDCASE", "HDFCGOLD", "AXISGOLD", "SETFGOLD", "KOTAKGOLD", "LICMFGOLD");
	private static final Set<String> SILVER = Set.of("TATSILV", "SILVERBEES", "SILVERIETF", "SILVERCASE", "HDFCSILVER", "AXISSILVER");
	private static final Pattern GOLD_NAME = Pattern.compile("gold\\s*(etf|exchange traded fund)", Pattern.CASE_INSENSITIVE);
	private static final Pattern SILVER_NAME = Pattern.compile("silver\\s*(etf|exchange traded fund)", Pattern.CASE_INSENSITIVE);
	private static final List<String> SHARE_REQUIRED = List.of("market_price", "financial_statement", "technical_indicator");
	private static final List<String> ETF_REQUIRED = List.of("market_price", "expense_ratio", "tracking_error", "liquidity_spread", "nav_premium_discount", "underlying_exposure", "commodity_drivers");
	private static final long HOUR = 3_600_000L;
	private static final int EXCERPT_CHARS = 600;

	private final IfWealthInvestmentDao investmentDao;
	private final IfWealthResearchSourceDao sourceDao;
	private final Clock clock;

	@Autowired
	public StockAdvisorPackServiceImple(IfWealthInvestmentDao investmentDao, IfWealthResearchSourceDao sourceDao) {
		this(investmentDao, sourceDao, Clock.systemUTC());
	}

	StockAdvisorPackServiceImple(IfWealthInvestmentDao investmentDao, IfWealthResearchSourceDao sourceDao, Clock clock) {
		this.investmentDao = investmentDao;
		this.sourceDao = sourceDao;
		this.clock = clock;
	}

	@Override
	public Map<String, Object> build(WealthInstrumentEntity instrument) {
		long now = clock.millis();
		String symbol = instrument.getSymbol();
		List<Map<String, Object>> prices = new ArrayList<>();
		boolean freshPrice = false;
		for (WealthDailyCloseEntity price : investmentDao.findLatestPrices(instrument.getId())) {
			boolean fresh = price.getFetchedAt() != null && now >= price.getFetchedAt().getTime() && withinLimit("market_price", price.getFetchedAt().getTime(), now);
			freshPrice |= fresh;
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("price", price.getPrice());
			row.put("currency", "INR");
			row.put("as_of", iso(price.getAsOf()));
			row.put("fetched_at", iso(price.getFetchedAt()));
			row.put("source", price.getSource());
			row.put("status", fresh ? "fresh" : "stale");
			prices.add(row);
		}
		List<Map<String, Object>> sources = new ArrayList<>();
		List<Map<String, Object>> refs = new ArrayList<>();
		Set<String> verified = new LinkedHashSet<>();
		String company = null;
		for (WealthResearchSourceEntity source : sourceDao.findPackSources(symbol)) {
			Timestamp counted = counts(source);
			if (counted == null || !withinLimit(source.getSourceType(), counted.getTime(), now)) {
				continue;
			}
			boolean ok = WealthServiceConstants.SOURCE_VERIFIED.equals(source.getVerificationStatus());
			if (ok) {
				verified.add(source.getSourceType());
			}
			JsonNode evidence = evidence(source);
			if (company == null && evidence.path("company").isTextual() && !evidence.path("company").asText().isBlank()) {
				company = evidence.path("company").asText().trim();
			}
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("id", source.getId());
			row.put("source_type", source.getSourceType());
			row.put("title", source.getTitle());
			row.put("url", source.getUrl());
			row.put("publisher", source.getPublisher());
			row.put("published_at", iso(source.getPublishedAt()));
			row.put("retrieved_at", iso(source.getRetrievedAt()));
			row.put("excerpt", source.getExcerpt() == null ? null : source.getExcerpt().substring(0, Math.min(EXCERPT_CHARS, source.getExcerpt().length())));
			row.put("evidence", evidence);
			row.put("verification_status", source.getVerificationStatus());
			sources.add(row);
			Map<String, Object> ref = new LinkedHashMap<>();
			ref.put("type", source.getSourceType());
			ref.put("id", source.getId());
			ref.put("title", source.getTitle());
			ref.put("url", source.getUrl());
			ref.put("status", source.getVerificationStatus());
			ref.put("as_of", iso(counted));
			refs.add(ref);
		}
		if (freshPrice) {
			verified.add("market_price");
		}
		String assetType = assetType(symbol, company);
		List<String> required = "indian_equity".equals(assetType) ? SHARE_REQUIRED : ETF_REQUIRED;
		List<String> missing = new ArrayList<>();
		for (String type : required) {
			if (!verified.contains(type)) {
				missing.add(type);
			}
		}
		Map<String, Object> shown = new LinkedHashMap<>();
		shown.put("ticker", symbol);
		shown.put("name", company == null ? symbol : company);
		shown.put("currency", "INR");
		shown.put("exchange", instrument.getExchange());
		Map<String, Object> pack = new LinkedHashMap<>();
		pack.put("captured_at", Instant.ofEpochMilli(now).toString());
		pack.put("instrument", shown);
		pack.put("asset_type", assetType);
		pack.put("prices", prices);
		pack.put("sources", sources);
		pack.put("required_evidence_types", required);
		pack.put("verified_evidence_types", new ArrayList<>(verified));
		pack.put("missing_evidence_types", missing);
		pack.put("action_gate", missing.isEmpty() ? "EVIDENCE_READY" : "DATA_REQUIRED");
		pack.put("evidence_refs", refs);
		LOGGER.info("Evidence pack built: " + pack.get("action_gate") + ", " + sources.size() + " sources");
		return pack;
	}

	// Prices and technical figures are refreshed on every collection, so their age is the retrieval time; a filing, statement, announcement or news item is as old as the day it was published.
	private static Timestamp counts(WealthResearchSourceEntity source) {
		boolean refreshed = WealthServiceConstants.SOURCE_TYPE_TECHNICAL.equals(source.getSourceType()) || "market_price".equals(source.getSourceType());
		return refreshed ? source.getRetrievedAt() : source.getPublishedAt() != null ? source.getPublishedAt() : source.getRetrievedAt();
	}

	private static final ZoneId MARKET_ZONE = ZoneId.of("Asia/Kolkata");

	private static boolean withinLimit(String type, long countedMillis, long nowMillis) {
		long ageMillis = nowMillis - countedMillis;
		if (ageMillis < -HOUR) {
			return false;
		}
		if ("market_price".equals(type) || "technical_indicator".equals(type)) {
			ageMillis -= weekendMillisBetween(countedMillis, nowMillis);
		}
		long hours = switch (type) {
		case "market_price", "technical_indicator" -> 36;
		case "financial_statement", "segment_results", "financial_history", "exchange_filing", "company_filing" -> 24 * 400;
		case "news" -> 24 * 14;
		case "corporate_announcement" -> 24 * 120;
		case "shareholding_pattern" -> 24 * 150;
		default -> 24 * 45;
		};
		return ageMillis <= hours * HOUR;
	}

	// Saturdays and Sundays fully spanned between two instants, in market-local days: a stock's last trading-day close
	// stays fresh over the weekend instead of tripping the gate just because the exchange was closed.
	private static long weekendMillisBetween(long fromMillis, long toMillis) {
		LocalDate from = Instant.ofEpochMilli(fromMillis).atZone(MARKET_ZONE).toLocalDate();
		LocalDate to = Instant.ofEpochMilli(toMillis).atZone(MARKET_ZONE).toLocalDate();
		long weekendDays = 0;
		for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
			if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) {
				weekendDays++;
			}
		}
		return weekendDays * 24 * HOUR;
	}

	static String assetType(String symbol, String name) {
		String ticker = symbol == null ? "" : symbol.toUpperCase(Locale.ROOT);
		String label = name == null ? "" : name;
		if (GOLD.contains(ticker) || GOLD_NAME.matcher(label).find()) {
			return "gold_etf";
		}
		if (SILVER.contains(ticker) || SILVER_NAME.matcher(label).find()) {
			return "silver_etf";
		}
		return label.toLowerCase(Locale.ROOT).matches(".*\\betf\\b.*") ? "other_etf" : "indian_equity";
	}

	private static JsonNode evidence(WealthResearchSourceEntity source) {
		try {
			return MAPPER.readTree(source.getEvidence() == null ? "{}" : source.getEvidence());
		} catch (Exception e) {
			return MAPPER.createObjectNode();
		}
	}

	private static String iso(Timestamp time) {
		return time == null ? null : time.toInstant().toString();
	}
}
