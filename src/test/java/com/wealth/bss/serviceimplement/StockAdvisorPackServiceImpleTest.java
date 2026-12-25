package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthInvestmentDao;
import com.wealth.bss.common.model.dao.IfWealthResearchSourceDao;
import com.wealth.bss.common.model.entity.WealthDailyCloseEntity;
import com.wealth.bss.common.model.entity.WealthInstrumentEntity;
import com.wealth.bss.common.model.entity.WealthResearchSourceEntity;

class StockAdvisorPackServiceImpleTest {

	private static final Instant NOW = Instant.parse("2026-11-30T12:00:00Z");

	private IfWealthInvestmentDao investments;
	private IfWealthResearchSourceDao sources;
	private StockAdvisorPackServiceImple service;
	private final List<WealthResearchSourceEntity> stored = new ArrayList<>();
	private final List<WealthDailyCloseEntity> prices = new ArrayList<>();

	@BeforeEach
	void setUp() {
		investments = mock(IfWealthInvestmentDao.class);
		sources = mock(IfWealthResearchSourceDao.class);
		service = new StockAdvisorPackServiceImple(investments, sources, Clock.fixed(NOW, ZoneOffset.UTC));
		when(investments.findLatestPrices("id-1")).thenReturn(prices);
		when(sources.findPackSources(org.mockito.ArgumentMatchers.anyString())).thenReturn(stored);
	}

	private static WealthInstrumentEntity instrument(String symbol) {
		WealthInstrumentEntity entity = new WealthInstrumentEntity();
		entity.setId("id-1");
		entity.setSymbol(symbol);
		entity.setExchange("NSE");
		return entity;
	}

	private void price(long fetchedHoursAgo) {
		WealthDailyCloseEntity row = new WealthDailyCloseEntity();
		row.setAsOf(Timestamp.from(NOW.minus(fetchedHoursAgo, ChronoUnit.HOURS)));
		row.setFetchedAt(Timestamp.from(NOW.minus(fetchedHoursAgo, ChronoUnit.HOURS)));
		row.setPrice(new BigDecimal("458.65"));
		row.setSource("angel-one");
		prices.add(row);
	}

	private void source(String type, String status, long publishedHoursAgo, long retrievedHoursAgo, String evidence) {
		WealthResearchSourceEntity row = new WealthResearchSourceEntity();
		row.setId("s" + stored.size());
		row.setTicker("HAL");
		row.setSourceType(type);
		row.setTitle(type + " title");
		row.setUrl("https://nsearchives.nseindia.in/" + type + stored.size());
		row.setPublisher("NSE");
		row.setPublishedAt(Timestamp.from(NOW.minus(publishedHoursAgo, ChronoUnit.HOURS)));
		row.setRetrievedAt(Timestamp.from(NOW.minus(retrievedHoursAgo, ChronoUnit.HOURS)));
		row.setExcerpt("x".repeat(900));
		row.setEvidence(evidence);
		row.setVerificationStatus(status);
		stored.add(row);
	}

	@SuppressWarnings("unchecked")
	private static List<String> list(Map<String, Object> pack, String key) {
		return (List<String>) pack.get(key);
	}

	@Test
	void aShareWithFreshVerifiedPriceStatementAndTechnicalsIsReadyAndTheCompanyNameComesFromTheStatement() {
		price(2);
		source("financial_statement", "verified", 24 * 20, 24 * 20, "{\"company\":\"Hindustan Aeronautics Limited\",\"figures\":{\"revenue\":{\"value\":76132500000}}}");
		source("technical_indicator", "verified", 30, 2, "{\"indicators\":{\"rsi14\":58.1}}");
		source("corporate_announcement", "unverified", 24 * 3, 24 * 3, "{}");
		source("corporate_action", "verified", 2, 2, "{\"changes\":[]}");

		Map<String, Object> pack = service.build(instrument("HAL"));

		assertEquals("EVIDENCE_READY", pack.get("action_gate"));
		assertEquals(List.of(), list(pack, "missing_evidence_types"));
		assertEquals(List.of("financial_statement", "technical_indicator", "corporate_action", "market_price"), list(pack, "verified_evidence_types"));
		assertEquals("indian_equity", pack.get("asset_type"));
		@SuppressWarnings("unchecked")
		Map<String, Object> shown = (Map<String, Object>) pack.get("instrument");
		assertEquals("Hindustan Aeronautics Limited", shown.get("name"));
		assertEquals("HAL", shown.get("ticker"));
		assertEquals(4, ((List<?>) pack.get("sources")).size());
		assertEquals(4, ((List<?>) pack.get("evidence_refs")).size());
		@SuppressWarnings("unchecked")
		Map<String, Object> first = ((List<Map<String, Object>>) pack.get("sources")).get(0);
		assertEquals(600, ((String) first.get("excerpt")).length(), "excerpts are cut");
		assertEquals("fresh", ((List<Map<String, Object>>) pack.get("prices")).get(0).get("status"));
	}

	@Test
	void theGateIsClosedWhenAKindOfEvidenceIsMissingStaleOrNotVerified() {
		// 100 hours old stays stale even after the largest possible weekend credit (one weekend, 48 hours).
		price(100);
		source("financial_statement", "unverified", 24 * 20, 24 * 20, "{}");
		source("technical_indicator", "verified", 110, 100, "{}");

		Map<String, Object> pack = service.build(instrument("HAL"));

		assertEquals("DATA_REQUIRED", pack.get("action_gate"));
		assertEquals(List.of("market_price", "financial_statement", "technical_indicator", "split_and_bonus_check"), list(pack, "missing_evidence_types"));
		assertEquals(1, ((List<?>) pack.get("sources")).size(), "the technical row is 100 hours old and left out");
		assertEquals("stale", ((List<Map<String, Object>>) pack.get("prices")).get(0).get("status"));
	}

	@Test
	void fridaysCloseStaysFreshOverTheWeekendInsteadOfTrippingTheGate() {
		// NOW is Sunday noon UTC; the price and technical figures are from Friday afternoon, 44 raw hours back -
		// past the 36 hour limit by the clock, but the exchange was closed Saturday and Sunday so nothing newer could exist.
		Clock sunday = Clock.fixed(Instant.parse("2026-11-29T12:00:00Z"), ZoneOffset.UTC);
		service = new StockAdvisorPackServiceImple(investments, sources, sunday);
		WealthDailyCloseEntity row = new WealthDailyCloseEntity();
		row.setAsOf(Timestamp.from(Instant.parse("2026-11-27T16:00:00Z")));
		row.setFetchedAt(Timestamp.from(Instant.parse("2026-11-27T16:00:00Z")));
		row.setPrice(new BigDecimal("458.65"));
		row.setSource("angel-one");
		prices.add(row);
		WealthResearchSourceEntity technical = new WealthResearchSourceEntity();
		technical.setId("s0");
		technical.setTicker("HAL");
		technical.setSourceType("technical_indicator");
		technical.setTitle("technical_indicator title");
		technical.setUrl("https://nsearchives.nseindia.in/technical0");
		technical.setPublisher("NSE");
		technical.setPublishedAt(Timestamp.from(Instant.parse("2026-11-27T16:00:00Z")));
		technical.setRetrievedAt(Timestamp.from(Instant.parse("2026-11-27T16:00:00Z")));
		technical.setExcerpt("x".repeat(900));
		technical.setEvidence("{}");
		technical.setVerificationStatus("verified");
		stored.add(technical);
		source("financial_statement", "verified", 24 * 20, 24 * 20, "{}");
		source("corporate_action", "verified", 2, 2, "{\"changes\":[]}");

		Map<String, Object> pack = service.build(instrument("HAL"));

		assertEquals("EVIDENCE_READY", pack.get("action_gate"));
		assertEquals("fresh", ((List<Map<String, Object>>) pack.get("prices")).get(0).get("status"));
	}

	@Test
	void announcementsAndNewsAreLeftOutWhenTheyAreOlderThanTheirLimit() {
		price(1);
		source("corporate_announcement", "unverified", 24 * 121, 1, "{}");
		source("corporate_announcement", "unverified", 24 * 119, 1, "{}");
		source("news", "unverified", 24 * 15, 1, "{}");
		source("news", "unverified", 24 * 13, 1, "{}");
		source("financial_statement", "verified", 24 * 399, 24 * 399, "{}");

		Map<String, Object> pack = service.build(instrument("HAL"));

		assertEquals(3, ((List<?>) pack.get("sources")).size(), "one announcement, one news item and the statement");
		assertTrue(list(pack, "verified_evidence_types").contains("financial_statement"));
	}

	@Test
	void aFundNeedsTheEtfEvidenceNobodyCollectsSoItStaysClosed() {
		price(1);

		Map<String, Object> pack = service.build(instrument("TATAGOLD"));

		assertEquals("gold_etf", pack.get("asset_type"));
		assertEquals("DATA_REQUIRED", pack.get("action_gate"));
		assertEquals(List.of("expense_ratio", "tracking_error", "liquidity_spread", "nav_premium_discount", "underlying_exposure", "commodity_drivers"), list(pack, "missing_evidence_types"));
	}

	@Test
	void theAssetTypeComesFromTheTickerSetsAndTheName() {
		assertEquals("gold_etf", StockAdvisorPackServiceImple.assetType("GOLDBEES", null));
		assertEquals("silver_etf", StockAdvisorPackServiceImple.assetType("TATSILV", "Tata Silver ETF"));
		assertEquals("silver_etf", StockAdvisorPackServiceImple.assetType("XYZ", "Some Silver Exchange Traded Fund"));
		assertEquals("other_etf", StockAdvisorPackServiceImple.assetType("NIFTYBEES", "Nippon Nifty 50 ETF"));
		assertEquals("indian_equity", StockAdvisorPackServiceImple.assetType("HAL", "Hindustan Aeronautics Limited"));
		assertEquals("indian_equity", StockAdvisorPackServiceImple.assetType("hal", null));
	}

	@Test
	void thePackNeverCarriesOwnerFigures() {
		price(1);

		String text = service.build(instrument("HAL")).toString();

		assertFalse(text.contains("quantity") || text.contains("current_value") || text.contains("portfolio") || text.contains("balance"), text);
	}

	private static final String BOSCH = "{\"changes\":[{\"ex_date\":\"2026-11-25\",\"shares_for_one\":5,\"subject\":\"Split\"},{\"ex_date\":\"2026-11-25\",\"shares_for_one\":4,\"subject\":\"Bonus 3:1\"}]}";
	private static final String FILED = "{\"company\":\"Bosch Limited\",\"figures\":{\"eps\":{\"value\":284.97,\"raw_value\":\"284.97\"},\"revenue\":{\"value\":76551000000}}}";

	private Map<String, Object> bosch(String changes, String historyChanges) {
		price(2);
		source("financial_statement", "verified", 24 * 20, 24 * 20, FILED);
		source("technical_indicator", "verified", 30, 2, "{}");
		source("financial_history", "verified", 24 * 9, 24 * 9, "{\"share_changes\":\"" + historyChanges + "\"}");
		if (changes != null) {
			source("corporate_action", "verified", 2, 2, changes);
		}
		return service.build(instrument("BOSCHLTD"));
	}

	@Test
	void afterASplitTheStatementsEarningsPerShareAreShownPerTodaysShare() {
		Map<String, Object> pack = bosch(BOSCH, "2026-11-25x4,2026-11-25x5");
		assertEquals("EVIDENCE_READY", pack.get("action_gate"));
		@SuppressWarnings("unchecked")
		com.fasterxml.jackson.databind.JsonNode shown = (com.fasterxml.jackson.databind.JsonNode) ((List<Map<String, Object>>) pack.get("sources")).get(0).get("evidence");
		assertEquals(14.2485, shown.path("figures").path("eps").path("value").asDouble(), 0.0001, "284.97 over 20");
		assertEquals(76551000000L, shown.path("figures").path("revenue").path("value").asLong(), "amounts of money do not change");
	}

	@Test
	void aHistoryFromBeforeTheSplitClosesTheGateInsteadOfGivingAWrongPriceToEarnings() {
		Map<String, Object> pack = bosch(BOSCH, "");
		assertEquals("DATA_REQUIRED", pack.get("action_gate"));
		assertTrue(list(pack, "missing_evidence_types").contains("split_and_bonus_check"));
	}

	@Test
	void aShareNeverCheckedForSplitsClosesTheGate() {
		Map<String, Object> pack = bosch(null, "");
		assertEquals("DATA_REQUIRED", pack.get("action_gate"));
		assertEquals(List.of("split_and_bonus_check"), list(pack, "missing_evidence_types"));
	}

	@Test
	void aPriceFromBeforeTheExDateWithAHistoryAlreadyBroughtToTheNewShareClosesTheGate() {
		Map<String, Object> pack = bosch("{\"changes\":[{\"ex_date\":\"2026-12-02\",\"shares_for_one\":2,\"subject\":\"Bonus 1:1\"}]}", "2026-12-02x2");
		assertEquals(List.of("split_and_bonus_check"), list(pack, "missing_evidence_types"));
	}
}
