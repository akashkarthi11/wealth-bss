package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthVideoIdeaDao;
import com.wealth.bss.common.model.dao.IfWealthVideoIdeaDao.DayRuns;
import com.wealth.bss.common.model.dao.IfWealthVideoIdeaDao.Run;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.config.AiAgentClient.AgentFailure;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.VideoIdeasAgentClient;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.videoideas.VideoIdeaDecisionDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaDto;
import com.wealth.common.model.dto.videoideas.VideoIdeasDto;

class VideoIdeaServiceImpleTest {

	private static final String KEY = "service-key-for-tests";
	private static final String ID = "11111111-1111-1111-1111-111111111111";
	private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
	// Friday 25 December 2026, 07:05 in India.
	private static final Instant NOW = Instant.parse("2026-12-25T01:35:00Z");
	private static final LocalDate TODAY = LocalDate.of(2026, 12, 25);
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private IfWealthVideoIdeaDao dao;
	private IfWealthConnectionDao connections;
	private SettingsCipher cipher;
	private VideoIdeasAgentClient agent;
	private IfRequestContextService context;
	private VideoIdeaServiceImple service;

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthVideoIdeaDao.class);
		connections = mock(IfWealthConnectionDao.class);
		cipher = mock(SettingsCipher.class);
		agent = mock(VideoIdeasAgentClient.class);
		context = mock(IfRequestContextService.class);
		service = at(NOW);
		when(connections.findAll()).thenReturn(List.of(connection(true)));
		when(cipher.decrypt("enc")).thenReturn("secret");
		when(dao.findIdeas(any(), anyInt())).thenReturn(new ArrayList<>());
		when(dao.findCoveredTitles(any(), anyInt())).thenReturn(new ArrayList<>());
		when(dao.countRunsOn(any())).thenReturn(new DayRuns(0, 0, null));
	}

	// The run is made on the calling thread, so a test sees its result at once.
	private VideoIdeaServiceImple at(Instant now) {
		return new VideoIdeaServiceImple(dao, connections, cipher, agent, context, KEY, Clock.fixed(now, INDIA), Runnable::run);
	}

	private static WealthConnectionEntity connection(boolean enabled) {
		WealthConnectionEntity row = new WealthConnectionEntity();
		row.setProvider("ai-agent");
		row.setEnabled(enabled);
		row.setCredentialEnc("enc");
		row.setBaseUrl("https://agent.example");
		return row;
	}

	private static JsonNode answer(String ideas) throws Exception {
		return MAPPER.readTree("{\"ok\":true,\"headlines\":40,\"ideas\":" + ideas + "}");
	}

	private static String idea(String title, String sources) {
		return "{\"title\":\"" + title + "\",\"angle\":\"What it means for a beginner.\",\"whyNow\":\"In the news.\",\"format\":\"long\",\"urgency\":\"this_week\",\"sources\":" + sources + "}";
	}

	private static final String NEWS = "[{\"kind\":\"news\",\"title\":\"A headline\",\"publisher\":\"Mint\",\"url\":\"https://news.google.com/rss/articles/1\",\"date\":\"2026-12-24\"}]";

	private static VideoIdeaDto stored(String status, String format) {
		VideoIdeaDto idea = new VideoIdeaDto();
		idea.setId(ID);
		idea.setTitle("A stored idea");
		idea.setStatus(status);
		idea.setFormat(format);
		return idea;
	}

	private static VideoIdeaDecisionDto decision(String id, String what) {
		VideoIdeaDecisionDto request = new VideoIdeaDecisionDto();
		request.setId(id);
		request.setDecision(what);
		return request;
	}

	@Test
	void everyScreenCallIsForAdminsOnly() {
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireAdmin();
		assertThrows(KarthiException.class, () -> service.view());
		assertThrows(KarthiException.class, () -> service.gather());
		assertThrows(KarthiException.class, () -> service.decide(decision(ID, "approve")));
		assertThrows(KarthiException.class, () -> service.add(own("Mine", "", "long", null)));
		verifyNoInteractions(dao, agent);
	}

	@Test
	void viewShowsTheIdeasAndTheLastRunInIndiaTime() {
		when(dao.findIdeas(eq(TODAY.minusDays(30)), anyInt())).thenReturn(List.of(stored("proposed", "long")));
		when(dao.findLastRun()).thenReturn(new Run("done", 40, 3, "", NOW.minusSeconds(120)));
		VideoIdeasDto view = service.view();
		assertTrue(view.isAgentReady());
		assertFalse(view.isRunning());
		assertEquals(1, view.getIdeas().size());
		assertEquals("done", view.getLastRunStatus());
		assertEquals(3, view.getLastRunKept());
		assertEquals("2026-12-25T07:03:00+05:30", view.getLastRunAt());
		assertEquals("2026-12-25", view.getToday());
	}

	@Test
	void aRunLeftGoingByARestartIsShownAsFailed() {
		when(dao.findLastRun()).thenReturn(new Run("running", 0, 0, "", NOW.minusSeconds(3600)));
		VideoIdeasDto view = service.view();
		assertFalse(view.isRunning());
		assertEquals("failed", view.getLastRunStatus());
		assertEquals(VideoIdeaServiceImple.NOTE_STALE, view.getLastRunNote());
	}

	@Test
	void gatherWithoutAnAgentStartsNothingAndSaysWhy() {
		when(connections.findAll()).thenReturn(List.of(connection(false)));
		VideoIdeasDto view = service.gather();
		assertFalse(view.isAgentReady());
		assertEquals(VideoIdeaServiceImple.NOTE_NO_AGENT, view.getNote());
		verify(dao, never()).startRun(any());
		verifyNoInteractions(agent);
	}

	@Test
	void gatherWhileARunIsGoingStartsNoSecondRun() {
		when(dao.startRun(TODAY)).thenReturn(null);
		assertEquals(VideoIdeaServiceImple.NOTE_GOING, service.gather().getNote());
		verifyNoInteractions(agent);
	}

	@Test
	void aRunSendsOnlyTheDayTheCountAndEarlierTitlesAndStoresTheCheckedIdeas() throws Exception {
		when(dao.startRun(TODAY)).thenReturn("run-1");
		when(dao.findCoveredTitles(eq(TODAY.minusDays(120)), anyInt())).thenReturn(List.of("Power of compounding"));
		String http = "[{\"kind\":\"news\",\"title\":\"Plain link\",\"url\":\"http://example.com/a\"}]";
		String noLink = "[{\"kind\":\"news\",\"title\":\"No link\",\"url\":\"\"}]";
		String date = "[{\"kind\":\"date\",\"title\":\"Union Budget (usual date)\",\"url\":\"\",\"date\":\"2027-02-01T00:00:00Z\"},{\"kind\":\"other\",\"title\":\"x\",\"url\":\"\"}]";
		when(agent.ideas(eq("https://agent.example"), eq("secret"), any())).thenReturn(answer("[" + idea("Why SIPs are being <b>stopped</b>", NEWS) + "," + idea("POWER OF COMPOUNDING", NEWS) + ","
				+ idea("An idea with a plain link", http) + "," + idea("An idea with no link", noLink) + "," + idea("An idea with no source", "[]") + "," + idea("Budget in plain words", date) + ","
				+ idea("why sips are being stopped", NEWS) + "]"));

		assertNull(service.gather().getNote());

		ArgumentCaptor<ObjectNode> sent = ArgumentCaptor.forClass(ObjectNode.class);
		verify(agent).ideas(anyString(), anyString(), sent.capture());
		assertEquals("{\"today\":\"2026-12-25\",\"max\":6,\"covered\":[\"Power of compounding\"]}", sent.getValue().toString());
		ArgumentCaptor<VideoIdeaDto> saved = ArgumentCaptor.forClass(VideoIdeaDto.class);
		verify(dao, times(2)).insertIdea(saved.capture(), eq(TODAY));
		VideoIdeaDto first = saved.getAllValues().get(0);
		assertEquals("Why SIPs are being stopped", first.getTitle());
		assertEquals("this_week", first.getUrgency());
		assertEquals("https://news.google.com/rss/articles/1", first.getSources().get(0).getUrl());
		VideoIdeaDto second = saved.getAllValues().get(1);
		assertEquals("Budget in plain words", second.getTitle());
		assertEquals(1, second.getSources().size());
		assertEquals("2027-02-01", second.getSources().get(0).getDate());
		verify(dao).expireIdeas(TODAY.minusDays(14));
		verify(dao).finishRun("run-1", "done", 40, 2, "");
	}

	@Test
	void aRunTheAgentRefusesIsSavedAsFailedWithAPlainNote() {
		when(dao.startRun(TODAY)).thenReturn("run-1");
		when(agent.ideas(anyString(), anyString(), any())).thenThrow(new AgentFailure("AI_DEFERRED", 30000));
		service.gather();
		verify(dao, never()).insertIdea(any(), any());
		verify(dao).finishRun("run-1", "failed", 0, 0, "The AI agent could not answer (AI_DEFERRED).");
	}

	@Test
	void aRunWithNothingNewSaysSo() throws Exception {
		when(dao.startRun(TODAY)).thenReturn("run-1");
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[]"));
		service.gather();
		verify(dao).finishRun("run-1", "done", 40, 0, "No new topic today.");
	}

	@Test
	void theTickNeedsTheServiceKey() {
		assertThrows(KarthiException.class, () -> service.runDue("wrong"));
		assertThrows(KarthiException.class, () -> service.runDue(null));
		assertThrows(KarthiException.class, () -> new VideoIdeaServiceImple(dao, connections, cipher, agent, context, "", Clock.fixed(NOW, INDIA), Runnable::run).runDue(""));
		verifyNoInteractions(dao);
	}

	@Test
	void theTickStartsNothingBeforeSevenInIndia() {
		assertEquals(0, at(Instant.parse("2026-12-25T01:29:00Z")).runDue(KEY));
		verifyNoInteractions(dao);
	}

	@Test
	void theTickStartsTheDaysRunOnceFromSeven() throws Exception {
		when(dao.startRun(TODAY)).thenReturn("run-1");
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("Why SIPs are being stopped", NEWS) + "]"));
		assertEquals(1, service.runDue(KEY));
		verify(dao).finishRun("run-1", "done", 40, 1, "");

		when(dao.countRunsOn(TODAY)).thenReturn(new DayRuns(1, 0, NOW));
		when(dao.findLastRun()).thenReturn(new Run("done", 40, 1, "", NOW));
		assertEquals(0, service.runDue(KEY));
		// the day is settled: the next tick reads nothing
		assertEquals(0, service.runDue(KEY));
		verify(dao, times(2)).countRunsOn(TODAY);
		verify(dao, times(1)).startRun(TODAY);
	}

	@Test
	void theTickWaitsWhileARunIsGoingAndRetriesAFailedOneLaterUpToThreeTimes() {
		when(dao.startRun(TODAY)).thenReturn(null);
		when(dao.findLastRun()).thenReturn(new Run("running", 0, 0, "", NOW.minusSeconds(60)));
		when(dao.countRunsOn(TODAY)).thenReturn(new DayRuns(1, 0, NOW.minusSeconds(60)));
		assertEquals(0, service.runDue(KEY));
		verify(dao, never()).startRun(any());

		when(dao.findLastRun()).thenReturn(new Run("failed", 0, 0, "x", NOW.minusSeconds(600)));
		when(dao.countRunsOn(TODAY)).thenReturn(new DayRuns(0, 1, NOW.minusSeconds(600)));
		assertEquals(0, service.runDue(KEY));
		verify(dao, never()).startRun(any());

		when(dao.countRunsOn(TODAY)).thenReturn(new DayRuns(0, 1, NOW.minusSeconds(2400)));
		when(dao.startRun(TODAY)).thenReturn("run-2");
		when(agent.ideas(anyString(), anyString(), any())).thenThrow(new AgentFailure("UNREACHABLE", 0));
		assertEquals(1, service.runDue(KEY));

		when(dao.countRunsOn(TODAY)).thenReturn(new DayRuns(0, 3, NOW.minusSeconds(7200)));
		assertEquals(0, service.runDue(KEY));
		verify(dao, times(1)).startRun(TODAY);
	}

	@Test
	void theTickClearsARunLeftGoingByARestartAndStartsAgain() throws Exception {
		when(dao.findLastRun()).thenReturn(new Run("running", 0, 0, "", NOW.minusSeconds(3600)));
		when(dao.countRunsOn(TODAY)).thenReturn(new DayRuns(0, 1, NOW.minusSeconds(3600)));
		when(dao.startRun(TODAY)).thenReturn("run-3");
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[]"));
		assertEquals(1, service.runDue(KEY));
		verify(dao, times(2)).expireRuns(600, VideoIdeaServiceImple.NOTE_STALE);
	}

	@Test
	void theTickDoesNothingWithoutAnAgent() {
		when(connections.findAll()).thenReturn(new ArrayList<>());
		assertEquals(0, service.runDue(KEY));
		verify(dao, never()).startRun(any());
	}

	@Test
	void approvingGivesTheNextFreeDayForTheFormat() {
		when(dao.findIdea(ID)).thenReturn(stored("proposed", "long"));
		when(dao.findPlannedDays(TODAY)).thenReturn(List.of(LocalDate.of(2026, 12, 29)));
		service.decide(decision(ID, "approve"));
		verify(dao).decide(ID, "proposed", "approved", LocalDate.of(2027, 1, 1));

		assertEquals(LocalDate.of(2026, 12, 29), VideoIdeaServiceImple.nextSlot("long", TODAY, Set.of()));
		assertEquals(LocalDate.of(2026, 12, 26), VideoIdeaServiceImple.nextSlot("short", TODAY, Set.of()));
		assertEquals(LocalDate.of(2026, 12, 30), VideoIdeaServiceImple.nextSlot("short", TODAY, Set.of(LocalDate.of(2026, 12, 26))));
	}

	@Test
	void rejectingAndReopeningClearThePlannedDay() {
		when(dao.findIdea(ID)).thenReturn(stored("approved", "long"));
		service.decide(decision(ID, "reject"));
		verify(dao).decide(ID, "approved", "rejected", null);
		service.decide(decision(ID, "reopen"));
		verify(dao).decide(ID, "approved", "proposed", null);
	}

	@Test
	void aDecisionThatDoesNotFitIsRefused() {
		when(dao.findIdea(ID)).thenReturn(stored("uploaded", "long"));
		for (String what : List.of("approve", "reject", "reopen", "delete")) {
			assertThrows(KarthiException.class, () -> service.decide(decision(ID, what)));
		}
		when(dao.findIdea(ID)).thenReturn(null);
		assertThrows(KarthiException.class, () -> service.decide(decision(ID, "approve")));
		assertThrows(KarthiException.class, () -> service.decide(decision("short-id", "approve")));
		assertThrows(KarthiException.class, () -> service.decide(decision(ID, null)));
		assertThrows(KarthiException.class, () -> service.decide(null));
		verify(dao, never()).decide(any(), any(), any(), any());
	}

	@Test
	void anOwnIdeaGoesStraightOntoThePlanOnTheNextFreeDay() {
		when(dao.findPlannedDays(TODAY)).thenReturn(List.of(LocalDate.of(2026, 12, 29)));
		VideoIdeasDto view = service.add(own("  My  own <b>idea</b> ", null, null, null));
		verify(dao).insertOwnIdea("My own idea", "", "long", TODAY, LocalDate.of(2027, 1, 1));
		assertNull(view.getNote());

		service.add(own("A short one", "Say it in 40 seconds.", "short", " "));
		verify(dao).insertOwnIdea("A short one", "Say it in 40 seconds.", "short", TODAY, LocalDate.of(2026, 12, 26));
	}

	@Test
	void anOwnIdeaTakesTheDayTheOwnerPicked() {
		// A Sunday: the owner's own day need not be one of the usual days. Today is allowed too.
		service.add(own("Sunday special", "", "long", "2026-12-27"));
		verify(dao).insertOwnIdea("Sunday special", "", "long", TODAY, LocalDate.of(2026, 12, 27));
		service.add(own("Out today", "", "short", TODAY.toString()));
		verify(dao).insertOwnIdea("Out today", "", "short", TODAY, TODAY);
		service.add(own("A year on", "", "long", TODAY.plusDays(365).toString()));
		verify(dao).insertOwnIdea("A year on", "", "long", TODAY, TODAY.plusDays(365));
	}

	@Test
	void anOwnIdeaIsNotSavedWhenTheDayCannotBeUsedOrTheTitleIsListed() {
		when(dao.findPlannedDays(TODAY)).thenReturn(List.of(LocalDate.of(2026, 12, 29)));
		assertEquals(VideoIdeaServiceImple.NOTE_DAY_TAKEN, service.add(own("Mine", "", "long", "2026-12-29")).getNote());
		assertEquals(VideoIdeaServiceImple.NOTE_DAY_RANGE, service.add(own("Mine", "", "long", TODAY.minusDays(1).toString())).getNote());
		assertEquals(VideoIdeaServiceImple.NOTE_DAY_RANGE, service.add(own("Mine", "", "long", TODAY.plusDays(366).toString())).getNote());

		when(dao.findIdeas(eq(TODAY.minusDays(30)), anyInt())).thenReturn(List.of(stored("rejected", "long")));
		assertEquals(VideoIdeaServiceImple.NOTE_TITLE_LISTED, service.add(own("a STORED idea", "", "long", null)).getNote());
		verify(dao, never()).insertOwnIdea(any(), any(), any(), any(), any());
	}

	@Test
	void anOwnIdeaThatIsBadlyShapedIsRefused() {
		assertThrows(KarthiException.class, () -> service.add(null));
		assertThrows(KarthiException.class, () -> service.add(own(null, "", "long", null)));
		assertThrows(KarthiException.class, () -> service.add(own("   ", "", "long", null)));
		assertThrows(KarthiException.class, () -> service.add(own("<b></b>", "", "long", null)));
		assertThrows(KarthiException.class, () -> service.add(own("Mine", "", "weekly", null)));
		assertThrows(KarthiException.class, () -> service.add(own("Mine", "", "long", "tomorrow")));
		assertThrows(KarthiException.class, () -> service.add(own("Mine", "", "long", "2026-13-40")));
		verify(dao, never()).insertOwnIdea(any(), any(), any(), any(), any());
	}

	@Test
	void theOwnerCanMoveAnApprovedIdeaToAnotherFreeDay() {
		VideoIdeaDto approved = stored("approved", "long");
		approved.setPlannedOn("2026-12-29");
		when(dao.findIdea(ID)).thenReturn(approved);
		when(dao.findPlannedDays(TODAY)).thenReturn(List.of(LocalDate.of(2026, 12, 29), LocalDate.of(2027, 1, 1)));

		assertNull(service.decide(plan(ID, "2026-12-31")).getNote());
		verify(dao).decide(ID, "approved", "approved", LocalDate.of(2026, 12, 31));

		// Its own day again changes nothing; another idea's day and a day gone by are refused with the reason.
		assertNull(service.decide(plan(ID, "2026-12-29")).getNote());
		assertEquals(VideoIdeaServiceImple.NOTE_DAY_TAKEN, service.decide(plan(ID, "2027-01-01")).getNote());
		assertEquals(VideoIdeaServiceImple.NOTE_DAY_RANGE, service.decide(plan(ID, "2026-12-24")).getNote());
		verify(dao, times(1)).decide(any(), any(), any(), any());
	}

	@Test
	void movingNeedsADayAndAnApprovedIdea() {
		when(dao.findIdea(ID)).thenReturn(stored("approved", "long"));
		assertThrows(KarthiException.class, () -> service.decide(plan(ID, null)));
		assertThrows(KarthiException.class, () -> service.decide(plan(ID, "next week")));
		when(dao.findIdea(ID)).thenReturn(stored("proposed", "long"));
		assertThrows(KarthiException.class, () -> service.decide(plan(ID, "2026-12-31")));
		verify(dao, never()).decide(any(), any(), any(), any());
	}

	private static VideoIdeaDto own(String title, String angle, String format, String plannedOn) {
		VideoIdeaDto request = new VideoIdeaDto();
		request.setTitle(title);
		request.setAngle(angle);
		request.setFormat(format);
		request.setPlannedOn(plannedOn);
		return request;
	}

	private static VideoIdeaDecisionDto plan(String id, String day) {
		VideoIdeaDecisionDto request = decision(id, "plan");
		request.setPlannedOn(day);
		return request;
	}
}
