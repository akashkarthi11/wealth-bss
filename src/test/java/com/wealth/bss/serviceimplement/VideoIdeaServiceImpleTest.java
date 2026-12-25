package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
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
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.VideoIdeasAgentClient;
import com.wealth.bss.config.YoutubeClient;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.videoideas.VideoIdeaDecisionDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaSourceDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaTrendDto;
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
	private YoutubeClient youtube;
	private IfRequestContextService context;
	private VideoIdeaServiceImple service;

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthVideoIdeaDao.class);
		connections = mock(IfWealthConnectionDao.class);
		cipher = mock(SettingsCipher.class);
		agent = mock(VideoIdeasAgentClient.class);
		youtube = mock(YoutubeClient.class);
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
		return new VideoIdeaServiceImple(dao, connections, cipher, agent, youtube, context, KEY, Clock.fixed(now, INDIA), Runnable::run);
	}

	private static final String TUBE = "https://www.googleapis.com";
	private static final String TUBE_KEY = "tube-key";
	private static final Instant MONTH_AGO = NOW.minus(30, ChronoUnit.DAYS);
	private static final String ITR_SIGNALS = "\"keywords\":[\"itr deadline\",\"belated return\"],\"signals\":{\"deadlineDays\":6,\"stories\":12,\"storyDays\":2,\"topStories\":0,\"trending\":[]}";

	private static WealthConnectionEntity tube(boolean enabled, String credentialEnc) {
		WealthConnectionEntity row = new WealthConnectionEntity();
		row.setProvider("youtube-data");
		row.setEnabled(enabled);
		row.setCredentialEnc(credentialEnc);
		row.setBaseUrl(TUBE);
		return row;
	}

	// A YouTube key is saved and on.
	private void withYoutube() {
		when(connections.findAll()).thenReturn(List.of(connection(true), tube(true, "tube-enc")));
		when(cipher.decrypt("tube-enc")).thenReturn(TUBE_KEY);
	}

	private static YoutubeClient.Video video(String id, String title, String channelId, Instant at, long views) {
		return new YoutubeClient.Video(id, title, channelId, "Channel " + channelId, at, views);
	}

	// An idea as the agent sends it now: with its search phrases and news counts (extra = the JSON fields after the sources).
	private static String idea(String title, String sources, String extra) {
		String plain = idea(title, sources);
		return plain.substring(0, plain.length() - 1) + "," + extra + "}";
	}

	// The search phrase and the news counts of one idea; a count left out is given as null.
	private static String signals(String phrase, Integer stories, Integer topStories, Integer deadlineDays) {
		return "\"keywords\":[\"" + phrase + "\"],\"signals\":{\"deadlineDays\":" + deadlineDays + ",\"stories\":" + stories + ",\"storyDays\":2,\"topStories\":" + topStories + ",\"trending\":[]}";
	}

	private List<VideoIdeaDto> savedIdeas(int count) {
		ArgumentCaptor<VideoIdeaDto> saved = ArgumentCaptor.forClass(VideoIdeaDto.class);
		verify(dao, times(count)).insertIdea(saved.capture(), eq(TODAY));
		return saved.getAllValues();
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
		assertThrows(KarthiException.class, () -> new VideoIdeaServiceImple(dao, connections, cipher, agent, youtube, context, "", Clock.fixed(NOW, INDIA), Runnable::run).runDue(""));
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

	@Test
	void withoutAYoutubeKeyNoYoutubeCallIsMadeAndTheTrendComesFromTheNewsAlone() throws Exception {
		when(dao.startRun(TODAY)).thenReturn("run-1");
		String signals = "\"keywords\":[\"itr deadline\"],\"signals\":{\"deadlineDays\":6,\"stories\":34,\"storyDays\":2,\"topStories\":1,\"trending\":[\"itr refund status\",\"second\"]}";
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("ITR deadline: what to do now", NEWS, signals) + "]"));

		service.gather();

		verifyNoInteractions(youtube);
		VideoIdeaTrendDto trend = savedIdeas(1).get(0).getTrend();
		assertFalse(trend.isVideoData());
		assertEquals(34, trend.getStories());
		assertEquals(2, trend.getStoryDays());
		assertEquals(1, trend.getTopStories());
		assertEquals("itr refund status", trend.getSearch());
		assertEquals(6, trend.getDeadlineDays());
		// 2 for the stories, 1 each for the top story, the trending search and the near date
		assertEquals(5, trend.getScore());
		assertEquals("high", trend.getLevel());
		assertNull(trend.getVideos7());
		assertNull(trend.getViews7());
		assertNull(trend.getVideos30());
		assertNull(trend.getBigChannels30());
		assertNull(trend.getTopVideoUrl());
		assertEquals(List.of("itr deadline"), trend.getKeywords());
		verify(dao).finishRun("run-1", "done", 40, 1, "");
		assertFalse(service.view().isYoutubeReady());
	}

	@Test
	void onTheNewsAloneThreePointsAreHighTwoAreMediumAndFewerAreLow() throws Exception {
		when(dao.startRun(TODAY)).thenReturn("run-1");
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("Gold in plain words", NEWS, signals("gold price", 100, 1, null)) + "," + idea("ITR deadline: what to do now", NEWS, signals("itr deadline", 5, 0, 6))
				+ "," + idea("Fixed deposits now", NEWS, signals("fd rate", 10, 0, null)) + "," + idea("Your emergency fund", NEWS, signals("emergency fund", 1, 0, null))
				+ "," + idea("A date far away", NEWS, signals("union budget", 4, 0, 15)) + "]"));

		service.gather();

		List<VideoIdeaTrendDto> trends = savedIdeas(5).stream().map(VideoIdeaDto::getTrend).toList();
		assertEquals(List.of(3, 2, 1, 0, 0), trends.stream().map(VideoIdeaTrendDto::getScore).toList());
		assertEquals(List.of("high", "medium", "low", "low", "low"), trends.stream().map(VideoIdeaTrendDto::getLevel).toList());
		verifyNoInteractions(youtube);
	}

	@Test
	void theYoutubeCheckIsOnOnlyWithAKeyThatIsSavedAndSwitchedOn() {
		when(connections.findAll()).thenReturn(List.of(connection(true), tube(false, "tube-enc")));
		assertFalse(service.view().isYoutubeReady());
		when(connections.findAll()).thenReturn(List.of(connection(true), tube(true, null)));
		assertFalse(service.view().isYoutubeReady());
		when(connections.findAll()).thenReturn(List.of(connection(true), tube(true, "tube-enc")));
		VideoIdeasDto view = service.view();
		assertTrue(view.isYoutubeReady());
		assertTrue(view.isAgentReady());
	}

	@Test
	void withAKeyTheWeeksMostWatchedVideosGoToTheAgentAndEachIdeaGetsItsYoutubeFigures() throws Exception {
		withYoutube();
		when(dao.startRun(TODAY)).thenReturn("run-1");
		Instant week = NOW.minus(7, ChronoUnit.DAYS);
		when(youtube.search(TUBE, TUBE_KEY, "SIP mutual fund", week, 10)).thenReturn(List.of("aaaaaaaaaa1", "aaaaaaaaaa2", "aaaaaaaaaa3", "aaaaaaaaaa4", "aaaaaaaaaa5"));
		when(youtube.search(TUBE, TUBE_KEY, "gold price India", week, 10)).thenReturn(List.of("aaaaaaaaaa1", "bbbbbbbbbb1"));
		// The second title is in Devanagari; the fifth is the fourth Latin one of its theme.
		when(youtube.videos(TUBE, TUBE_KEY, List.of("aaaaaaaaaa1", "aaaaaaaaaa2", "aaaaaaaaaa3", "aaaaaaaaaa4", "aaaaaaaaaa5", "bbbbbbbbbb1"))).thenReturn(List.of(
				video("aaaaaaaaaa5", "Index funds explained", "c5", NOW.minusSeconds(3600), 300_000), video("aaaaaaaaaa1", "SIP mistakes to <b>avoid</b>", "c1", Instant.parse("2026-12-22T20:00:00Z"), 900_000),
				video("aaaaaaaaaa2", "\u090f\u0938\u0906\u0908\u092a\u0940 \u0915\u094d\u092f\u093e \u0939\u0948 SIP", "c2", NOW.minusSeconds(3600), 5_000_000), video("aaaaaaaaaa3", "SIP vs lump sum", "c3", NOW.minusSeconds(3600), 500_000),
				video("aaaaaaaaaa4", "Why SIPs stop", "c4", NOW.minusSeconds(3600), 400_000), video("bbbbbbbbbb1", "Gold price today", "c6", NOW.minusSeconds(3600), 100_000)));
		String sources = "[{\"kind\":\"video\",\"title\":\"SIP mistakes to avoid\",\"publisher\":\"Channel c1\",\"url\":\"https://www.youtube.com/watch?v=aaaaaaaaaa1\",\"date\":\"2026-12-23\",\"views\":900000},"
				+ "{\"kind\":\"search\",\"title\":\"itr refund status\",\"publisher\":\"2000+ searches\",\"url\":\"\",\"date\":\"2026-12-25\"}]";
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("ITR deadline: what to do now", sources, ITR_SIGNALS) + "]"));
		when(youtube.search(TUBE, TUBE_KEY, "itr deadline", MONTH_AGO, 50)).thenReturn(List.of("ccccccccc01", "ccccccccc02", "ccccccccc03", "ccccccccc04"));
		when(youtube.videos(TUBE, TUBE_KEY, List.of("ccccccccc01", "ccccccccc02", "ccccccccc03", "ccccccccc04"))).thenReturn(List.of(
				video("ccccccccc01", "ITR deadline extended? What to do", "big", NOW.minus(2, ChronoUnit.DAYS), 600_000), video("ccccccccc02", "Belated return explained", "small", NOW.minus(20, ChronoUnit.DAYS), 2_000_000),
				video("ccccccccc03", "Cricket highlights", "other", NOW.minus(1, ChronoUnit.DAYS), 9_000_000), video("ccccccccc04", "ITR deadlines for everyone", "big", NOW.minus(6, ChronoUnit.DAYS), 150_000)));
		when(youtube.subscribers(TUBE, TUBE_KEY, List.of("big", "small"))).thenReturn(Map.of("big", 250_000L, "small", 9_000L));

		service.gather();

		ArgumentCaptor<ObjectNode> sent = ArgumentCaptor.forClass(ObjectNode.class);
		verify(agent).ideas(anyString(), anyString(), sent.capture());
		JsonNode videos = sent.getValue().path("videos");
		assertEquals(4, videos.size());
		assertEquals("{\"id\":\"aaaaaaaaaa1\",\"title\":\"SIP mistakes to avoid\",\"channel\":\"Channel c1\",\"views\":900000,\"publishedAt\":\"2026-12-23\"}", videos.get(0).toString());
		assertEquals(List.of("aaaaaaaaaa1", "aaaaaaaaaa3", "aaaaaaaaaa4", "bbbbbbbbbb1"), List.of(videos.get(0).path("id").asText(), videos.get(1).path("id").asText(), videos.get(2).path("id").asText(), videos.get(3).path("id").asText()));
		assertFalse(sent.getValue().toString().contains(TUBE_KEY), "the key is never sent to the agent");
		verify(youtube, times(7)).search(anyString(), anyString(), anyString(), any(), anyInt());

		VideoIdeaDto idea = savedIdeas(1).get(0);
		assertEquals(2, idea.getSources().size());
		assertEquals("video", idea.getSources().get(0).getKind());
		assertEquals(900_000L, idea.getSources().get(0).getViews());
		assertEquals("search", idea.getSources().get(1).getKind());
		assertNull(idea.getSources().get(1).getViews());
		VideoIdeaTrendDto trend = idea.getTrend();
		assertTrue(trend.isVideoData());
		assertEquals(2, trend.getVideos7());
		assertEquals(750_000L, trend.getViews7());
		assertEquals(3, trend.getVideos30());
		assertEquals(1, trend.getBigChannels30());
		assertEquals("Belated return explained", trend.getTopVideoTitle());
		assertEquals("Channel small", trend.getTopVideoChannel());
		assertEquals("https://www.youtube.com/watch?v=ccccccccc02", trend.getTopVideoUrl());
		assertEquals(2_000_000L, trend.getTopVideoViews());
		assertEquals(List.of("itr deadline", "belated return"), trend.getKeywords());
		// 1 for 12 stories, 1 for the date in 6 days, 4 for the month's most watched video (20 lakh, more than the week's 7.5 lakh)
		assertEquals(6, trend.getScore());
		assertEquals("high", trend.getLevel());
		verify(dao).finishRun("run-1", "done", 40, 1, "");
	}

	@Test
	void withYoutubeTheViewsGiveOneTwoOrFourPointsTheMonthsMostWatchedVideoCountsAndHighNeedsFour() throws Exception {
		withYoutube();
		when(dao.startRun(TODAY)).thenReturn("run-1");
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("Gold in plain words", NEWS, signals("gold price", 0, 0, null)) + "," + idea("Fixed deposits now", NEWS, signals("fd rate", 100, 1, null))
				+ "," + idea("ITR deadline: what to do now", NEWS, signals("itr deadline", 30, 0, null)) + "," + idea("Your emergency fund", NEWS, signals("emergency fund", 0, 0, null))
				+ "," + idea("Sukanya account basics", NEWS, signals("sukanya account", 0, 0, null)) + "," + idea("A topic nobody films", NEWS, signals("quiet topic", 0, 0, null)) + "]"));
		when(youtube.search(TUBE, TUBE_KEY, "gold price", MONTH_AGO, 50)).thenReturn(List.of("ggggggggg01"));
		when(youtube.videos(TUBE, TUBE_KEY, List.of("ggggggggg01"))).thenReturn(List.of(video("ggggggggg01", "Gold prices crash", "g", NOW.minus(1, ChronoUnit.DAYS), 500_000)));
		// On the topic but without a view: the news alone gives 3, which is not high once YouTube is counted.
		when(youtube.search(TUBE, TUBE_KEY, "fd rate", MONTH_AGO, 50)).thenReturn(List.of("fffffffff01"));
		when(youtube.videos(TUBE, TUBE_KEY, List.of("fffffffff01"))).thenReturn(List.of(video("fffffffff01", "Banks cut FD rates again", "f", NOW.minus(1, ChronoUnit.DAYS), 0)));
		when(youtube.search(TUBE, TUBE_KEY, "itr deadline", MONTH_AGO, 50)).thenReturn(List.of("iiiiiiiii01"));
		when(youtube.videos(TUBE, TUBE_KEY, List.of("iiiiiiiii01"))).thenReturn(List.of(video("iiiiiiiii01", "ITR deadline: last call", "i", NOW.minus(3, ChronoUnit.DAYS), 100_000)));
		// Eight days old: not a video of the week, but as the month's most watched one its views still count.
		when(youtube.search(TUBE, TUBE_KEY, "emergency fund", MONTH_AGO, 50)).thenReturn(List.of("eeeeeeeee01"));
		when(youtube.videos(TUBE, TUBE_KEY, List.of("eeeeeeeee01"))).thenReturn(List.of(video("eeeeeeeee01", "Emergency fund basics", "e", NOW.minus(8, ChronoUnit.DAYS), 120_000)));
		when(youtube.search(TUBE, TUBE_KEY, "sukanya account", MONTH_AGO, 50)).thenReturn(List.of("sssssssss01"));
		when(youtube.videos(TUBE, TUBE_KEY, List.of("sssssssss01"))).thenReturn(List.of(video("sssssssss01", "Sukanya account in 5 minutes", "s", NOW.minus(1, ChronoUnit.DAYS), 10_000)));

		service.gather();

		List<VideoIdeaTrendDto> trends = savedIdeas(6).stream().map(VideoIdeaDto::getTrend).toList();
		assertEquals(List.of(4, 3, 4, 2, 1, 0), trends.stream().map(VideoIdeaTrendDto::getScore).toList());
		assertEquals(List.of("high", "medium", "high", "medium", "low", "low"), trends.stream().map(VideoIdeaTrendDto::getLevel).toList());
		assertEquals(0, trends.get(3).getVideos7());
		assertEquals(0L, trends.get(3).getViews7());
		assertEquals(1, trends.get(3).getVideos30());
		assertEquals(120_000L, trends.get(3).getTopVideoViews());
		// YouTube answered with no video: that is still YouTube data, with zeros.
		VideoIdeaTrendDto none = trends.get(5);
		assertTrue(none.isVideoData());
		assertEquals(0, none.getVideos7());
		assertEquals(0L, none.getViews7());
		assertEquals(0, none.getVideos30());
		assertEquals(0, none.getBigChannels30());
		assertNull(none.getTopVideoUrl());
		// no video to read, no channel to look up
		verify(youtube, times(5)).videos(anyString(), anyString(), anyList());
		verify(youtube, times(5)).subscribers(anyString(), anyString(), anyList());
	}

	@Test
	void aRefusedKeyStopsTheYoutubeCheckAtOnceAndTheRunStillEndsWellWithTheReason() throws Exception {
		withYoutube();
		when(dao.startRun(TODAY)).thenReturn("run-1");
		when(youtube.search(anyString(), anyString(), anyString(), any(), anyInt())).thenThrow(new ExternalApiException(Code.AUTH_REFUSED, 400, "YouTube refused the key"));
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("ITR deadline: what to do now", NEWS, ITR_SIGNALS) + "]"));

		service.gather();

		verify(youtube, times(1)).search(anyString(), anyString(), anyString(), any(), anyInt());
		verify(youtube, never()).videos(anyString(), anyString(), anyList());
		ArgumentCaptor<ObjectNode> sent = ArgumentCaptor.forClass(ObjectNode.class);
		verify(agent).ideas(anyString(), anyString(), sent.capture());
		assertFalse(sent.getValue().has("videos"));
		VideoIdeaTrendDto trend = savedIdeas(1).get(0).getTrend();
		assertFalse(trend.isVideoData());
		assertNull(trend.getViews7());
		// the news still counts: 1 for 12 stories, 1 for the date in 6 days
		assertEquals(2, trend.getScore());
		assertEquals("medium", trend.getLevel());
		verify(dao).finishRun("run-1", "done", 40, 1, "YouTube check: YouTube refused the key.");
	}

	@Test
	void aUsedUpLimitInTheMiddleKeepsWhatWasCountedAndAsksNoMore() throws Exception {
		withYoutube();
		when(dao.startRun(TODAY)).thenReturn("run-1");
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("ITR deadline: what to do now", NEWS, ITR_SIGNALS) + "," + idea("Gold in plain words", NEWS, signals("gold price", 40, 0, null)) + ","
				+ idea("Fixed deposits now", NEWS, signals("fd rate", 1, 0, null)) + "]"));
		when(youtube.search(TUBE, TUBE_KEY, "itr deadline", MONTH_AGO, 50)).thenReturn(List.of("ccccccccc01"));
		when(youtube.videos(TUBE, TUBE_KEY, List.of("ccccccccc01"))).thenReturn(List.of(video("ccccccccc01", "ITR deadline extended", "big", NOW.minus(2, ChronoUnit.DAYS), 30_000)));
		when(youtube.search(TUBE, TUBE_KEY, "gold price", MONTH_AGO, 50)).thenThrow(new ExternalApiException(Code.SLOW_DOWN, 403, "YouTube's free daily limit is used up"));

		service.gather();

		List<VideoIdeaDto> saved = savedIdeas(3);
		assertTrue(saved.get(0).getTrend().isVideoData());
		assertEquals(30_000L, saved.get(0).getTrend().getViews7());
		assertFalse(saved.get(1).getTrend().isVideoData());
		assertEquals("medium", saved.get(1).getTrend().getLevel());
		assertFalse(saved.get(2).getTrend().isVideoData());
		// six themes, the first idea, the refused second idea; the third is not asked
		verify(youtube, times(8)).search(anyString(), anyString(), anyString(), any(), anyInt());
		verify(dao).finishRun("run-1", "done", 40, 3, "YouTube check: YouTube's free daily limit is used up.");
	}

	@Test
	void youtubeThatDoesNotAnswerIsGivenUpAfterThreeTriesAndTheNoteJoinsNothingNew() throws Exception {
		withYoutube();
		when(dao.startRun(TODAY)).thenReturn("run-1");
		when(youtube.search(anyString(), anyString(), anyString(), any(), anyInt())).thenThrow(new ExternalApiException(Code.TIMEOUT, "YouTube did not answer in time"));
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[]"));

		service.gather();

		verify(youtube, times(3)).search(anyString(), anyString(), anyString(), any(), anyInt());
		verify(dao).finishRun("run-1", "done", 40, 0, "No new topic today. YouTube check: YouTube did not answer in time.");
	}

	@Test
	void aYoutubeKeyThatCannotBeReadCountsAsNoKey() throws Exception {
		when(connections.findAll()).thenReturn(List.of(connection(true), tube(true, "tube-enc")));
		when(cipher.decrypt("tube-enc")).thenThrow(new IllegalStateException("no config key"));
		when(dao.startRun(TODAY)).thenReturn("run-1");
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("ITR deadline: what to do now", NEWS, ITR_SIGNALS) + "]"));

		service.gather();

		verifyNoInteractions(youtube);
		assertFalse(savedIdeas(1).get(0).getTrend().isVideoData());
		verify(dao).finishRun("run-1", "done", 40, 1, "");
	}

	@Test
	void aYoutubeFaultOfAnyOtherKindStopsTheCheckAndNeverFailsTheRun() throws Exception {
		withYoutube();
		when(dao.startRun(TODAY)).thenReturn("run-1");
		when(youtube.search(anyString(), anyString(), anyString(), any(), anyInt())).thenThrow(new NullPointerException("odd"));
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("ITR deadline: what to do now", NEWS, ITR_SIGNALS) + "]"));

		service.gather();

		verify(youtube, times(1)).search(anyString(), anyString(), anyString(), any(), anyInt());
		assertFalse(savedIdeas(1).get(0).getTrend().isVideoData());
		verify(dao).finishRun("run-1", "done", 40, 1, "YouTube check: it stopped (NullPointerException).");
	}

	@Test
	void anAnswerInTheOldShapeStillGivesAnIdeaWithATrendOfZeros() throws Exception {
		withYoutube();
		when(dao.startRun(TODAY)).thenReturn("run-1");
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("Why SIPs are being stopped", NEWS) + "]"));

		service.gather();

		VideoIdeaTrendDto trend = savedIdeas(1).get(0).getTrend();
		assertEquals(0, trend.getScore());
		assertEquals("low", trend.getLevel());
		assertNull(trend.getStories());
		assertEquals(2, trend.getStoryDays());
		assertEquals(0, trend.getTopStories());
		assertEquals("", trend.getSearch());
		assertNull(trend.getDeadlineDays());
		assertFalse(trend.isVideoData());
		assertEquals(List.of(), trend.getKeywords());
		// without search words only the six themes are asked
		verify(youtube, times(6)).search(anyString(), anyString(), anyString(), any(), anyInt());
		verify(dao).finishRun("run-1", "done", 40, 1, "");
	}

	@Test
	void theAgentsCountsAreBoundedAndItsSearchWordsAndSourcesAreCheckedAgain() throws Exception {
		withYoutube();
		when(dao.startRun(TODAY)).thenReturn("run-1");
		String sources = "[{\"kind\":\"video\",\"title\":\"Wrong site\",\"url\":\"https://evil.example/watch?v=aaaaaaaaaa1\",\"views\":5},"
				+ "{\"kind\":\"video\",\"title\":\"Extra path\",\"url\":\"https://www.youtube.com/watch?v=aaaaaaaaaa1&next=https://evil.example\",\"views\":5},"
				+ "{\"kind\":\"video\",\"title\":\"No link\",\"url\":\"\",\"views\":5},"
				+ "{\"kind\":\"video\",\"title\":\"Odd views\",\"url\":\"https://www.youtube.com/watch?v=aaaaaaaaaa1\",\"views\":-4},"
				+ "{\"kind\":\"playlist\",\"title\":\"Unknown kind\",\"url\":\"\"},"
				+ "{\"kind\":\"news\",\"title\":\"A headline\",\"url\":\"https://news.google.com/rss/articles/1\",\"views\":77}]";
		String signals = "\"keywords\":[\"ITR Deadline\",\"itr; drop table\",\"" + "x".repeat(41) + "\",7,\"  itr   filing \",\"itr filing\",\"belated return\",\"fourth one\"],"
				+ "\"signals\":{\"deadlineDays\":-3,\"stories\":250,\"storyDays\":30,\"topStories\":99,\"trending\":[7,\"" + "t".repeat(120) + "\"]}";
		String odd = "\"keywords\":\"itr\",\"signals\":{\"deadlineDays\":900,\"stories\":\"many\",\"storyDays\":0,\"topStories\":1.5,\"trending\":\"gold\"}";
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("ITR deadline: what to do now", sources, signals) + "," + idea("Gold in plain words", NEWS, odd) + "]"));

		service.gather();

		// the first search phrase that is plain lowercase words
		verify(youtube).search(TUBE, TUBE_KEY, "itr filing", MONTH_AGO, 50);
		verify(youtube, times(7)).search(anyString(), anyString(), anyString(), any(), anyInt());
		List<VideoIdeaDto> saved = savedIdeas(2);
		VideoIdeaDto first = saved.get(0);
		assertEquals(List.of("Odd views", "A headline"), first.getSources().stream().map(VideoIdeaSourceDto::getTitle).toList());
		assertNull(first.getSources().get(0).getViews());
		assertNull(first.getSources().get(1).getViews());
		VideoIdeaTrendDto trend = first.getTrend();
		assertEquals(100, trend.getStories());
		assertEquals(7, trend.getStoryDays());
		assertEquals(60, trend.getTopStories());
		assertNull(trend.getDeadlineDays());
		assertEquals("t".repeat(80), trend.getSearch());
		assertEquals(List.of("itr filing", "belated return", "fourth one"), trend.getKeywords());
		VideoIdeaTrendDto other = saved.get(1).getTrend();
		assertNull(other.getStories());
		assertEquals(2, other.getStoryDays());
		assertEquals(0, other.getTopStories());
		assertEquals("", other.getSearch());
		// a date more than a year away is kept as the most it can be and earns nothing
		assertEquals(366, other.getDeadlineDays());
		assertEquals(0, other.getScore());
		assertFalse(other.isVideoData());
	}

	@Test
	void aTitleHoldsAPhraseOnlyWholeAndAPluralCountsButALookAlikeDoesNot() {
		assertTrue(VideoIdeaServiceImple.holds("SIPs and FDs compared", List.of("sip")));
		assertTrue(VideoIdeaServiceImple.holds("Banks cut FD rates again", List.of("fd rate")));
		assertTrue(VideoIdeaServiceImple.holds("ITR deadline: the last date", List.of("belated return", "itr deadline")));
		assertTrue(VideoIdeaServiceImple.holds("New credit card rules from January", List.of("credit card")));
		assertTrue(VideoIdeaServiceImple.holds("Why your Credit-Cards cost more", List.of("credit card")));
		// the words are there, but not as the phrase: another order, or other words in between
		assertFalse(VideoIdeaServiceImple.holds("ITR deadline: the last date", List.of("deadline itr")));
		assertFalse(VideoIdeaServiceImple.holds("e-Shram Card 2026 Explained | Benefits, Eligibility, Insurance", List.of("card benefits")));
		assertFalse(VideoIdeaServiceImple.holds("Credit score and your card", List.of("credit card")));
		assertFalse(VideoIdeaServiceImple.holds("Gold", List.of("gold price")));
		assertTrue(VideoIdeaServiceImple.holds("Gold price falls", List.of("gold prices")));
		assertFalse(VideoIdeaServiceImple.holds("Tax news today", List.of("new tax")));
		assertFalse(VideoIdeaServiceImple.holds("A new tax rule", List.of("tax news")));
		assertFalse(VideoIdeaServiceImple.holds("Gold price falls", List.of("gold silver")));
		assertFalse(VideoIdeaServiceImple.holds("Gas price up", List.of("ga price")));
		assertFalse(VideoIdeaServiceImple.holds("Gold price falls", List.of("", "  ")));
		assertFalse(VideoIdeaServiceImple.holds(null, List.of("gold")));
		assertFalse(VideoIdeaServiceImple.holds("Gold price falls", List.of()));
	}

	@Test
	void aTitleIsKeptForTheAgentOnlyWhenMostOfItsLettersAreLatin() {
		assertTrue(VideoIdeaServiceImple.mostlyLatin("SIP vs FD: 2027 guide"));
		assertTrue(VideoIdeaServiceImple.mostlyLatin("SIP kya hai? \u0938\u093f\u092a"));
		assertFalse(VideoIdeaServiceImple.mostlyLatin("\u090f\u0938\u0906\u0908\u092a\u0940 \u0915\u094d\u092f\u093e \u0939\u0948 SIP"));
		assertFalse(VideoIdeaServiceImple.mostlyLatin("2027 !!!"));
		assertFalse(VideoIdeaServiceImple.mostlyLatin(null));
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
