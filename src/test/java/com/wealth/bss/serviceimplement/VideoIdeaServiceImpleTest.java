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
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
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
import com.wealth.bss.serviceinterface.IfChannelReportService;
import com.wealth.bss.serviceinterface.IfVideoChannelService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaDecisionDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaSourceDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaTrendDto;
import com.wealth.common.model.dto.videoideas.VideoIdeasDto;

class VideoIdeaServiceImpleTest {

	private static final String KEY = "service-key-for-tests";
	private static final String ID = "11111111-1111-1111-1111-111111111111";
	private static final String CH = "22222222-2222-2222-2222-222222222222";
	private static final String CH2 = "33333333-3333-3333-3333-333333333333";
	private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
	// Friday 25 December 2026, 07:05 in India.
	private static final Instant NOW = Instant.parse("2026-12-25T01:35:00Z");
	private static final LocalDate TODAY = LocalDate.of(2026, 12, 25);
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private IfWealthVideoIdeaDao dao;
	private IfWealthVideoChannelDao channels;
	private IfWealthConnectionDao connections;
	private SettingsCipher cipher;
	private VideoIdeasAgentClient agent;
	private YoutubeClient youtube;
	private IfChannelReportService reports;
	private IfVideoChannelService videoChannels;
	private IfRequestContextService context;
	private VideoIdeaServiceImple service;

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthVideoIdeaDao.class);
		channels = mock(IfWealthVideoChannelDao.class);
		when(channels.findByUser(any())).thenReturn(List.of(channel(CH)));
		when(channels.findActive()).thenReturn(List.of(channel(CH)));
		connections = mock(IfWealthConnectionDao.class);
		cipher = mock(SettingsCipher.class);
		agent = mock(VideoIdeasAgentClient.class);
		youtube = mock(YoutubeClient.class);
		reports = mock(IfChannelReportService.class);
		videoChannels = mock(IfVideoChannelService.class);
		context = mock(IfRequestContextService.class);
		service = at(NOW);
		when(connections.findAll()).thenReturn(List.of(connection(true)));
		when(cipher.decrypt("enc")).thenReturn("secret");
		when(dao.findIdeas(any(), any(), anyInt())).thenReturn(new ArrayList<>());
		when(dao.findCoveredTitles(any(), any(), anyInt())).thenReturn(new ArrayList<>());
		when(dao.countRunsOn(any(), any())).thenReturn(new DayRuns(0, 0, null));
	}

	// The run is made on the calling thread, so a test sees its result at once.
	private VideoIdeaServiceImple at(Instant now) {
		return new VideoIdeaServiceImple(dao, channels, connections, cipher, agent, youtube, reports, videoChannels, context, KEY, Clock.fixed(now, INDIA), Runnable::run);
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
		verify(dao, times(count)).insertIdea(eq(CH), saved.capture(), eq(TODAY));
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

	// A channel as the migration made the first one: no upload weekdays of its own are needed, the usual ones apply.
	private static VideoChannelDto channel(String id) {
		VideoChannelDto channel = new VideoChannelDto();
		channel.setId(id);
		channel.setTitle("Rupee Basics");
		channel.setTopic("Personal finance for India");
		channel.setLanguages(List.of("ta", "en"));
		channel.setActive(true);
		return channel;
	}

	private static VideoIdeaDecisionDto decision(String id, String what) {
		VideoIdeaDecisionDto request = new VideoIdeaDecisionDto();
		request.setId(id);
		request.setDecision(what);
		return request;
	}

	@Test
	void everyScreenCallIsForAdminsOnly() {
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireMenu("video-ideas");
		assertThrows(KarthiException.class, () -> service.view(null));
		assertThrows(KarthiException.class, () -> service.gather(null));
		assertThrows(KarthiException.class, () -> service.decide(decision(ID, "approve")));
		assertThrows(KarthiException.class, () -> service.add(own("Mine", "", "long", null)));
		assertThrows(KarthiException.class, () -> service.edit(change(ID, "Mine", "")));
		verifyNoInteractions(dao, agent);
	}

	@Test
	void viewShowsTheIdeasAndTheLastRunInIndiaTime() {
		when(dao.findIdeas(eq(CH), eq(TODAY.minusDays(30)), anyInt())).thenReturn(List.of(stored("proposed", "long")));
		when(dao.findLastRun(CH)).thenReturn(new Run("done", 40, 3, "", NOW.minusSeconds(120)));
		VideoIdeasDto view = service.view(null);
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
		when(dao.findLastRun(CH)).thenReturn(new Run("running", 0, 0, "", NOW.minusSeconds(3600)));
		VideoIdeasDto view = service.view(null);
		assertFalse(view.isRunning());
		assertEquals("failed", view.getLastRunStatus());
		assertEquals(VideoIdeaServiceImple.NOTE_STALE, view.getLastRunNote());
	}

	@Test
	void gatherWithoutAnAgentStartsNothingAndSaysWhy() {
		when(connections.findAll()).thenReturn(List.of(connection(false)));
		VideoIdeasDto view = service.gather(null);
		assertFalse(view.isAgentReady());
		assertEquals(VideoIdeaServiceImple.NOTE_NO_AGENT, view.getNote());
		verify(dao, never()).startRun(any(), any());
		verifyNoInteractions(agent);
	}

	@Test
	void gatherWhileARunIsGoingStartsNoSecondRun() {
		when(dao.startRun(CH, TODAY)).thenReturn(null);
		assertEquals(VideoIdeaServiceImple.NOTE_GOING, service.gather(null).getNote());
		verifyNoInteractions(agent);
	}

	@Test
	void aRunSendsOnlyTheDayTheCountEarlierTitlesAndWhatTheChannelIsAboutAndStoresTheCheckedIdeas() throws Exception {
		when(dao.startRun(CH, TODAY)).thenReturn("run-1");
		when(dao.findCoveredTitles(eq(CH), eq(TODAY.minusDays(120)), anyInt())).thenReturn(List.of("Power of compounding"));
		String http = "[{\"kind\":\"news\",\"title\":\"Plain link\",\"url\":\"http://example.com/a\"}]";
		String noLink = "[{\"kind\":\"news\",\"title\":\"No link\",\"url\":\"\"}]";
		String date = "[{\"kind\":\"date\",\"title\":\"Union Budget (usual date)\",\"url\":\"\",\"date\":\"2027-02-01T00:00:00Z\"},{\"kind\":\"other\",\"title\":\"x\",\"url\":\"\"}]";
		when(agent.ideas(eq("https://agent.example"), eq("secret"), any())).thenReturn(answer("[" + idea("Why SIPs are being <b>stopped</b>", NEWS) + "," + idea("POWER OF COMPOUNDING", NEWS) + ","
				+ idea("An idea with a plain link", http) + "," + idea("An idea with no link", noLink) + "," + idea("An idea with no source", "[]") + "," + idea("Budget in plain words", date) + ","
				+ idea("why sips are being stopped", NEWS) + "]"));

		assertNull(service.gather(null).getNote());

		ArgumentCaptor<ObjectNode> sent = ArgumentCaptor.forClass(ObjectNode.class);
		verify(agent).ideas(anyString(), anyString(), sent.capture());
		assertEquals("{\"today\":\"2026-12-25\",\"max\":10,\"covered\":[\"Power of compounding\"],\"channel\":{\"title\":\"Rupee Basics\",\"topic\":\"Personal finance for India\",\"languages\":[\"ta\",\"en\"],\"searchWords\":[],\"countries\":[]}}", sent.getValue().toString());
		ArgumentCaptor<VideoIdeaDto> saved = ArgumentCaptor.forClass(VideoIdeaDto.class);
		verify(dao, times(2)).insertIdea(eq(CH), saved.capture(), eq(TODAY));
		VideoIdeaDto first = saved.getAllValues().get(0);
		assertEquals("Why SIPs are being stopped", first.getTitle());
		assertEquals("this_week", first.getUrgency());
		assertEquals("https://news.google.com/rss/articles/1", first.getSources().get(0).getUrl());
		VideoIdeaDto second = saved.getAllValues().get(1);
		assertEquals("Budget in plain words", second.getTitle());
		assertEquals(1, second.getSources().size());
		assertEquals("2027-02-01", second.getSources().get(0).getDate());
		verify(dao).expireIdeas(CH, TODAY.minusDays(4)); // found 5 days ago or earlier
		verify(dao).finishRun("run-1", "done", 40, 2, "");
	}

	@Test
	void aRunTheAgentRefusesIsSavedAsFailedWithAPlainNote() {
		when(dao.startRun(CH, TODAY)).thenReturn("run-1");
		when(agent.ideas(anyString(), anyString(), any())).thenThrow(new AgentFailure("AI_DEFERRED", 30000));
		service.gather(null);
		verify(dao, never()).insertIdea(any(), any(), any());
		verify(dao).finishRun("run-1", "failed", 0, 0, "The AI agent could not answer (AI_DEFERRED).");
	}

	@Test
	void aRunWithNothingNewSaysSo() throws Exception {
		when(dao.startRun(CH, TODAY)).thenReturn("run-1");
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[]"));
		service.gather(null);
		verify(dao).finishRun("run-1", "done", 40, 0, "No new topic today.");
	}

	@Test
	void theTickNeedsTheServiceKey() {
		assertThrows(KarthiException.class, () -> service.runDue("wrong"));
		assertThrows(KarthiException.class, () -> service.runDue(null));
		verifyNoInteractions(reports);
		verifyNoInteractions(videoChannels);
		assertThrows(KarthiException.class, () -> new VideoIdeaServiceImple(dao, channels, connections, cipher, agent, youtube, reports, videoChannels, context, "", Clock.fixed(NOW, INDIA), Runnable::run).runDue(""));
		verifyNoInteractions(dao);
	}

	@Test
	void theTickStartsNothingBeforeSevenInIndia() {
		assertEquals(0, at(Instant.parse("2026-12-25T01:29:00Z")).runDue(KEY));
		verifyNoInteractions(dao);
	}

	@Test
	void theTickStartsTheDaysRunOnceFromSeven() throws Exception {
		when(dao.startRun(CH, TODAY)).thenReturn("run-1");
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("Why SIPs are being stopped", NEWS) + "]"));
		assertEquals(1, service.runDue(KEY));
		verify(reports).countDue();
		verify(reports).listsDue();
		verify(videoChannels).checkSigninsDue();
		verify(dao).finishRun("run-1", "done", 40, 1, "");

		when(dao.countRunsOn(CH, TODAY)).thenReturn(new DayRuns(1, 0, NOW));
		when(dao.findLastRun(CH)).thenReturn(new Run("done", 40, 1, "", NOW));
		assertEquals(0, service.runDue(KEY));
		// the day is settled: the next tick reads nothing
		assertEquals(0, service.runDue(KEY));
		verify(dao, times(2)).countRunsOn(CH, TODAY);
		verify(dao, times(1)).startRun(CH, TODAY);
	}

	@Test
	void theTickWaitsWhileARunIsGoingAndRetriesAFailedOneLaterUpToThreeTimes() {
		when(dao.startRun(CH, TODAY)).thenReturn(null);
		when(dao.findLastRun(CH)).thenReturn(new Run("running", 0, 0, "", NOW.minusSeconds(60)));
		when(dao.countRunsOn(CH, TODAY)).thenReturn(new DayRuns(1, 0, NOW.minusSeconds(60)));
		assertEquals(0, service.runDue(KEY));
		verify(dao, never()).startRun(any(), any());

		when(dao.findLastRun(CH)).thenReturn(new Run("failed", 0, 0, "x", NOW.minusSeconds(600)));
		when(dao.countRunsOn(CH, TODAY)).thenReturn(new DayRuns(0, 1, NOW.minusSeconds(600)));
		assertEquals(0, service.runDue(KEY));
		verify(dao, never()).startRun(any(), any());

		when(dao.countRunsOn(CH, TODAY)).thenReturn(new DayRuns(0, 1, NOW.minusSeconds(2400)));
		when(dao.startRun(CH, TODAY)).thenReturn("run-2");
		when(agent.ideas(anyString(), anyString(), any())).thenThrow(new AgentFailure("UNREACHABLE", 0));
		assertEquals(1, service.runDue(KEY));

		when(dao.countRunsOn(CH, TODAY)).thenReturn(new DayRuns(0, 3, NOW.minusSeconds(7200)));
		assertEquals(0, service.runDue(KEY));
		verify(dao, times(1)).startRun(CH, TODAY);
	}

	@Test
	void theTickClearsARunLeftGoingByARestartAndStartsAgain() throws Exception {
		when(dao.findLastRun(CH)).thenReturn(new Run("running", 0, 0, "", NOW.minusSeconds(3600)));
		when(dao.countRunsOn(CH, TODAY)).thenReturn(new DayRuns(0, 1, NOW.minusSeconds(3600)));
		when(dao.startRun(CH, TODAY)).thenReturn("run-3");
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[]"));
		assertEquals(1, service.runDue(KEY));
		verify(dao, times(2)).expireRuns(600, VideoIdeaServiceImple.NOTE_STALE);
	}

	@Test
	void theTickDoesNothingWithoutAnAgent() {
		when(connections.findAll()).thenReturn(new ArrayList<>());
		assertEquals(0, service.runDue(KEY));
		verify(dao, never()).startRun(any(), any());
	}

	@Test
	void approvingGivesTheNextFreeDayForTheFormat() {
		when(dao.findIdea(ID)).thenReturn(stored("proposed", "long"));
		when(dao.findPlannedDays(CH, TODAY)).thenReturn(List.of(LocalDate.of(2026, 12, 29)));
		service.decide(decision(ID, "approve"));
		verify(dao).decide(ID, "proposed", "approved", LocalDate.of(2027, 1, 1));

		assertEquals(LocalDate.of(2026, 12, 29), VideoIdeaServiceImple.nextSlot(VideoIdeaServiceImple.slotDays(channel(CH), "long"), TODAY, Set.of()));
		assertEquals(LocalDate.of(2026, 12, 26), VideoIdeaServiceImple.nextSlot(VideoIdeaServiceImple.slotDays(channel(CH), "short"), TODAY, Set.of()));
		assertEquals(LocalDate.of(2026, 12, 30), VideoIdeaServiceImple.nextSlot(VideoIdeaServiceImple.slotDays(channel(CH), "short"), TODAY, Set.of(LocalDate.of(2026, 12, 26))));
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
		when(dao.findPlannedDays(CH, TODAY)).thenReturn(List.of(LocalDate.of(2026, 12, 29)));
		VideoIdeasDto view = service.add(own("  My  own <b>idea</b> ", null, null, null));
		verify(dao).insertOwnIdea(CH, "My own idea", "", "long", TODAY, LocalDate.of(2027, 1, 1));
		assertNull(view.getNote());

		service.add(own("A short one", "Say it in 40 seconds.", "short", " "));
		verify(dao).insertOwnIdea(CH, "A short one", "Say it in 40 seconds.", "short", TODAY, LocalDate.of(2026, 12, 26));
	}

	@Test
	void anOwnIdeaTakesTheDayTheOwnerPicked() {
		// A Sunday: the owner's own day need not be one of the usual days. Today is allowed too.
		service.add(own("Sunday special", "", "long", "2026-12-27"));
		verify(dao).insertOwnIdea(CH, "Sunday special", "", "long", TODAY, LocalDate.of(2026, 12, 27));
		service.add(own("Out today", "", "short", TODAY.toString()));
		verify(dao).insertOwnIdea(CH, "Out today", "", "short", TODAY, TODAY);
		service.add(own("A year on", "", "long", TODAY.plusDays(365).toString()));
		verify(dao).insertOwnIdea(CH, "A year on", "", "long", TODAY, TODAY.plusDays(365));
	}

	@Test
	void anOwnIdeaIsNotSavedWhenTheDayCannotBeUsedOrTheTitleIsListed() {
		when(dao.findPlannedDays(CH, TODAY)).thenReturn(List.of(LocalDate.of(2026, 12, 29)));
		assertEquals(VideoIdeaServiceImple.NOTE_DAY_TAKEN, service.add(own("Mine", "", "long", "2026-12-29")).getNote());
		assertEquals(VideoIdeaServiceImple.NOTE_DAY_RANGE, service.add(own("Mine", "", "long", TODAY.minusDays(1).toString())).getNote());
		assertEquals(VideoIdeaServiceImple.NOTE_DAY_RANGE, service.add(own("Mine", "", "long", TODAY.plusDays(366).toString())).getNote());

		when(dao.findIdeas(eq(CH), eq(TODAY.minusDays(30)), anyInt())).thenReturn(List.of(stored("rejected", "long")));
		assertEquals(VideoIdeaServiceImple.NOTE_TITLE_LISTED, service.add(own("a STORED idea", "", "long", null)).getNote());
		verify(dao, never()).insertOwnIdea(any(), any(), any(), any(), any(), any());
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
		verify(dao, never()).insertOwnIdea(any(), any(), any(), any(), any(), any());
	}

	@Test
	void theOwnerCanMoveAnApprovedIdeaToAnotherFreeDay() {
		VideoIdeaDto approved = stored("approved", "long");
		approved.setPlannedOn("2026-12-29");
		when(dao.findIdea(ID)).thenReturn(approved);
		when(dao.findPlannedDays(CH, TODAY)).thenReturn(List.of(LocalDate.of(2026, 12, 29), LocalDate.of(2027, 1, 1)));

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
		when(dao.startRun(CH, TODAY)).thenReturn("run-1");
		String signals = "\"keywords\":[\"itr deadline\"],\"signals\":{\"deadlineDays\":6,\"stories\":34,\"storyDays\":2,\"topStories\":1,\"trending\":[\"itr refund status\",\"second\"]}";
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("ITR deadline: what to do now", NEWS, signals) + "]"));

		service.gather(null);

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
		assertFalse(service.view(null).isYoutubeReady());
	}

	@Test
	void onTheNewsAloneThreePointsAreHighTwoAreMediumAndFewerAreLow() throws Exception {
		when(dao.startRun(CH, TODAY)).thenReturn("run-1");
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("Gold in plain words", NEWS, signals("gold price", 100, 1, null)) + "," + idea("ITR deadline: what to do now", NEWS, signals("itr deadline", 5, 0, 6))
				+ "," + idea("Fixed deposits now", NEWS, signals("fd rate", 10, 0, null)) + "," + idea("Your emergency fund", NEWS, signals("emergency fund", 1, 0, null))
				+ "," + idea("A date far away", NEWS, signals("union budget", 4, 0, 15)) + "]"));

		service.gather(null);

		List<VideoIdeaTrendDto> trends = savedIdeas(5).stream().map(VideoIdeaDto::getTrend).toList();
		assertEquals(List.of(3, 2, 1, 0, 0), trends.stream().map(VideoIdeaTrendDto::getScore).toList());
		assertEquals(List.of("high", "medium", "low", "low", "low"), trends.stream().map(VideoIdeaTrendDto::getLevel).toList());
		verifyNoInteractions(youtube);
	}

	@Test
	void theYoutubeCheckIsOnOnlyWithAKeyThatIsSavedAndSwitchedOn() {
		when(connections.findAll()).thenReturn(List.of(connection(true), tube(false, "tube-enc")));
		assertFalse(service.view(null).isYoutubeReady());
		when(connections.findAll()).thenReturn(List.of(connection(true), tube(true, null)));
		assertFalse(service.view(null).isYoutubeReady());
		when(connections.findAll()).thenReturn(List.of(connection(true), tube(true, "tube-enc")));
		VideoIdeasDto view = service.view(null);
		assertTrue(view.isYoutubeReady());
		assertTrue(view.isAgentReady());
	}

	@Test
	void withAKeyEachIdeaIsMeasuredOnItsSearchPhraseAndTheAgentGetsNoVideoAndNoKey() throws Exception {
		withYoutube();
		when(dao.startRun(CH, TODAY)).thenReturn("run-1");
		String sources = "[{\"kind\":\"suggest\",\"title\":\"itr deadline extended\",\"publisher\":\"YouTube search\",\"url\":\"https://www.youtube.com/results?search_query=itr%20deadline%20extended\",\"date\":\"2026-12-25\"},"
				+ "{\"kind\":\"search\",\"title\":\"itr refund status\",\"publisher\":\"2000+ searches\",\"url\":\"\",\"date\":\"2026-12-25\"}]";
		// the typed search, the word it began with, then the agent's own news phrase
		String signals = "\"keywords\":[\"itr deadline extended\",\"itr\",\"belated return\"],\"signals\":{\"deadlineDays\":6,\"stories\":12,\"storyDays\":2,\"topStories\":0,\"trending\":[]}";
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("ITR deadline: what to do now", sources, signals) + "]"));
		when(youtube.search(TUBE, TUBE_KEY, "itr deadline extended", MONTH_AGO, 25, "IN")).thenReturn(List.of("ccccccccc01", "ccccccccc02", "ccccccccc03", "ccccccccc04"));
		when(youtube.videos(TUBE, TUBE_KEY, List.of("ccccccccc01", "ccccccccc02", "ccccccccc03", "ccccccccc04"))).thenReturn(List.of(
				video("ccccccccc01", "ITR deadline extended? What to do", "big", NOW.minus(2, ChronoUnit.DAYS), 600_000), video("ccccccccc02", "Belated return explained", "small", NOW.minus(20, ChronoUnit.DAYS), 2_000_000),
				video("ccccccccc03", "Cricket highlights", "other", NOW.minus(1, ChronoUnit.DAYS), 9_000_000), video("ccccccccc04", "Last day for ITR filing", "big", NOW.minus(6, ChronoUnit.DAYS), 150_000)));
		when(youtube.subscribers(TUBE, TUBE_KEY, List.of("big", "small"))).thenReturn(Map.of("big", 250_000L, "small", 9_000L));

		service.gather(null);

		ArgumentCaptor<ObjectNode> sent = ArgumentCaptor.forClass(ObjectNode.class);
		verify(agent).ideas(anyString(), anyString(), sent.capture());
		assertEquals("{\"today\":\"2026-12-25\",\"max\":10,\"covered\":[],\"channel\":{\"title\":\"Rupee Basics\",\"topic\":\"Personal finance for India\",\"languages\":[\"ta\",\"en\"],\"searchWords\":[],\"countries\":[]}}", sent.getValue().toString());
		verify(youtube, times(1)).search(anyString(), anyString(), anyString(), any(), anyInt(), anyString());

		VideoIdeaDto idea = savedIdeas(1).get(0);
		assertEquals(2, idea.getSources().size());
		assertEquals("suggest", idea.getSources().get(0).getKind());
		assertEquals("itr deadline extended", idea.getSources().get(0).getTitle());
		assertEquals("https://www.youtube.com/results?search_query=itr%20deadline%20extended", idea.getSources().get(0).getUrl());
		assertNull(idea.getSources().get(0).getViews());
		assertEquals("search", idea.getSources().get(1).getKind());
		VideoIdeaTrendDto trend = idea.getTrend();
		assertTrue(trend.isVideoData());
		// the fourth title does not hold the typed search whole, but it holds the word the search began with
		assertEquals(2, trend.getVideos7());
		assertEquals(750_000L, trend.getViews7());
		assertEquals(3, trend.getVideos30());
		assertEquals(1, trend.getBigChannels30());
		assertEquals("Belated return explained", trend.getTopVideoTitle());
		assertEquals("Channel small", trend.getTopVideoChannel());
		assertEquals("https://www.youtube.com/watch?v=ccccccccc02", trend.getTopVideoUrl());
		assertEquals(2_000_000L, trend.getTopVideoViews());
		assertEquals(List.of("itr deadline extended", "itr", "belated return"), trend.getKeywords());
		// 1 for 12 stories, 1 for the date in 6 days, 4 for the month's most watched video (20 lakh, more than the week's 7.5 lakh)
		assertEquals(6, trend.getScore());
		assertEquals("high", trend.getLevel());
		verify(dao).finishRun("run-1", "done", 40, 1, "");
	}

	@Test
	void ofTenIdeasTheSixStrongestAreSavedMostPointsFirstThenMostViews() throws Exception {
		withYoutube();
		when(dao.startRun(CH, TODAY)).thenReturn("run-1");
		long[] views = { 0, 600_000, 20_000, 150_000, 0, 900_000, 120_000, 5_000, 20_000, 0 };
		StringBuilder ideas = new StringBuilder();
		for (int i = 0; i < views.length; i++) {
			String id = "vvvvvvvvvv" + i;
			ideas.append(idea("Idea " + i, NEWS, signals("topic " + i, 0, 0, null))).append(",");
			when(youtube.search(TUBE, TUBE_KEY, "topic " + i, MONTH_AGO, 25, "IN")).thenReturn(List.of(id));
			when(youtube.videos(TUBE, TUBE_KEY, List.of(id))).thenReturn(List.of(video(id, "Topic " + i + " explained", "c" + i, NOW.minus(1, ChronoUnit.DAYS), views[i])));
		}
		// An eleventh idea, strong on the news: more than was asked for, so it is neither measured nor saved.
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + ideas + idea("Idea 10", NEWS, signals("topic 10", 100, 1, 3)) + "]"));

		service.gather(null);

		verify(youtube, times(10)).search(anyString(), anyString(), anyString(), any(), anyInt(), anyString());
		// 4 points: 9 lakh before 6 lakh; 2 points: 1.5 lakh before 1.2 lakh; 1 point with the same views: the agent's order
		assertEquals(List.of("Idea 5", "Idea 1", "Idea 3", "Idea 6", "Idea 2", "Idea 8"), savedIdeas(6).stream().map(VideoIdeaDto::getTitle).toList());
		verify(dao).finishRun("run-1", "done", 40, 6, "");
	}

	@Test
	void aSearchPhraseOfSixtyLettersIsAskedAndALongerOneIsNot() throws Exception {
		withYoutube();
		when(dao.startRun(CH, TODAY)).thenReturn("run-1");
		String sixty = "a".repeat(60);
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("Gold in plain words", NEWS, "\"keywords\":[\"" + "b".repeat(61) + "\",\"" + sixty + "\"],\"signals\":{}") + "]"));

		service.gather(null);

		verify(youtube).search(TUBE, TUBE_KEY, sixty, MONTH_AGO, 25, "IN");
		assertEquals(List.of(sixty), savedIdeas(1).get(0).getTrend().getKeywords());
	}

	@Test
	void anEmptyRunShowsTwoTitlesThatAnsweredNoSearch() throws Exception {
		when(dao.startRun(CH, TODAY)).thenReturn("run-1", "run-2");
		String head = "{\"ok\":true,\"headlines\":40,\"feeds\":{\"phrases\":96},\"ideas\":[],\"sent\":3,\"asks\":1,\"dropped\":{\"ungrounded\":3},\"rejected\":";
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(
				MAPPER.readTree(head + "[{\"title\":\"Why SIPs stopped\",\"search\":\"upi pin\"},{\"title\":\"<b>Banks</b> cut rates\",\"search\":\"\"},{\"title\":\"Third\"}]}"),
				MAPPER.readTree(head + "[7,{\"title\":\"" + "a".repeat(90) + "\",\"search\":\"" + "b".repeat(90) + "\"},{\"title\":\"" + "c".repeat(90) + "\"}]}"));

		service.gather(null);
		service.gather(null);

		String said = "The AI sent 3 ideas and none could be used: 3 not answering a search. Not used: ";
		verify(dao).finishRun("run-1", "done", 40, 0, said + "\"Why SIPs stopped\" (for: upi pin); \"Banks cut rates\" (no search named).");
		verify(dao).finishRun("run-2", "done", 40, 0, said + "\"" + "a".repeat(45) + "\" (for: " + "b".repeat(25) + "); \"" + "c".repeat(45) + "\" (no search named).");
	}

	@Test
	void anEmptyRunSaysWhatTheAiSentAndWhyNothingWasKept() throws Exception {
		when(dao.startRun(CH, TODAY)).thenReturn("run-1", "run-2", "run-3", "run-4");
		String head = "{\"ok\":true,\"headlines\":40,\"feeds\":{\"phrases\":96},\"ideas\":[],";
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(MAPPER.readTree(head + "\"sent\":9,\"asks\":2,\"dropped\":{\"repeated\":6,\"ungrounded\":2,\"unsafe\":0,\"unreadable\":1}}"),
				MAPPER.readTree(head + "\"sent\":0,\"asks\":2,\"dropped\":{}}"), MAPPER.readTree(head + "\"sent\":1,\"asks\":1,\"dropped\":{\"unsafe\":1}}"),
				MAPPER.readTree(head + "\"sent\":-4,\"asks\":\"x\",\"dropped\":[]}"));

		for (int i = 0; i < 4; i++) {
			service.gather(null);
		}

		verify(dao).finishRun("run-1", "done", 40, 0, "The AI sent 9 ideas (asked twice) and none could be used: 6 on a topic already listed, 2 not answering a search, 1 incomplete.");
		verify(dao).finishRun("run-2", "done", 40, 0, "The AI sent no ideas (asked twice).");
		verify(dao).finishRun("run-3", "done", 40, 0, "The AI sent 1 idea and none could be used: 1 promising a return or giving a tip.");
		verify(dao).finishRun("run-4", "done", 40, 0, "The AI sent no ideas.");
	}

	@Test
	void whenTheAgentReadNoSearchPhraseTheRunSaysTheNewsWasUsed() throws Exception {
		when(dao.startRun(CH, TODAY)).thenReturn("run-1", "run-2", "run-3");
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(MAPPER.readTree("{\"ok\":true,\"headlines\":40,\"feeds\":{\"phrases\":0},\"ideas\":[" + idea("Why SIPs are being stopped", NEWS) + "]}"),
				MAPPER.readTree("{\"ok\":true,\"headlines\":40,\"feeds\":{\"phrases\":0},\"ideas\":[]}"), MAPPER.readTree("{\"ok\":true,\"headlines\":40,\"feeds\":{\"phrases\":140},\"ideas\":[]}"));

		service.gather(null);
		service.gather(null);
		service.gather(null);

		verify(dao).finishRun("run-1", "done", 40, 1, VideoIdeaServiceImple.NOTE_NO_SEARCHES);
		verify(dao).finishRun("run-2", "done", 40, 0, "No new topic today. " + VideoIdeaServiceImple.NOTE_NO_SEARCHES);
		verify(dao).finishRun("run-3", "done", 40, 0, "No new topic today.");
	}

	@Test
	void withYoutubeTheViewsGiveOneTwoOrFourPointsTheMonthsMostWatchedVideoCountsAndHighNeedsFour() throws Exception {
		withYoutube();
		when(dao.startRun(CH, TODAY)).thenReturn("run-1");
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("Gold in plain words", NEWS, signals("gold price", 0, 0, null)) + "," + idea("Fixed deposits now", NEWS, signals("fd rate", 100, 1, null))
				+ "," + idea("ITR deadline: what to do now", NEWS, signals("itr deadline", 30, 0, null)) + "," + idea("Your emergency fund", NEWS, signals("emergency fund", 0, 0, null))
				+ "," + idea("Sukanya account basics", NEWS, signals("sukanya account", 0, 0, null)) + "," + idea("A topic nobody films", NEWS, signals("quiet topic", 0, 0, null)) + "]"));
		when(youtube.search(TUBE, TUBE_KEY, "gold price", MONTH_AGO, 25, "IN")).thenReturn(List.of("ggggggggg01"));
		when(youtube.videos(TUBE, TUBE_KEY, List.of("ggggggggg01"))).thenReturn(List.of(video("ggggggggg01", "Gold prices crash", "g", NOW.minus(1, ChronoUnit.DAYS), 500_000)));
		// On the topic but without a view: the news alone gives 3, which is not high once YouTube is counted.
		when(youtube.search(TUBE, TUBE_KEY, "fd rate", MONTH_AGO, 25, "IN")).thenReturn(List.of("fffffffff01"));
		when(youtube.videos(TUBE, TUBE_KEY, List.of("fffffffff01"))).thenReturn(List.of(video("fffffffff01", "Banks cut FD rates again", "f", NOW.minus(1, ChronoUnit.DAYS), 0)));
		when(youtube.search(TUBE, TUBE_KEY, "itr deadline", MONTH_AGO, 25, "IN")).thenReturn(List.of("iiiiiiiii01"));
		when(youtube.videos(TUBE, TUBE_KEY, List.of("iiiiiiiii01"))).thenReturn(List.of(video("iiiiiiiii01", "ITR deadline: last call", "i", NOW.minus(3, ChronoUnit.DAYS), 100_000)));
		// Eight days old: not a video of the week, but as the month's most watched one its views still count.
		when(youtube.search(TUBE, TUBE_KEY, "emergency fund", MONTH_AGO, 25, "IN")).thenReturn(List.of("eeeeeeeee01"));
		when(youtube.videos(TUBE, TUBE_KEY, List.of("eeeeeeeee01"))).thenReturn(List.of(video("eeeeeeeee01", "Emergency fund basics", "e", NOW.minus(8, ChronoUnit.DAYS), 120_000)));
		when(youtube.search(TUBE, TUBE_KEY, "sukanya account", MONTH_AGO, 25, "IN")).thenReturn(List.of("sssssssss01"));
		when(youtube.videos(TUBE, TUBE_KEY, List.of("sssssssss01"))).thenReturn(List.of(video("sssssssss01", "Sukanya account in 5 minutes", "s", NOW.minus(1, ChronoUnit.DAYS), 10_000)));

		service.gather(null);

		List<VideoIdeaTrendDto> trends = savedIdeas(6).stream().map(VideoIdeaDto::getTrend).toList();
		// saved strongest first: of the two with 4 points, gold (5 lakh views) comes before the ITR idea (1 lakh)
		assertEquals(List.of("Gold in plain words", "ITR deadline: what to do now", "Fixed deposits now"), savedIdeas(6).subList(0, 3).stream().map(VideoIdeaDto::getTitle).toList());
		assertEquals(List.of(4, 4, 3, 2, 1, 0), trends.stream().map(VideoIdeaTrendDto::getScore).toList());
		assertEquals(List.of("high", "high", "medium", "medium", "low", "low"), trends.stream().map(VideoIdeaTrendDto::getLevel).toList());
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
		when(dao.startRun(CH, TODAY)).thenReturn("run-1");
		when(youtube.search(anyString(), anyString(), anyString(), any(), anyInt(), anyString())).thenThrow(new ExternalApiException(Code.AUTH_REFUSED, 400, "YouTube refused the key"));
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("ITR deadline: what to do now", NEWS, ITR_SIGNALS) + "]"));

		service.gather(null);

		verify(youtube, times(1)).search(anyString(), anyString(), anyString(), any(), anyInt(), anyString());
		verify(youtube, never()).videos(anyString(), anyString(), anyList());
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
		when(dao.startRun(CH, TODAY)).thenReturn("run-1");
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("ITR deadline: what to do now", NEWS, ITR_SIGNALS) + "," + idea("Gold in plain words", NEWS, signals("gold price", 40, 0, null)) + ","
				+ idea("Fixed deposits now", NEWS, signals("fd rate", 1, 0, null)) + "]"));
		when(youtube.search(TUBE, TUBE_KEY, "itr deadline", MONTH_AGO, 25, "IN")).thenReturn(List.of("ccccccccc01"));
		when(youtube.videos(TUBE, TUBE_KEY, List.of("ccccccccc01"))).thenReturn(List.of(video("ccccccccc01", "ITR deadline extended", "big", NOW.minus(2, ChronoUnit.DAYS), 30_000)));
		when(youtube.search(TUBE, TUBE_KEY, "gold price", MONTH_AGO, 25, "IN")).thenThrow(new ExternalApiException(Code.SLOW_DOWN, 403, "YouTube's free daily limit is used up"));

		service.gather(null);

		List<VideoIdeaDto> saved = savedIdeas(3);
		assertTrue(saved.get(0).getTrend().isVideoData());
		assertEquals(30_000L, saved.get(0).getTrend().getViews7());
		assertFalse(saved.get(1).getTrend().isVideoData());
		assertEquals("medium", saved.get(1).getTrend().getLevel());
		assertFalse(saved.get(2).getTrend().isVideoData());
		// the first idea, the refused second idea; the third is not asked
		verify(youtube, times(2)).search(anyString(), anyString(), anyString(), any(), anyInt(), anyString());
		verify(dao).finishRun("run-1", "done", 40, 3, "YouTube check: YouTube's free daily limit is used up.");
	}

	@Test
	void youtubeThatDoesNotAnswerIsGivenUpAfterThreeTriesAndTheIdeasAreStillSaved() throws Exception {
		withYoutube();
		when(dao.startRun(CH, TODAY)).thenReturn("run-1");
		when(youtube.search(anyString(), anyString(), anyString(), any(), anyInt(), anyString())).thenThrow(new ExternalApiException(Code.TIMEOUT, "YouTube did not answer in time"));
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("Gold in plain words", NEWS, signals("gold price", 1, 0, null)) + "," + idea("Fixed deposits now", NEWS, signals("fd rate", 1, 0, null)) + ","
				+ idea("Your emergency fund", NEWS, signals("emergency fund", 1, 0, null)) + "," + idea("Sukanya account basics", NEWS, signals("sukanya account", 1, 0, null)) + "]"));

		service.gather(null);

		// the fourth idea is not asked
		verify(youtube, times(3)).search(anyString(), anyString(), anyString(), any(), anyInt(), anyString());
		assertTrue(savedIdeas(4).stream().noneMatch(idea -> idea.getTrend().isVideoData()));
		verify(dao).finishRun("run-1", "done", 40, 4, "YouTube check: YouTube did not answer in time.");
	}

	@Test
	void aYoutubeKeyThatCannotBeReadCountsAsNoKey() throws Exception {
		when(connections.findAll()).thenReturn(List.of(connection(true), tube(true, "tube-enc")));
		when(cipher.decrypt("tube-enc")).thenThrow(new IllegalStateException("no config key"));
		when(dao.startRun(CH, TODAY)).thenReturn("run-1");
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("ITR deadline: what to do now", NEWS, ITR_SIGNALS) + "]"));

		service.gather(null);

		verifyNoInteractions(youtube);
		assertFalse(savedIdeas(1).get(0).getTrend().isVideoData());
		verify(dao).finishRun("run-1", "done", 40, 1, "");
	}

	@Test
	void aYoutubeFaultOfAnyOtherKindStopsTheCheckAndNeverFailsTheRun() throws Exception {
		withYoutube();
		when(dao.startRun(CH, TODAY)).thenReturn("run-1");
		when(youtube.search(anyString(), anyString(), anyString(), any(), anyInt(), anyString())).thenThrow(new NullPointerException("odd"));
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("ITR deadline: what to do now", NEWS, ITR_SIGNALS) + "]"));

		service.gather(null);

		verify(youtube, times(1)).search(anyString(), anyString(), anyString(), any(), anyInt(), anyString());
		assertFalse(savedIdeas(1).get(0).getTrend().isVideoData());
		verify(dao).finishRun("run-1", "done", 40, 1, "YouTube check: it stopped (NullPointerException).");
	}

	@Test
	void anAnswerInTheOldShapeStillGivesAnIdeaWithATrendOfZeros() throws Exception {
		withYoutube();
		when(dao.startRun(CH, TODAY)).thenReturn("run-1");
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("Why SIPs are being stopped", NEWS) + "]"));

		service.gather(null);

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
		// without search words YouTube is not asked
		verify(youtube, never()).search(anyString(), anyString(), anyString(), any(), anyInt(), anyString());
		verify(dao).finishRun("run-1", "done", 40, 1, "");
	}

	@Test
	void theAgentsCountsAreBoundedAndItsSearchWordsAndSourcesAreCheckedAgain() throws Exception {
		withYoutube();
		when(dao.startRun(CH, TODAY)).thenReturn("run-1");
		String sources = "[{\"kind\":\"video\",\"title\":\"Wrong site\",\"url\":\"https://evil.example/watch?v=aaaaaaaaaa1\",\"views\":5},"
				+ "{\"kind\":\"video\",\"title\":\"Extra path\",\"url\":\"https://www.youtube.com/watch?v=aaaaaaaaaa1&next=https://evil.example\",\"views\":5},"
				+ "{\"kind\":\"video\",\"title\":\"No link\",\"url\":\"\",\"views\":5},"
				+ "{\"kind\":\"video\",\"title\":\"Odd views\",\"url\":\"https://www.youtube.com/watch?v=aaaaaaaaaa1\",\"views\":-4},"
				+ "{\"kind\":\"playlist\",\"title\":\"Unknown kind\",\"url\":\"\"},"
				+ "{\"kind\":\"suggest\",\"title\":\"Search on another site\",\"url\":\"https://evil.example/results?search_query=itr\"},"
				+ "{\"kind\":\"suggest\",\"title\":\"Search with more in the link\",\"url\":\"https://www.youtube.com/results?search_query=itr&next=https://evil.example\"},"
				+ "{\"kind\":\"suggest\",\"title\":\"Search without a link\",\"url\":\"\"},"
				+ "{\"kind\":\"news\",\"title\":\"A headline\",\"url\":\"https://news.google.com/rss/articles/1\",\"views\":77}]";
		String signals = "\"keywords\":[\"ITR Deadline\",\"itr; drop table\",\"" + "x".repeat(61) + "\",7,\"  itr   filing \",\"itr filing\",\"belated return\",\"fourth one\"],"
				+ "\"signals\":{\"deadlineDays\":-3,\"stories\":250,\"storyDays\":30,\"topStories\":99,\"trending\":[7,\"" + "t".repeat(120) + "\"]}";
		String odd = "\"keywords\":\"itr\",\"signals\":{\"deadlineDays\":900,\"stories\":\"many\",\"storyDays\":0,\"topStories\":1.5,\"trending\":\"gold\"}";
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("ITR deadline: what to do now", sources, signals) + "," + idea("Gold in plain words", NEWS, odd) + "]"));

		service.gather(null);

		// the first search phrase that is plain lowercase words
		verify(youtube).search(TUBE, TUBE_KEY, "itr filing", MONTH_AGO, 25, "IN");
		verify(youtube, times(1)).search(anyString(), anyString(), anyString(), any(), anyInt(), anyString());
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

	@Test
	void theViewNamesTheUsersChannelsAndTheOneShown() {
		VideoIdeasDto view = service.view(null);
		assertEquals(CH, view.getChannelId());
		assertEquals(1, view.getChannels().size());
		assertEquals("Rupee Basics", view.getChannels().get(0).getTitle());
		verify(reports).reports(CH);
	}

	@Test
	void aChannelOfAnotherUserIsRefused() {
		assertThrows(KarthiException.class, () -> service.view(CH2));
		assertThrows(KarthiException.class, () -> service.gather(CH2));
		VideoIdeaDto own = new VideoIdeaDto();
		own.setTitle("My own idea");
		own.setChannelId(CH2);
		assertThrows(KarthiException.class, () -> service.add(own));
		VideoIdeaDto others = stored("proposed", "long");
		others.setChannelId(CH2);
		when(dao.findIdea(ID)).thenReturn(others);
		assertThrows(KarthiException.class, () -> service.decide(decision(ID, "approve")));
		verify(dao, never()).findIdeas(any(), any(), anyInt());
		verify(dao, never()).decide(any(), any(), any(), any());
		verifyNoInteractions(agent);
	}

	@Test
	void aUserWithoutAChannelSeesAnEmptyPageAndCanStartNothing() {
		when(channels.findByUser(any())).thenReturn(List.of());
		VideoIdeasDto view = service.view(null);
		assertNull(view.getChannelId());
		assertTrue(view.getIdeas().isEmpty());
		assertEquals(VideoIdeaServiceImple.NOTE_NO_CHANNEL, view.getNote());
		assertEquals(VideoIdeaServiceImple.NOTE_NO_CHANNEL, service.gather(null).getNote());
		VideoIdeaDto own = new VideoIdeaDto();
		own.setTitle("My own idea");
		assertThrows(KarthiException.class, () -> service.add(own));
		verifyNoInteractions(dao, agent);
	}

	@Test
	void aPausedChannelDoesNotGather() {
		VideoChannelDto paused = channel(CH);
		paused.setActive(false);
		when(channels.findByUser(any())).thenReturn(List.of(paused));
		assertEquals(VideoIdeaServiceImple.NOTE_PAUSED, service.gather(null).getNote());
		verifyNoInteractions(agent);
		verify(dao, never()).startRun(any(), any());
	}

	@Test
	void theTickRunsEveryActiveChannelWithItsOwnIdeas() throws Exception {
		when(channels.findActive()).thenReturn(List.of(channel(CH), channel(CH2)));
		when(dao.startRun(CH, TODAY)).thenReturn("run-1");
		when(dao.startRun(CH2, TODAY)).thenReturn("run-2");
		when(agent.ideas(anyString(), anyString(), any())).thenReturn(answer("[" + idea("Why SIPs are being stopped", NEWS) + "]"));
		assertEquals(2, service.runDue(KEY));
		verify(dao).insertIdea(eq(CH), any(), eq(TODAY));
		verify(dao).insertIdea(eq(CH2), any(), eq(TODAY));
		verify(dao).findCoveredTitles(eq(CH2), any(), anyInt());
		verify(dao).finishRun("run-2", "done", 40, 1, "");

		// One channel is done for the day, the other failed a while ago: only that one runs again, and the day is not settled.
		when(dao.countRunsOn(CH, TODAY)).thenReturn(new DayRuns(1, 0, NOW));
		when(dao.findLastRun(CH)).thenReturn(new Run("done", 40, 1, "", NOW));
		when(dao.countRunsOn(CH2, TODAY)).thenReturn(new DayRuns(0, 1, NOW.minusSeconds(3600)));
		when(dao.startRun(CH2, TODAY)).thenReturn("run-3");
		assertEquals(1, service.runDue(KEY));
		verify(dao, times(1)).startRun(CH, TODAY);
		verify(dao, times(2)).startRun(CH2, TODAY);
	}

	@Test
	void withNoActiveChannelTheTickStartsNothing() {
		when(channels.findActive()).thenReturn(List.of());
		assertEquals(0, service.runDue(KEY));
		assertEquals(0, service.runDue(KEY));
		verify(channels, times(1)).findActive();
		verifyNoInteractions(dao, agent);
	}

	@Test
	void aChannelsOwnUploadDaysGiveTheDay() {
		VideoChannelDto sundays = channel(CH);
		sundays.setLongDays(List.of(7, 9));
		when(channels.findByUser(any())).thenReturn(List.of(sundays));
		when(dao.findIdea(ID)).thenReturn(stored("proposed", "long"));
		service.decide(decision(ID, "approve"));
		verify(dao).decide(ID, "proposed", "approved", LocalDate.of(2026, 12, 27));
		// its shorts have no days of their own: the usual Wednesday and Saturday
		assertEquals(LocalDate.of(2026, 12, 26), VideoIdeaServiceImple.nextSlot(VideoIdeaServiceImple.slotDays(sundays, "short"), TODAY, Set.of()));
	}

	// The owner's change to an idea, as the screen sends it.
	private static AiCallRequestDto change(String id, String title, String angle) {
		AiCallRequestDto request = new AiCallRequestDto();
		request.setCall("idea-edit");
		request.setData(new java.util.HashMap<>(Map.of("ideaId", id, "title", title, "angle", angle)));
		return request;
	}

	// A stored idea of the caller's own channel.
	private static VideoIdeaDto mineStored(String status) {
		VideoIdeaDto idea = stored(status, "long");
		idea.setChannelId(CH);
		return idea;
	}

	@Test
	void anIdeaStillToDecideOrPlannedCanBeEdited() {
		for (String status : List.of("proposed", "approved")) {
			when(dao.findIdea(ID)).thenReturn(mineStored(status));
			when(dao.editIdea(ID, "A new title", "What it says now")).thenReturn(true);
			AiCallResultDto result = service.edit(change(ID, "  A new <b>title</b> ", "What it\nsays now"));
			assertTrue(result.isOk());
			assertEquals(VideoIdeaServiceImple.NOTE_EDIT_SAVED, result.getNote());
		}
		verify(dao, times(2)).editIdea(ID, "A new title", "What it says now");
	}

	@Test
	void anEditKeepsTheLimitsOfANewIdea() {
		when(dao.findIdea(ID)).thenReturn(mineStored("approved"));
		when(dao.editIdea(eq(ID), anyString(), anyString())).thenReturn(true);
		service.edit(change(ID, "t".repeat(150), "a".repeat(500)));
		verify(dao).editIdea(ID, "t".repeat(100), "a".repeat(400));
	}

	@Test
	void aCartoonChannelKeepsTheWholeStoryWithItsLines() {
		VideoChannelDto cartoon = channel(CH);
		cartoon.setCartoon(true);
		when(channels.findByUser(any())).thenReturn(List.of(cartoon));
		when(dao.findIdea(ID)).thenReturn(mineStored("approved"));
		when(dao.editIdea(eq(ID), anyString(), anyString())).thenReturn(true);
		service.edit(change(ID, "Episode 01", "  Scene 1:   the hill.\r\nA lamp <i>glows</i>.\n\n\n\n\nScene 2:\tthe river.  "));
		verify(dao).editIdea(ID, "Episode 01", "Scene 1: the hill.\nA lamp glows .\n\nScene 2: the river.");
		service.edit(change(ID, "Episode 02", "s".repeat(30_500)));
		verify(dao).editIdea(ID, "Episode 02", "s".repeat(VideoIdeaServiceImple.STORY_MAX));
	}

	@Test
	void anEditThatCannotBeSavedSaysWhy() {
		when(dao.findIdea(ID)).thenReturn(mineStored("approved"));
		AiCallResultDto blank = service.edit(change(ID, "   ", "text"));
		assertFalse(blank.isOk());
		assertEquals(VideoIdeaServiceImple.NOTE_EDIT_TITLE, blank.getNote());

		VideoIdeaDto other = stored("proposed", "short");
		other.setId("99999999-9999-9999-9999-999999999999");
		other.setTitle("Taken Title");
		when(dao.findIdeas(eq(CH), eq(TODAY.minusDays(30)), anyInt())).thenReturn(List.of(mineStored("approved"), other));
		AiCallResultDto listed = service.edit(change(ID, "taken title", "text"));
		assertFalse(listed.isOk());
		assertEquals(VideoIdeaServiceImple.NOTE_TITLE_LISTED, listed.getNote());
		verify(dao, never()).editIdea(any(), any(), any());

		// its own title is not in its way: only the text changes
		when(dao.editIdea(ID, "a stored idea", "new text")).thenReturn(true);
		assertTrue(service.edit(change(ID, "a stored idea", "new text")).isOk());

		for (String status : List.of("rejected", "expired", "built", "uploaded")) {
			when(dao.findIdea(ID)).thenReturn(mineStored(status));
			AiCallResultDto closed = service.edit(change(ID, "Another title", "text"));
			assertFalse(closed.isOk());
			assertEquals(VideoIdeaServiceImple.NOTE_EDIT_CLOSED, closed.getNote());
		}
		verify(dao, never()).editIdea(eq(ID), eq("Another title"), any());

		// made or rejected between the read and the save
		when(dao.findIdea(ID)).thenReturn(mineStored("approved"));
		when(dao.editIdea(ID, "Late title", "text")).thenReturn(false);
		AiCallResultDto late = service.edit(change(ID, "Late title", "text"));
		assertFalse(late.isOk());
		assertEquals(VideoIdeaServiceImple.NOTE_EDIT_CLOSED, late.getNote());
	}

	@Test
	void onlyTheOwnersOwnIdeaCanBeEdited() {
		VideoIdeaDto others = mineStored("approved");
		others.setChannelId(CH2);
		when(dao.findIdea(ID)).thenReturn(others);
		assertThrows(KarthiException.class, () -> service.edit(change(ID, "Mine now", "")));
		// an idea with no channel, one that is not there, a bad id, and a call with nothing in it
		when(dao.findIdea(ID)).thenReturn(stored("approved", "long"));
		assertThrows(KarthiException.class, () -> service.edit(change(ID, "Mine now", "")));
		when(dao.findIdea(ID)).thenReturn(null);
		assertThrows(KarthiException.class, () -> service.edit(change(ID, "Mine now", "")));
		assertThrows(KarthiException.class, () -> service.edit(change("1' OR '1'='1", "Mine now", "")));
		assertThrows(KarthiException.class, () -> service.edit(new AiCallRequestDto()));
		assertThrows(KarthiException.class, () -> service.edit(null));
		verify(dao, never()).editIdea(any(), any(), any());
	}

	@Test
	void theCountryMeasuredIsTheMainFocusCountry() {
		VideoChannelDto channel = new VideoChannelDto();
		assertEquals("IN", VideoIdeaServiceImple.country(channel));
		channel.setCountries(List.of("US", "GB"));
		assertEquals("US", VideoIdeaServiceImple.country(channel));
	}
}
