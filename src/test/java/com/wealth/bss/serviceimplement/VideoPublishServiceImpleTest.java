package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.springframework.ai.chat.client.ChatClient;

import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.YoutubeClient;
import com.wealth.bss.serviceinterface.IfAiUploadService;
import com.wealth.bss.serviceinterface.IfRenderService;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;

class VideoPublishServiceImpleTest {

	private static final String USER = "user";
	private static final String IDEA = "99999999-2222-3333-4444-555555555555";
	private static final String CHANNEL = "11111111-2222-3333-4444-555555555555";
	private static final String JOB = "cccccccc-2222-3333-4444-555555555555";
	private static final String ADDRESS = "https://upload.example/1";

	@TempDir
	Path dir;
	private final IfWealthVideoShotDao dao = mock(IfWealthVideoShotDao.class);
	private final IfWealthVideoMakeDao makeDao = mock(IfWealthVideoMakeDao.class);
	private final IfWealthVideoChannelDao channels = mock(IfWealthVideoChannelDao.class);
	private final IfRenderService render = mock(IfRenderService.class);
	private final YoutubeClient youtube = mock(YoutubeClient.class);
	private final IfAiUploadService uploads = mock(IfAiUploadService.class);
	private final ChatClient chat = mock(ChatClient.class, Mockito.RETURNS_DEEP_STUBS);
	private final List<String> calls = new CopyOnWriteArrayList<>();
	private final Map<String, AiCallResultDto> answers = new LinkedHashMap<>();
	private VideoPublishServiceImple service;
	private Path file;

	private static AiCallResultDto done(boolean ok, String note, Map<String, Object> data) {
		AiCallResultDto result = new AiCallResultDto();
		result.setOk(ok);
		result.setNote(note);
		result.setData(new LinkedHashMap<>(data));
		return result;
	}

	@BeforeEach
	void setUp() throws Exception {
		file = Files.write(dir.resolve("video.mp4"), new byte[100]);
		when(dao.findIdea(USER, IDEA)).thenReturn(new IfWealthVideoShotDao.Idea(IDEA, CHANNEL, "Arun finds the river", "A story.", "long", "ai_video", 0, 0, false, List.of(), false, "ta", "[]", "", "C"));
		VideoChannelDto channel = new VideoChannelDto();
		channel.setId(CHANNEL);
		channel.setTitle("Made-up channel");
		channel.setActive(true);
		channel.setLanguages(List.of("ta", "en"));
		when(channels.findByUser(USER)).thenReturn(List.of(channel));
		when(makeDao.findVideo(USER, IDEA)).thenReturn(new IfWealthVideoMakeDao.Video(IDEA, CHANNEL, "Arun finds the river", "long", null, "ai_video", List.of(), null, false, "app", true, "", JOB, "joined", 2, 0, 100,
				null, "", 24, List.of(), false, "", 0));
		when(render.videoFile(USER, JOB)).thenReturn(file);
		answers.put("claim", done(true, "", Map.of()));
		answers.put("seo-check", done(true, "", Map.of("pass", true)));
		answers.put("open-upload", done(true, "The upload is open.", Map.of("uploadAddress", ADDRESS, "publicAtIndia", "2 Jan 2027, 18:00")));
		answers.put("finish", done(true, "", Map.of("link", "https://youtu.be/abcdefghijk", "publicAtIndia", "2 Jan 2027, 18:00")));
		answers.put("release", done(true, "", Map.of()));
		when(uploads.handle(any(), any())).thenAnswer(call -> {
			AiCallRequestDto request = call.getArgument(1);
			IfAiUploadService.Caller caller = call.getArgument(0);
			assertNull(caller.keyId());
			assertEquals(VideoPublishServiceImple.BY, caller.keyName());
			assertEquals(IDEA, request.getIdeaId());
			calls.add(request.getCall());
			return answers.get(request.getCall());
		});
		service = new VideoPublishServiceImple(dao, makeDao, channels, render, youtube, uploads, chat);
		service.pauseMillis = 1;
	}

	private AiCallResultDto call(String name, Map<String, Object> data) {
		Map<String, Object> all = new LinkedHashMap<>(data);
		all.put("ideaId", IDEA);
		return service.owner(USER, name, all);
	}

	private Map<String, Object> ended() throws InterruptedException {
		for (int n = 0; n < 200 && service.sending(IDEA); n++) {
			Thread.sleep(25);
		}
		assertFalse(service.sending(IDEA));
		return call("publish-state", Map.of()).getData();
	}

	@Test
	void theFileGoesUpByTheUploadRulesAndIsFinishedWithoutThumbnailOrCaptions() throws Exception {
		when(youtube.send(ADDRESS, new byte[0], 0, 100)).thenReturn(new YoutubeClient.Sent(YoutubeClient.Session.State.WAITING, 40, null));
		when(youtube.send(anyString(), any(byte[].class), Mockito.eq(40L), anyLong())).thenReturn(new YoutubeClient.Sent(YoutubeClient.Session.State.DONE, 100, "abcdefghijk"));
		AiCallResultDto started = call("publish-start", Map.of("title", "T", "description", "D", "tags", List.of("a")));
		assertTrue(started.isOk(), started.getNote());
		Map<String, Object> end = ended();
		assertEquals(true, end.get("ok"));
		assertEquals("https://youtu.be/abcdefghijk", end.get("link"));
		assertEquals(List.of("claim", "seo-check", "open-upload", "finish"), calls);
		// only what YouTube does not hold yet is sent
		verify(youtube).send(ADDRESS, new byte[60], 40, 100);
		verify(dao).saveUploadNote(IDEA, VideoPublishServiceImple.NOTE_SENDING + "40%");
	}

	@Test
	void textsThatFailTheCheckAreShownAndNothingIsOpened() {
		answers.put("seo-check", done(true, "The SEO check found 1 point(s) to repair.", Map.of("pass", false, "failed", List.of("Give 8 to 13 tags; there are 1."))));
		AiCallResultDto refused = call("publish-start", Map.of("title", "T"));
		assertFalse(refused.isOk());
		assertEquals(List.of("Give 8 to 13 tags; there are 1."), refused.getData().get("failed"));
		assertEquals(List.of("claim", "seo-check"), calls);
		assertFalse(service.sending(IDEA));
	}

	@Test
	void anUploadOpenedBeforeCarriesOnWithoutANewCheck() throws Exception {
		when(dao.findUpload(IDEA)).thenReturn(new IfWealthVideoShotDao.Upload("open", "", "", ""));
		when(youtube.send(anyString(), any(byte[].class), anyLong(), anyLong())).thenReturn(new YoutubeClient.Sent(YoutubeClient.Session.State.DONE, 100, "abcdefghijk"));
		assertTrue(call("publish-start", Map.of()).isOk());
		ended();
		assertEquals(List.of("claim", "open-upload", "finish"), calls);
	}

	@Test
	void aPieceThatFailsIsAskedAboutAndSentAgainAndAfterTooManyFailuresTheUploadStopsWithAWord() throws Exception {
		when(youtube.send(ADDRESS, new byte[0], 0, 100)).thenReturn(new YoutubeClient.Sent(YoutubeClient.Session.State.WAITING, 0, null));
		when(youtube.send(ADDRESS, new byte[100], 0, 100)).thenThrow(new ExternalApiException(ExternalApiException.Code.REMOTE_ERROR, 503, "down"))
				.thenReturn(new YoutubeClient.Sent(YoutubeClient.Session.State.DONE, 100, "abcdefghijk"));
		assertTrue(call("publish-start", Map.of("title", "T")).isOk());
		assertEquals(true, ended().get("ok"));

		calls.clear();
		when(youtube.send(ADDRESS, new byte[100], 0, 100)).thenThrow(new ExternalApiException(ExternalApiException.Code.REMOTE_ERROR, 503, "down"));
		assertTrue(call("publish-start", Map.of("title", "T")).isOk());
		Map<String, Object> end = ended();
		assertEquals(false, end.get("ok"));
		assertTrue(String.valueOf(end.get("note")).startsWith(VideoPublishServiceImple.NOTE_STOPPED));
		assertFalse(calls.contains("finish"));
	}

	@Test
	void anUploadYoutubeClosedSaysSo() throws Exception {
		when(youtube.send(anyString(), any(byte[].class), anyLong(), anyLong())).thenReturn(new YoutubeClient.Sent(YoutubeClient.Session.State.GONE, 0, null));
		assertTrue(call("publish-start", Map.of("title", "T")).isOk());
		assertEquals(VideoPublishServiceImple.NOTE_CLOSED, ended().get("note"));
	}

	@Test
	void withoutAJoinedVideoInTheAppNothingIsClaimed() {
		when(render.videoFile(USER, JOB)).thenReturn(null);
		assertEquals(VideoPublishServiceImple.NOTE_NO_VIDEO, call("publish-start", Map.of("title", "T")).getNote());
		assertTrue(calls.isEmpty());
	}

	@Test
	void aRefusedClaimIsToldInItsOwnWords() {
		answers.put("claim", done(false, "Another AI key holds this idea.", Map.of()));
		assertEquals("Another AI key holds this idea.", call("publish-start", Map.of("title", "T")).getNote());
		verify(youtube, never()).send(anyString(), any(), anyLong(), anyLong());
	}

	@Test
	void aPausedChannelOrAForeignVideoIsNotReached() {
		assertEquals(VideoPublishServiceImple.NOTE_GONE, service.owner(USER, "publish-start", Map.of("ideaId", "11111111-2222-3333-4444-555555555555")).getNote());
		when(channels.findByUser(USER)).thenReturn(List.of());
		assertEquals(VideoPublishServiceImple.NOTE_NO_CHANNEL, call("publish-start", Map.of("title", "T")).getNote());
	}

	@Test
	void theAiWritesTheTextsForEveryLanguageOfTheChannel() {
		when(chat.prompt().system(anyString()).user(anyString()).call().content()).thenReturn("```json\n{\"title\":\" Arun and the river \",\"description\":\"Arun goes to the river.\\n#a #b #c\","
				+ "\"tags\":[\"arun\",\"river, story\",\"arun\",\"\"],\"thumbnailText\":\"The river waits\",\"texts\":{\"en\":{\"title\":\"Arun\",\"description\":\"d\"},\"hi\":{\"title\":\"x\",\"description\":\"y\"}}}\n```");
		AiCallResultDto written = call("publish-text", Map.of());
		assertTrue(written.isOk());
		assertEquals("Arun and the river", written.getData().get("title"));
		assertEquals(List.of("arun", "river  story"), written.getData().get("tags"));
		assertEquals(Map.of("en", Map.of("title", "Arun", "description", "d")), written.getData().get("texts"));
		String prompt = VideoPublishServiceImple.prompt(dao.findIdea(USER, IDEA), channels.findByUser(USER).get(0));
		assertTrue(prompt.contains("Write in Tamil"));
		assertTrue(prompt.contains("language codes: en."));

		when(chat.prompt().system(anyString()).user(anyString()).call().content()).thenReturn("sorry");
		assertEquals(VideoPublishServiceImple.NOTE_AI_FAILED, call("publish-text", Map.of()).getNote());
	}

	@Test
	void givingUpIsRefusedWhileTheFileIsBeingSentAndElseReleasesTheClaim() {
		assertTrue(call("publish-stop", Map.of()).isOk());
		assertEquals(List.of("release"), calls);
		answers.put("release", done(false, "YouTube already has the file.", Map.of()));
		assertEquals("YouTube already has the file.", call("publish-stop", Map.of()).getNote());
	}
}
