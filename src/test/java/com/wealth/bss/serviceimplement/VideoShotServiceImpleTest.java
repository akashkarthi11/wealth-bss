package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.ai.chat.client.ChatClient;

import com.wealth.bss.common.model.dao.IfWealthCharacterDao;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao.Idea;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao.Job;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao.Shot;
import com.wealth.bss.serviceinterface.IfRenderService;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;

class VideoShotServiceImpleTest {

	private static final String USER = "user";
	private static final String IDEA = "99999999-2222-3333-4444-555555555555";
	private static final String CHANNEL = "11111111-2222-3333-4444-555555555555";
	private static final String ARUN = "aaaaaaaa-2222-3333-4444-555555555555";
	private static final String MEENA = "bbbbbbbb-2222-3333-4444-555555555555";
	private static final String JOB = "cccccccc-2222-3333-4444-555555555555";

	private final IfWealthVideoShotDao dao = mock(IfWealthVideoShotDao.class);
	private final IfWealthVideoMakeDao makeDao = mock(IfWealthVideoMakeDao.class);
	private final IfWealthCharacterDao characterDao = mock(IfWealthCharacterDao.class);
	private final IfRenderService render = mock(IfRenderService.class);
	private final ChatClient chat = mock(ChatClient.class, Mockito.RETURNS_DEEP_STUBS);
	private VideoShotServiceImple service;

	private static Idea idea(int length) {
		return new Idea(IDEA, CHANNEL, "Arun finds the river", "Arun walks to the river.", "long", "ai_video", 0, length, false, List.of(), false, "ta", "[\"ta\"]", "stories", "Made-up channel");
	}

	@BeforeEach
	void setUp() {
		when(dao.findIdea(USER, IDEA)).thenReturn(idea(0));
		when(makeDao.findChannels(USER)).thenReturn(List.of(new IfWealthVideoMakeDao.Channel(CHANNEL, "Made-up channel", false, true)));
		when(makeDao.findCast(USER)).thenReturn(List.of(new IfWealthVideoMakeDao.Cast(ARUN, "Arun", CHANNEL, false, 1), new IfWealthVideoMakeDao.Cast(MEENA, "Meena", CHANNEL, false, 0),
				new IfWealthVideoMakeDao.Cast("dddddddd-2222-3333-4444-555555555555", "Elsewhere", "other-channel", false, 1)));
		when(characterDao.findCharacters(USER)).thenReturn(List.of(new IfWealthCharacterDao.Character(ARUN, "Arun", "{\"forms\":[{\"name\":\"Rain coat\",\"look\":\"yellow\"}]}"),
				new IfWealthCharacterDao.Character(MEENA, "Meena", "not json")));
		service = new VideoShotServiceImple(dao, makeDao, characterDao, render, chat);
	}

	private AiCallResultDto call(String name, Map<String, Object> data) {
		Map<String, Object> all = new LinkedHashMap<>(data);
		all.put("ideaId", IDEA);
		return service.owner(USER, name, all);
	}

	private static Map<String, Object> shot(int seconds, String action, List<String> who) {
		return Map.of("seconds", seconds, "form", 1, "action", action, "say", "", "who", who);
	}

	@Test
	void theWritersAnswerIsRepairedIntoShots() {
		List<Map<String, Object>> cast = List.of(Map.of("id", ARUN, "name", "Arun", "forms", List.of("Normal", "Rain coat")), Map.of("id", MEENA, "name", "Meena", "forms", List.of("Normal")));
		List<Shot> shots = VideoShotServiceImple.read("Sure!\n{\"shots\":[{\"seconds\":5,\"who\":[\"ARUN\",\"Stranger\",\"Meena\",\"Arun\"],\"form\":\"rain coat\",\"action\":\" He  walks \",\"say\":\"x\"},"
				+ "{\"action\":\"\"},{\"seconds\":1,\"action\":\"River\"},{\"action\":\"Too many\"}]} thanks", cast, 2);
		assertEquals(2, shots.size());
		assertEquals(new Shot(1, 5, List.of(ARUN, MEENA), 2, "He walks", "x"), shots.get(0));
		assertEquals(new Shot(2, 2, List.of(), 1, "River", ""), shots.get(1));
		assertEquals(List.of(), VideoShotServiceImple.read("no json here", cast, 2));
		assertEquals(List.of(), VideoShotServiceImple.read("{broken", cast, 2));
		assertEquals(List.of(), VideoShotServiceImple.read(null, cast, 2));
	}

	@Test
	void theWriterIsToldTheStoryTheCharactersAndTheLanguage() {
		String prompt = VideoShotServiceImple.prompt(idea(30), List.of(Map.of("id", ARUN, "name", "Arun", "forms", List.of("Normal", "Rain coat"), "on", true),
				Map.of("id", MEENA, "name", "Meena", "forms", List.of("Normal"), "on", false)), 6);
		assertTrue(prompt.contains("Arun walks to the river."));
		assertTrue(prompt.contains("- Arun; forms: Normal, Rain coat"));
		assertFalse(prompt.contains("- Meena"));
		assertTrue(prompt.contains("exactly 6 shots"));
		assertTrue(prompt.contains("in Tamil"));
		assertTrue(prompt.contains("wide, 16:9"));
	}

	@Test
	void writingAsksTheAiOnceAndKeepsTheShots() {
		when(chat.prompt().system(anyString()).user(anyString()).call().content()).thenReturn("{\"shots\":[{\"who\":[\"Arun\"],\"action\":\"Arun walks\",\"say\":\"a\"}]}");
		AiCallResultDto result = call("shots-write", Map.of());
		assertTrue(result.isOk());
		assertTrue(result.getNote().endsWith(VideoShotServiceImple.NOTE_USUAL));
		verify(dao).saveShots(IDEA, List.of(new Shot(1, 5, List.of(ARUN), 1, "Arun walks", "a")));
	}

	@Test
	void anUnusableAnswerChangesNothing() {
		when(chat.prompt().system(anyString()).user(anyString()).call().content()).thenThrow(new IllegalStateException("down"));
		assertEquals(VideoShotServiceImple.NOTE_AI_FAILED, call("shots-write", Map.of()).getNote());
		verify(dao, never()).saveShots(any(), any());
	}

	@Test
	void withoutTheAppsAiTheOwnerWritesAlone() {
		service = new VideoShotServiceImple(dao, makeDao, characterDao, render, (ChatClient) null);
		AiCallResultDto result = call("shots-write", Map.of());
		assertEquals(VideoShotServiceImple.NOTE_NO_AI, result.getNote());
		assertEquals(false, result.getData().get("canWrite"));
	}

	@Test
	void aVideoMadeAnotherWayHasNoAiShots() {
		when(makeDao.findChannels(USER)).thenReturn(List.of(new IfWealthVideoMakeDao.Channel(CHANNEL, "Made-up channel", true, false)));
		assertEquals(VideoShotServiceImple.NOTE_NOT_AI, call("shots-write", Map.of()).getNote());
		assertEquals(VideoShotServiceImple.NOTE_NOT_AI, call("shots-start", Map.of()).getNote());
	}

	@Test
	void savedShotsAreCheckedWhole() {
		assertEquals(VideoShotServiceImple.NOTE_SHOTS, call("shots-save", Map.of("shots", List.of())).getNote());
		assertEquals(VideoShotServiceImple.NOTE_SHOTS, call("shots-save", Map.of("shots", List.of(shot(11, "x", List.of())))).getNote());
		assertEquals(VideoShotServiceImple.NOTE_SHOTS, call("shots-save", Map.of("shots", List.of(shot(5, " ", List.of())))).getNote());
		assertEquals(VideoShotServiceImple.NOTE_SHOTS, call("shots-save", Map.of("shots", List.of(shot(5, "x".repeat(601), List.of())))).getNote());
		assertEquals(VideoShotServiceImple.NOTE_WHO, call("shots-save", Map.of("shots", List.of(shot(5, "x", List.of("dddddddd-2222-3333-4444-555555555555"))))).getNote());
		assertEquals(VideoShotServiceImple.NOTE_WHO, call("shots-save", Map.of("shots", List.of(shot(5, "x", List.of(ARUN, ARUN))))).getNote());
		verify(dao, never()).saveShots(any(), any());
		assertTrue(call("shots-save", Map.of("shots", List.of(shot(5, "x", List.of(ARUN, MEENA))), "voice", true)).isOk());
		verify(dao).saveShots(IDEA, List.of(new Shot(1, 5, List.of(ARUN, MEENA), 1, "x", "")));
		verify(dao).saveVoice(USER, IDEA, true);
	}

	@Test
	void whileAJobRunsTheNumberOfShotsStays() {
		when(dao.findJob(USER, IDEA)).thenReturn(new Job(JOB, "open", 2, 24, 0, ""));
		assertEquals(VideoShotServiceImple.NOTE_COUNT, call("shots-save", Map.of("shots", List.of(shot(5, "x", List.of())))).getNote());
		assertEquals(VideoShotServiceImple.NOTE_BUSY, call("shots-write", Map.of()).getNote());
		assertTrue(call("shots-save", Map.of("shots", List.of(shot(5, "x", List.of()), shot(5, "y", List.of())))).isOk());
	}

	@Test
	void startNeedsShotsAndAReferenceImageForEveryCharacterShown() throws Exception {
		assertEquals(VideoShotServiceImple.NOTE_NO_SHOTS, call("shots-start", Map.of()).getNote());
		when(dao.findShots(IDEA)).thenReturn(List.of(new Shot(1, 5, List.of(MEENA), 1, "x", "")));
		assertEquals("Meena" + VideoShotServiceImple.NOTE_NO_REFS, call("shots-start", Map.of()).getNote());
		when(dao.findShots(IDEA)).thenReturn(List.of(new Shot(1, 5, List.of(ARUN), 1, "x", ""), new Shot(2, 5, List.of(), 1, "y", "")));
		assertEquals(VideoShotServiceImple.NOTE_OTHER_JOB, call("shots-start", Map.of()).getNote());
		when(dao.insertJob(USER, IDEA, "Arun finds the river", 2, 24)).thenReturn(JOB);
		assertEquals(VideoShotServiceImple.NOTE_STARTED, call("shots-start", Map.of()).getNote());
		verify(render, Mockito.times(2)).tidy(USER, IDEA);
	}

	@Test
	void aVideoOnItsWayToYoutubeCannotChange() throws Exception {
		when(dao.findJob(USER, IDEA)).thenReturn(new Job(JOB, "joined", 2, 24, 100, ""));
		when(dao.findUpload(IDEA)).thenReturn(new IfWealthVideoShotDao.Upload("open", "", "", ""));
		assertEquals(VideoShotServiceImple.NOTE_UPLOADING, call("shots-remake", Map.of("n", 1)).getNote());
		assertEquals(VideoShotServiceImple.NOTE_UPLOADING, call("shots-stop", Map.of()).getNote());
		assertEquals(VideoShotServiceImple.NOTE_UPLOADING, call("shots-rejoin", Map.of()).getNote());
		verify(dao, never()).remake(anyString(), anyInt());
		verify(render, never()).dropFiles(anyString());
	}

	@Test
	void remakingAShotOfAJoinedVideoOpensItAgain() throws Exception {
		when(dao.findJob(USER, IDEA)).thenReturn(new Job(JOB, "joined", 2, 24, 100, ""));
		assertEquals(VideoShotServiceImple.NOTE_OTHER_JOB, call("shots-remake", Map.of("n", 2)).getNote());
		when(dao.reopenJob(USER, JOB)).thenReturn(true);
		assertEquals(VideoShotServiceImple.NOTE_REMAKE, call("shots-remake", Map.of("n", 2)).getNote());
		verify(dao).remake(JOB, 2);
		verify(render).dropClip(JOB, 2);
		assertEquals(VideoShotServiceImple.NOTE_NO_JOB, call("shots-remake", Map.of("n", 3)).getNote());
	}

	@Test
	void aVideoOfSomeoneElseOrGoneIsNotReached() {
		assertEquals(VideoShotServiceImple.NOTE_GONE, service.owner(USER, "shots-view", Map.of("ideaId", "11111111-2222-3333-4444-555555555555")).getNote());
		assertEquals(VideoShotServiceImple.NOTE_GONE, service.owner(USER, "shots-view", Map.of("ideaId", "x")).getNote());
		assertEquals(VideoShotServiceImple.NOTE_UNKNOWN, call("shots-other", Map.of()).getNote());
	}

	@Test
	void aFailedShotShowsAsFailedWithItsReason() {
		when(dao.findJob(USER, IDEA)).thenReturn(new Job(JOB, "open", 2, 24, 0, ""));
		when(dao.findParts(JOB)).thenReturn(List.of(new IfWealthVideoShotDao.Part(1, "", "waiting", 0, 3, "out of memory"), new IfWealthVideoShotDao.Part(2, "Laptop B", "rendering", 0, 1, "")));
		@SuppressWarnings("unchecked")
		List<Map<String, Object>> list = (List<Map<String, Object>>) ((Map<String, Object>) call("shots-view", Map.of()).getData().get("job")).get("list");
		assertEquals("failed", list.get(0).get("state"));
		assertEquals("out of memory", list.get(0).get("note"));
		assertEquals("rendering", list.get(1).get("state"));
	}
}
