package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthDiscover2Dao;
import com.wealth.bss.common.model.dao.IfWealthResearchSourceDao;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.common.model.entity.WealthDiscover2StockEntity;
import com.wealth.bss.config.AiAgentClient.AgentFailure;
import com.wealth.bss.config.Discover2AgentClient;
import com.wealth.bss.config.NseFilingClient;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.nexus.service.IfNexusCacheService;
import com.wealth.bss.serviceinterface.IfDiscover2FinancialsService;
import com.wealth.bss.serviceinterface.IfStockEvidenceService;
import com.wealth.common.generic.KarthiException;

class Discover2JobServiceImpleTest {

	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final String ARCHIVE = "https://archive.test";
	// Thursday evening, after the day's files are out.
	private static final Instant NOW = ZonedDateTime.parse("2026-12-03T22:00:00+05:30[Asia/Kolkata]").toInstant();

	private IfWealthDiscover2Dao dao;
	private NseFilingClient nse;
	private IfStockEvidenceService evidence;
	private IfDiscover2FinancialsService financials;
	private IfWealthResearchSourceDao sourceDao;
	private IfWealthConnectionDao connectionDao;
	private SettingsCipher cipher;
	private Discover2AgentClient agent;
	private IfNexusCacheService cache;
	private Discover2JobServiceImple service;

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthDiscover2Dao.class);
		when(dao.findSetting("shortlist_size")).thenReturn(null);
		nse = mock(NseFilingClient.class);
		evidence = mock(IfStockEvidenceService.class);
		financials = mock(IfDiscover2FinancialsService.class);
		when(financials.collect(anyString(), any())).thenReturn("history stored, 9 filings");
		sourceDao = mock(IfWealthResearchSourceDao.class);
		connectionDao = mock(IfWealthConnectionDao.class);
		cipher = mock(SettingsCipher.class);
		agent = mock(Discover2AgentClient.class);
		cache = mock(IfNexusCacheService.class);
		when(cipher.decrypt("enc")).thenReturn("secret");
		service = new Discover2JobServiceImple(dao, nse, evidence, financials, sourceDao, connectionDao, cipher, agent, cache, "service-key", Clock.fixed(NOW, ZoneId.of("Asia/Kolkata")), ARCHIVE, Runnable::run);
		WealthConnectionEntity ai = new WealthConnectionEntity();
		ai.setProvider("ai-agent");
		ai.setEnabled(true);
		ai.setCredentialEnc("enc");
		ai.setBaseUrl("https://agent.test");
		WealthConnectionEntity angel = new WealthConnectionEntity();
		angel.setProvider(com.wealth.bss.constants.WealthServiceConstants.BROKER_ANGEL_ONE);
		angel.setOwnerUserId("owner-1");
		when(connectionDao.findAll()).thenReturn(List.of(ai, angel));
	}

	private static WealthDiscover2StockEntity share(String symbol, String status, String notes) {
		WealthDiscover2StockEntity s = new WealthDiscover2StockEntity();
		s.setSymbol(symbol);
		s.setName(symbol + " Ltd");
		s.setIndustry("Capital Goods");
		s.setStatus(status);
		s.setClosePrice(new BigDecimal("100"));
		s.setNotes(notes == null ? "{}" : notes);
		return s;
	}

	private static Map<String, Object> scan(String status) {
		Map<String, Object> scan = new HashMap<>();
		scan.put("ID", "scan-1");
		scan.put("STATUS", status);
		scan.put("STARTED_AT", Timestamp.from(NOW.minus(Duration.ofHours(1))));
		return scan;
	}

	@Test
	void theTickNeedsTheServiceKeyAndRunsOneRound() {
		assertThrows(KarthiException.class, () -> service.runDue("wrong"));
		assertThrows(KarthiException.class, () -> service.runDue(null));
		when(cache.tryLock(anyString(), any())).thenReturn(false);
		assertEquals(0, service.runDue("service-key"), "another tick holds the lock");
		when(cache.tryLock(anyString(), any())).thenReturn(true);
		assertEquals(1, service.runDue("service-key"));
	}

	@Test
	void thePriceFilesAreReadByPosition() {
		String day = "SYMBOL, SERIES, DATE1, PREV_CLOSE, OPEN_PRICE, HIGH_PRICE, LOW_PRICE, LAST_PRICE, CLOSE_PRICE, AVG_PRICE, TTL_TRD_QNTY, TURNOVER_LACS, NO_OF_TRADES, DELIV_QTY, DELIV_PER\n"
				+ "AAA, EQ, 03-Dec-2026, 10, 10, 11, 9, 10, 10.50, 10, 1000, 250.5, 10, 600, 60.00\n"
				+ "BBB, BE, 03-Dec-2026, 10, 10, 11, 9, 10, 10.50, 10, 1000, 250.5, 10, 600, 60.00\n"
				+ "CCC, EQ, 03-Dec-2026, 10, 10, 11, 9, 10, 20.00, 10, 1000, 5.5, 10, -, -\n";
		Map<String, BigDecimal[]> figures = Discover2JobServiceImple.dayFigures(day);
		assertEquals(2, figures.size(), "the heading and the BE series are left out");
		assertEquals(new BigDecimal("10.50"), figures.get("AAA")[0]);
		assertEquals(new BigDecimal("250.5"), figures.get("AAA")[1]);
		assertEquals(new BigDecimal("60.00"), figures.get("AAA")[2]);
		assertNull(figures.get("CCC")[2], "a dash is no figure");
		Map<String, BigDecimal[]> ranges = Discover2JobServiceImple.highLow("notes\n\"AAA\",\"EQ\",\"   200.00\",\"05-NOV-2026\",\"   100.00\",\"13-JAN-2026\"\n\"BBB\",\"EQ\",\"-\",\"-\",\"-\",\"-\"\n");
		assertEquals(new BigDecimal("200.00"), ranges.get("AAA")[0]);
		assertEquals(new BigDecimal("100.00"), ranges.get("AAA")[1]);
		assertFalse(ranges.containsKey("BBB"));
	}

	@Test
	void theScoreOnlyOrdersTheShares() {
		BigDecimal high = new BigDecimal("200");
		BigDecimal low = new BigDecimal("100");
		BigDecimal mid = Discover2JobServiceImple.score(new BigDecimal("150"), high, low, new BigDecimal("500"), new BigDecimal("60"));
		BigDecimal atPeak = Discover2JobServiceImple.score(new BigDecimal("200"), high, low, new BigDecimal("500"), new BigDecimal("60"));
		BigDecimal brokenDown = Discover2JobServiceImple.score(new BigDecimal("101"), high, low, new BigDecimal("500"), new BigDecimal("60"));
		BigDecimal lowDelivery = Discover2JobServiceImple.score(new BigDecimal("150"), high, low, new BigDecimal("500"), new BigDecimal("10"));
		assertTrue(mid.compareTo(atPeak) > 0, "a share at its peak scores less");
		assertTrue(mid.compareTo(brokenDown) > 0, "a share near its low scores less");
		assertTrue(mid.compareTo(lowDelivery) > 0, "more delivery scores more");
		assertNull(Discover2JobServiceImple.score(null, high, low, null, null));
		assertNotNull(Discover2JobServiceImple.score(new BigDecimal("10"), null, null, null, null), "a priced share with no range still has a score");
	}

	@Test
	void withoutTheAgentConnectionNothingHappens() {
		when(connectionDao.findAll()).thenReturn(List.of());
		assertFalse(service.step());
		verify(dao, never()).findOpenScan();
	}

	@Test
	void aFinishedScanKeepsTheNextOneAwayForTwentyHours() {
		when(dao.findOpenScan()).thenReturn(null);
		Map<String, Object> latest = scan("done");
		when(dao.findLatestScan()).thenReturn(latest);
		assertFalse(service.step());
		verify(dao, never()).insertScan(anyInt(), anyInt(), any());
	}

	@Test
	void aNewScanScreensTheListAndShortlists() {
		when(dao.findOpenScan()).thenReturn(null);
		when(dao.findLatestScan()).thenReturn(null);
		StringBuilder list = new StringBuilder("Company Name,Industry,Symbol,Series,ISIN Code\n");
		StringBuilder day = new StringBuilder("SYMBOL, SERIES, DATE1, PREV_CLOSE, OPEN_PRICE, HIGH_PRICE, LOW_PRICE, LAST_PRICE, CLOSE_PRICE, AVG_PRICE, TTL_TRD_QNTY, TURNOVER_LACS, NO_OF_TRADES, DELIV_QTY, DELIV_PER\n");
		StringBuilder range = new StringBuilder("notes\n");
		for (int i = 0; i < 60; i++) {
			list.append("Co ").append(i).append(" Ltd,Capital Goods,S").append(i).append(",EQ,INE00").append(i).append("\n");
			day.append("S").append(i).append(", EQ, 03-Dec-2026, 10, 10, 11, 9, 10, 150.00, 10, 1000, 900.0, 10, 600, 60.00\n");
			range.append("\"S").append(i).append("\",\"EQ\",\"200.00\",\"05-NOV-2026\",\"100.00\",\"13-JAN-2026\"\n");
		}
		when(nse.csv(ARCHIVE + "/content/indices/ind_niftytotalmarket_list.csv")).thenReturn(list.toString());
		when(nse.csv(ARCHIVE + "/products/content/sec_bhavdata_full_03122026.csv")).thenReturn(day.toString());
		when(nse.csv(ARCHIVE + "/content/CM_52_wk_High_low_03122026.csv")).thenReturn(range.toString());
		when(dao.countByStatus()).thenReturn(Map.of("shortlisted", 30, "listed", 30));
		when(dao.insertScan(anyInt(), anyInt(), any())).thenReturn("scan-1");

		assertTrue(service.step());

		ArgumentCaptor<List<WealthDiscover2StockEntity>> saved = ArgumentCaptor.forClass(List.class);
		verify(dao).saveStocks(saved.capture());
		assertEquals(60, saved.getValue().size());
		assertNotNull(saved.getValue().get(0).getScreenScore());
		verify(dao).startScan(eq(30), eq(new BigDecimal("50")));
		verify(dao).insertScan(60, 30, "Collecting the evidence of the shortlist.");
	}

	@Test
	void whenNseCannotBeReadTheScanWaitsAndWritesNothing() {
		when(dao.findOpenScan()).thenReturn(null);
		when(dao.findLatestScan()).thenReturn(null);
		when(nse.csv(anyString())).thenThrow(new IllegalStateException("refused"));
		assertFalse(service.step());
		verify(dao, never()).saveStocks(any());
		assertFalse(service.step(), "the wait holds");
		verify(nse).csv(anyString());
	}

	@Test
	void collectingTakesTheNextShareAndMarksItCollected() {
		when(dao.findOpenScan()).thenReturn(scan("collecting"));
		WealthDiscover2StockEntity next = share("AAA", "shortlisted", null);
		when(dao.findNextToCollect()).thenReturn(next);
		when(evidence.collectOne("owner-1", "AAA")).thenReturn("statement stored, 3 announcements");
		assertTrue(service.step());
		verify(dao).ensureInstrument(eq("AAA"), eq("AAA Ltd"), any());
		verify(dao).markCollected("AAA", "statement stored, 3 announcements; history stored, 9 filings");
	}

	@Test
	void anNseRefusalOnTheFilingHistoryLeavesTheShareForLater() {
		when(dao.findOpenScan()).thenReturn(scan("collecting"));
		when(dao.findNextToCollect()).thenReturn(share("AAA", "shortlisted", null));
		when(evidence.collectOne("owner-1", "AAA")).thenReturn("statement stored");
		when(financials.collect(anyString(), any())).thenThrow(new NseFilingClient.Unavailable("refused"));
		assertFalse(service.step());
		verify(dao, never()).markCollected(anyString(), anyString());
	}

	@Test
	void aFailedHistoryDoesNotStopTheShareBeingCollected() {
		when(dao.findOpenScan()).thenReturn(scan("collecting"));
		when(dao.findNextToCollect()).thenReturn(share("AAA", "shortlisted", null));
		when(evidence.collectOne("owner-1", "AAA")).thenReturn("statement stored");
		when(financials.collect(anyString(), any())).thenThrow(new IllegalArgumentException("odd filing"));
		assertTrue(service.step());
		verify(dao).markCollected("AAA", "statement stored; history failed");
	}

	@Test
	void whenTheShortlistIsCollectedTheRolesStart() {
		when(dao.findOpenScan()).thenReturn(scan("collecting"));
		when(dao.findNextToCollect()).thenReturn(null);
		assertTrue(service.step());
		verify(dao).setScanStatus(eq("scan-1"), eq("researching"), anyString());
	}

	@Test
	void anNseRefusalLeavesTheShareForLater() {
		when(dao.findOpenScan()).thenReturn(scan("collecting"));
		when(dao.findNextToCollect()).thenReturn(share("AAA", "shortlisted", null));
		when(evidence.collectOne("owner-1", "AAA")).thenReturn("statement refused");
		assertFalse(service.step());
		verify(dao, never()).markCollected(anyString(), anyString());
		verify(dao, never()).bumpAttempts(anyString(), anyString());
		assertFalse(service.step(), "the scan waits");
		verify(evidence).collectOne("owner-1", "AAA");
	}

	@Test
	void aShareThatFailsThreeTimesIsGivenUp() {
		when(dao.findOpenScan()).thenReturn(scan("collecting"));
		WealthDiscover2StockEntity next = share("AAA", "shortlisted", null);
		next.setAttempts(2);
		when(dao.findNextToCollect()).thenReturn(next);
		when(evidence.collectOne("owner-1", "AAA")).thenReturn("statement failed, announcements failed");
		assertTrue(service.step());
		verify(dao).setStatus(eq("AAA"), eq("unavailable"), anyString());
	}

	@Test
	void researchAsksTheFirstRoleWithoutANote() throws Exception {
		when(dao.findOpenScan()).thenReturn(scan("researching"));
		when(dao.findNextToResearch()).thenReturn(share("AAA", "collected", "{\"growth\":{\"available\":false}}"));
		when(sourceDao.findPackSources("AAA")).thenReturn(List.of());
		ObjectNode answer = MAPPER.createObjectNode();
		answer.put("ok", true);
		answer.put("available", true);
		answer.put("score", 7);
		answer.put("finding", "Delivery share is 60%.");
		answer.put("concern", "");
		answer.putArray("evidenceIds");
		answer.put("model", "m");
		when(agent.role(eq("https://agent.test"), eq("secret"), any(ObjectNode.class))).thenReturn(answer);

		assertTrue(service.step());

		ArgumentCaptor<ObjectNode> request = ArgumentCaptor.forClass(ObjectNode.class);
		verify(agent).role(eq("https://agent.test"), eq("secret"), request.capture());
		assertEquals("smart_money", request.getValue().path("role").asText(), "growth has its note, the next role is asked");
		assertEquals("AAA", request.getValue().path("ticker").asText());
		assertEquals(100, request.getValue().path("screen").path("close").asInt());
		ArgumentCaptor<String> note = ArgumentCaptor.forClass(String.class);
		verify(dao).putNote(eq("AAA"), eq("smart_money"), note.capture());
		JsonNode saved = MAPPER.readTree(note.getValue());
		assertEquals(7, saved.path("score").asInt());
		assertTrue(saved.path("available").asBoolean());
	}

	@Test
	void aShareWithAllNineNotesIsResearched() {
		when(dao.findOpenScan()).thenReturn(scan("researching"));
		StringBuilder notes = new StringBuilder("{");
		for (String key : Discover2Roles.LABELS.keySet()) {
			notes.append("\"").append(key).append("\":{\"available\":false},");
		}
		notes.setLength(notes.length() - 1);
		notes.append("}");
		when(dao.findNextToResearch()).thenReturn(share("AAA", "researching", notes.toString()));
		assertTrue(service.step());
		verify(dao).markResearched("AAA");
		verify(agent, never()).role(anyString(), anyString(), any());
	}

	@Test
	void aBusyAgentMakesTheScanWaitWithoutLosingAnything() {
		when(dao.findOpenScan()).thenReturn(scan("researching"));
		when(dao.findNextToResearch()).thenReturn(share("AAA", "collected", null));
		when(sourceDao.findPackSources("AAA")).thenReturn(List.of());
		when(agent.role(anyString(), anyString(), any(ObjectNode.class))).thenThrow(new AgentFailure("AI_DEFERRED", 30000));
		assertFalse(service.step());
		verify(dao, never()).putNote(anyString(), anyString(), anyString());
		verify(dao, never()).bumpAttempts(anyString(), anyString());
	}

	@Test
	void anUnreadableAnswerThirdTimeLeavesTheRoleNotAvailable() {
		when(dao.findOpenScan()).thenReturn(scan("researching"));
		WealthDiscover2StockEntity next = share("AAA", "collected", null);
		next.setAttempts(2);
		when(dao.findNextToResearch()).thenReturn(next);
		when(sourceDao.findPackSources("AAA")).thenReturn(List.of());
		when(agent.role(anyString(), anyString(), any(ObjectNode.class))).thenThrow(new AgentFailure("BAD_ANSWER", 0));
		assertTrue(service.step());
		ArgumentCaptor<String> note = ArgumentCaptor.forClass(String.class);
		verify(dao).putNote(eq("AAA"), eq("growth"), note.capture());
		assertTrue(note.getValue().contains("\"available\":false"));
	}

	@Test
	void whenNothingIsLeftToResearchTheRankingStarts() {
		when(dao.findOpenScan()).thenReturn(scan("researching"));
		when(dao.findNextToResearch()).thenReturn(null);
		assertTrue(service.step());
		verify(dao).setScanStatus(eq("scan-1"), eq("ranking"), anyString());
	}

	@Test
	void theRankingIsSavedWithTheShareNameAndPrice() throws Exception {
		when(dao.findOpenScan()).thenReturn(scan("ranking"));
		when(dao.findByStatus("researched")).thenReturn(List.of(share("AAA", "researched", "{\"growth\":{\"available\":true,\"score\":8}}"), share("BBB", "researched", null)));
		ObjectNode answer = MAPPER.createObjectNode();
		answer.put("ok", true);
		ObjectNode first = answer.putArray("ranked").addObject();
		first.put("ticker", "AAA");
		first.put("rank", 1);
		first.put("thesis", "Steady delivery buying.");
		ObjectNode stranger = ((com.fasterxml.jackson.databind.node.ArrayNode) answer.get("ranked")).addObject();
		stranger.put("ticker", "ZZZ");
		when(agent.rank(anyString(), anyString(), any(ObjectNode.class))).thenReturn(answer);

		assertTrue(service.step());

		ArgumentCaptor<String> top = ArgumentCaptor.forClass(String.class);
		verify(dao).finishScan(eq("scan-1"), eq("done"), anyString(), top.capture());
		JsonNode saved = MAPPER.readTree(top.getValue());
		assertEquals(1, saved.size(), "a ticker that was not a candidate is left out");
		assertEquals("AAA Ltd", saved.get(0).path("name").asText());
		assertEquals(100, saved.get(0).path("price").asInt());
		assertEquals(8, saved.get(0).path("notes").path("growth").path("score").asInt());
	}

	@Test
	void anEmptyRankingIsAnHonestResult() {
		when(dao.findOpenScan()).thenReturn(scan("ranking"));
		when(dao.findByStatus("researched")).thenReturn(List.of());
		assertTrue(service.step());
		verify(dao).finishScan(eq("scan-1"), eq("done"), anyString(), eq("[]"));
	}

	@Test
	void aScanOpenForADayIsClosed() {
		Map<String, Object> old = scan("researching");
		old.put("STARTED_AT", Timestamp.from(NOW.minus(Duration.ofHours(30))));
		when(dao.findOpenScan()).thenReturn(old);
		assertFalse(service.step());
		verify(dao).finishScan(eq("scan-1"), eq("failed"), anyString(), eq("[]"));
	}

	@Test
	void theScanUsesTheSavedShortlistSizeAndKeepsItInRange() {
		when(dao.findSetting("shortlist_size")).thenReturn(null);
		assertEquals(30, service.shortlistSize());
		when(dao.findSetting("shortlist_size")).thenReturn(45);
		assertEquals(45, service.shortlistSize());
		when(dao.findSetting("shortlist_size")).thenReturn(500);
		assertEquals(100, service.shortlistSize());
		when(dao.findSetting("shortlist_size")).thenReturn(1);
		assertEquals(5, service.shortlistSize());
	}

	@Test
	void aNewScanShortlistsTheSavedNumberOfShares() {
		when(dao.findOpenScan()).thenReturn(null);
		when(dao.findLatestScan()).thenReturn(null);
		when(dao.findSetting("shortlist_size")).thenReturn(12);
		StringBuilder list = new StringBuilder("Company Name,Industry,Symbol,Series,ISIN Code\n");
		StringBuilder day = new StringBuilder("SYMBOL, SERIES, DATE1, PREV_CLOSE, OPEN_PRICE, HIGH_PRICE, LOW_PRICE, LAST_PRICE, CLOSE_PRICE, AVG_PRICE, TTL_TRD_QNTY, TURNOVER_LACS, NO_OF_TRADES, DELIV_QTY, DELIV_PER\n");
		StringBuilder range = new StringBuilder("notes\n");
		for (int i = 0; i < 60; i++) {
			list.append("Co ").append(i).append(" Ltd,Capital Goods,S").append(i).append(",EQ,INE00").append(i).append("\n");
			day.append("S").append(i).append(", EQ, 03-Dec-2026, 10, 10, 11, 9, 10, 150.00, 10, 1000, 900.0, 10, 600, 60.00\n");
			range.append("\"S").append(i).append("\",\"EQ\",\"200.00\",\"05-NOV-2026\",\"100.00\",\"13-JAN-2026\"\n");
		}
		when(nse.csv(ARCHIVE + "/content/indices/ind_niftytotalmarket_list.csv")).thenReturn(list.toString());
		when(nse.csv(ARCHIVE + "/products/content/sec_bhavdata_full_03122026.csv")).thenReturn(day.toString());
		when(nse.csv(ARCHIVE + "/content/CM_52_wk_High_low_03122026.csv")).thenReturn(range.toString());
		when(dao.countByStatus()).thenReturn(Map.of("shortlisted", 12));
		when(dao.insertScan(anyInt(), anyInt(), any())).thenReturn("scan-1");
		assertTrue(service.step());
		verify(dao).startScan(eq(12), eq(new BigDecimal("50")));
	}
}
