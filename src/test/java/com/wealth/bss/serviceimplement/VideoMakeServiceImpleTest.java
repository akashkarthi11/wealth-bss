package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthRenderDao;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao.Cast;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao.Channel;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao.Share;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao.Video;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfRenderCloudService;
import com.wealth.bss.serviceinterface.IfRenderService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// Made-up channels, videos and laptops only.
class VideoMakeServiceImpleTest {

	private static final String TALES = "aaaaaaaa-0000-0000-0000-000000000001";
	private static final String NOTES = "aaaaaaaa-0000-0000-0000-000000000002";
	private static final String PLAIN = "aaaaaaaa-0000-0000-0000-000000000003";
	private static final String IDEA = "bbbbbbbb-0000-0000-0000-000000000001";
	private static final String STUDIO = "cccccccc-0000-0000-0000-000000000001";
	private static final String HELPER = "cccccccc-0000-0000-0000-000000000002";
	private static final String CUT = "cccccccc-0000-0000-0000-000000000003";
	private static final String JOB = "dddddddd-0000-0000-0000-000000000001";
	private static final String ARUN = "eeeeeeee-0000-0000-0000-000000000001";
	private static final String MEENA = "eeeeeeee-0000-0000-0000-000000000002";
	private static final String RAVI = "eeeeeeee-0000-0000-0000-000000000003";
	private static final String ACCOUNT = "ffffffff-0000-0000-0000-000000000001";
	private static final String ACCOUNT_ROW = "cccccccc-0000-0000-0000-000000000004";

	private final IfWealthVideoMakeDao dao = mock(IfWealthVideoMakeDao.class);
	private final IfWealthRenderDao renderDao = mock(IfWealthRenderDao.class);
	private final IfRenderService renderService = mock(IfRenderService.class);
	private final IfRenderCloudService cloudService = mock(IfRenderCloudService.class);
	private final IfRequestContextService context = mock(IfRequestContextService.class);
	private VideoMakeServiceImple service;

	@BeforeEach
	void setUp() {
		RequestHeaderUtil.setUserId("user");
		when(dao.findChannels("user")).thenReturn(List.of(new Channel(TALES, "Mythic Tales", true, true), new Channel(NOTES, "Rupee Notes", true, false), new Channel(PLAIN, "Plain Talk", false, false)));
		when(renderDao.findLaptops("user")).thenReturn(List.of(laptop(STUDIO, "studio laptop", true, null), laptop(HELPER, "helper laptop", false, null), laptop(CUT, "old laptop", false, "2026-12-01T10:00")));
		service = new VideoMakeServiceImple(dao, renderDao, renderService, cloudService, context, Clock.fixed(Instant.parse("2027-01-01T10:00:00Z"), ZoneId.of("Asia/Kolkata")));
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static IfWealthRenderDao.Laptop laptop(String id, String name, boolean online, String cutAt) {
		return new IfWealthRenderDao.Laptop(id, name, "abcd", "2026-12-01T09:00", null, cutAt, online, null);
	}

	private static Video video(String channel, String makeAs, List<String> filmOn, String filmAt, boolean due, String joinIn, boolean mark, String upload, String jobStatus, long sound, String note) {
		return new Video(IDEA, channel, "Episode 01", "long", "2027-01-05", makeAs, filmOn, filmAt, due, joinIn, mark, upload, jobStatus.isEmpty() ? "" : JOB, jobStatus, jobStatus.isEmpty() ? 0 : 4, sound, 0, null, note, 0, List.of(), false, "", 0);
	}

	private static Video told(String makeAs, String title, String story, List<String> characters, boolean set, int fps) {
		return new Video(IDEA, TALES, title, "long", "2027-01-05", makeAs, List.of(), null, false, "maker", false, "", "", "", 0, 0, 0, null, "", fps, characters, set, story, 0);
	}

	private static Video lasting(String channel, String makeAs, int seconds) {
		return new Video(IDEA, channel, "Episode 01", "long", "2027-01-05", makeAs, List.of(), null, false, "maker", false, "", "", "", 0, 0, 0, null, "", 0, List.of(), false, "", seconds);
	}

	// Two characters of Mythic Tales and one of another channel.
	private void cast() {
		when(dao.findCast("user")).thenReturn(List.of(new Cast(ARUN, "Arun", TALES, true, 3), new Cast(MEENA, "Meena", TALES, false, 0), new Cast(RAVI, "Ravi", NOTES, true, 1)));
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> people(Map<String, Object> video) {
		return (List<Map<String, Object>>) video.get("characters");
	}

	private static Video plain() {
		return video(TALES, "", List.of(), null, false, "maker", false, "", "", 0, "");
	}

	private AiCallResultDto call(String name, Map<String, Object> data) {
		AiCallRequestDto request = new AiCallRequestDto();
		request.setCall(name);
		request.setData(new LinkedHashMap<>(data));
		return service.owner(request);
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> first(AiCallResultDto result) {
		return ((List<Map<String, Object>>) result.getData().get("videos")).get(0);
	}

	private Map<String, Object> viewOf(Video video) {
		when(dao.findVideos("user")).thenReturn(List.of(video));
		return first(call("make-view", Map.of()));
	}

	private Map<String, Object> choices(Object... more) {
		Map<String, Object> data = new LinkedHashMap<>(Map.of("ideaId", IDEA, "makeAs", "", "filmOn", List.of(), "filmAt", "", "joinIn", "maker", "aiMark", false));
		for (int n = 0; n < more.length; n += 2) {
			data.put((String) more[n], more[n + 1]);
		}
		return data;
	}

	@Test
	void onlyAUserWithTheVideoIdeasMenuMayCall() {
		doThrow(new KarthiException(BaseError.INVALID_REQUEST)).when(context).requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		assertThrows(KarthiException.class, () -> call("make-view", Map.of()));
		verify(dao, never()).findVideos(anyString());
	}

	@Test
	void theViewListsChannelsWorkingDevicesAndPlannedVideos() {
		when(dao.findVideos("user")).thenReturn(List.of(plain()));
		AiCallResultDto view = call("make-view", Map.of());
		assertTrue(view.isOk());
		assertEquals(3, ((List<?>) view.getData().get("channels")).size());
		// a cut laptop is not a device to pick
		assertEquals(List.of(Map.of("id", STUDIO, "name", "studio laptop", "online", true, "cloud", false, "starts", false, "card", ""),
				Map.of("id", HELPER, "name", "helper laptop", "online", false, "cloud", false, "starts", false, "card", "")), view.getData().get("devices"));
		assertEquals(Map.of("cartoon", List.of(2, 12, 24, 30, 60), "ai_video", List.of(2, 12, 24, 30, 60)), view.getData().get("rates"));
		assertEquals(Map.of("cartoon", 60, "ai_video", 24), view.getData().get("ratesUsual"));
		Map<String, Object> one = first(view);
		assertEquals("Mythic Tales", one.get("channel"));
		assertEquals(List.of("cartoon", "ai_video"), one.get("ways"));
		assertEquals("cartoon", one.get("makeAs"));
		assertEquals("waiting", one.get("state"));
		assertEquals(false, one.get("aiMark"));
		assertFalse(one.containsKey("job"));
		assertEquals(VideoMakeServiceImple.WATCH_MAX, view.getData().get("watchMax"));
	}

	@Test
	void theWayFollowsTheChannelWhenTheVideosOwnChoiceIsNotAllowedThere() {
		assertEquals("ai_video", viewOf(video(TALES, "ai_video", List.of(), null, false, "maker", false, "", "", 0, "")).get("makeAs"));
		// the channel no longer has AI video: the video falls back to the channel's way
		assertEquals("cartoon", viewOf(video(NOTES, "ai_video", List.of(), null, false, "maker", false, "", "", 0, "")).get("makeAs"));
		Map<String, Object> plainTalk = viewOf(video(PLAIN, "cartoon", List.of(), null, false, "maker", false, "", "", 0, ""));
		assertEquals("explainer", plainTalk.get("makeAs"));
		assertEquals(List.of(), plainTalk.get("ways"));
	}

	@Test
	void anAiVideoAlwaysCarriesTheAiMarkAndACartoonOnlyWhenTheOwnerSetIt() {
		Map<String, Object> ai = viewOf(video(TALES, "ai_video", List.of(), null, false, "maker", false, "", "", 0, ""));
		assertEquals(true, ai.get("aiMark"));
		assertEquals(true, ai.get("aiMarkFixed"));
		Map<String, Object> cartoon = viewOf(video(TALES, "cartoon", List.of(), null, false, "maker", true, "", "", 0, ""));
		assertEquals(true, cartoon.get("aiMark"));
		assertEquals(false, cartoon.get("aiMarkFixed"));
	}

	@Test
	void aTickedDeviceThatWasCutIsCountedAsGoneAndTheVideoWaits() {
		Map<String, Object> one = viewOf(video(TALES, "", List.of(HELPER, CUT), null, false, "maker", false, "", "open", 0, ""));
		assertEquals(List.of(HELPER), one.get("filmOn"));
		assertEquals(1, one.get("devicesGone"));
		assertEquals(true, one.get("deviceOff"));
		assertEquals("device_off", one.get("state"));
		Map<String, Object> on = viewOf(video(TALES, "", List.of(STUDIO, HELPER), null, false, "maker", false, "", "open", 0, ""));
		assertEquals(false, on.get("deviceOff"));
		assertEquals("filming", on.get("state"));
	}

	@Test
	void theStateFollowsTheJobThenTheUploadThenTheStartTime() {
		assertEquals("late", viewOf(video(TALES, "", List.of(), "2027-01-01T15:00", true, "app", false, "", "", 0, "")).get("state"));
		assertEquals("waiting", viewOf(video(TALES, "", List.of(), "2027-01-04T22:00", false, "app", false, "", "", 0, "")).get("state"));
		assertEquals("writing", viewOf(video(TALES, "", List.of(), "2027-01-01T15:00", true, "app", false, "claimed", "", 0, "")).get("state"));
		assertEquals("uploading", viewOf(video(TALES, "", List.of(), null, false, "app", false, "open", "", 0, "")).get("state"));
		assertEquals("starts", viewOf(video(TALES, "", List.of(), "2027-01-04T22:00", false, "app", false, "claimed", "open", 0, "")).get("state"));
		assertEquals("filming", viewOf(video(TALES, "", List.of(), "2027-01-01T15:00", true, "app", false, "claimed", "open", 0, "")).get("state"));
		assertEquals("joined", viewOf(video(TALES, "", List.of(), null, false, "app", false, "claimed", "joined", 5, "")).get("state"));
	}

	@Test
	void whenEveryPartIsHereTheStateSaysWhoJoinsAndWhatIsMissing() {
		when(dao.findShares(JOB)).thenReturn(List.of(new Share("studio laptop", "sent", 3), new Share("helper laptop", "sent", 1)));
		assertEquals("sound", viewOf(video(TALES, "", List.of(), null, false, "app", false, "", "open", 0, "")).get("state"));
		assertEquals("joining", viewOf(video(TALES, "", List.of(), null, false, "app", false, "", "open", 9, "")).get("state"));
		assertEquals("join_failed", viewOf(video(TALES, "", List.of(), null, false, "app", false, "", "open", 9, "could not")).get("state"));
		assertEquals("collecting", viewOf(video(TALES, "", List.of(), null, false, "maker", false, "", "open", 0, "")).get("state"));
	}

	@Test
	@SuppressWarnings("unchecked")
	void aFilmingVideoSaysWhichLaptopHoldsHowManyParts() {
		when(dao.findShares(JOB)).thenReturn(List.of(new Share("", "waiting", 1), new Share("helper laptop", "rendering", 1), new Share("studio laptop", "sent", 2)));
		Map<String, Object> job = (Map<String, Object>) viewOf(video(TALES, "", List.of(), null, false, "app", false, "", "open", 0, "")).get("job");
		assertEquals(4, job.get("parts"));
		assertEquals(2, job.get("sent"));
		assertEquals(1, job.get("filming"));
		assertEquals(2, ((List<?>) job.get("shares")).size());
		assertEquals(false, job.get("canWatch"));
	}

	@Test
	@SuppressWarnings("unchecked")
	void aJoinedVideoCanBeWatchedUnlessItIsTooLarge() {
		Video small = new Video(IDEA, TALES, "Episode 01", "long", "2027-01-05", "", List.of(), null, false, "app", false, "", JOB, "joined", 4, 5, 41_000_000, "2027-01-01T14:10", "", 0, List.of(), false, "", 0);
		assertEquals(true, ((Map<String, Object>) viewOf(small).get("job")).get("canWatch"));
		Video large = new Video(IDEA, TALES, "Episode 01", "long", "2027-01-05", "", List.of(), null, false, "app", false, "", JOB, "joined", 4, 5, VideoMakeServiceImple.WATCH_MAX + 1, "2027-01-01T14:10", "", 0, List.of(), false, "", 0);
		Map<String, Object> job = (Map<String, Object>) viewOf(large).get("job");
		assertEquals(false, job.get("canWatch"));
		assertEquals(4, job.get("sent"));
	}

	@Test
	void savingKeepsTheChoicesOfTheUsersOwnPlannedVideo() {
		when(dao.findVideo("user", IDEA)).thenReturn(plain());
		when(dao.saveChoices(anyString(), anyString(), anyString(), any(), any(), anyString(), anyBoolean())).thenReturn(true);
		AiCallResultDto saved = call("make-save", choices("makeAs", "ai_video", "filmOn", List.of(STUDIO.toUpperCase(), HELPER, STUDIO), "filmAt", "2027-01-04T22:00", "joinIn", "app", "aiMark", true));
		assertTrue(saved.isOk());
		assertEquals(VideoMakeServiceImple.NOTE_SAVED, saved.getNote());
		verify(dao).saveChoices("user", IDEA, "ai_video", List.of(STUDIO, HELPER), "2027-01-04T22:00", "app", true);
		call("make-save", choices());
		verify(dao).saveChoices("user", IDEA, "", List.of(), null, "maker", false);
		// an older screen sends no rate, no length and no characters: they stay as they are
		verify(dao, never()).saveFps(anyString(), anyString(), anyInt());
		verify(dao, never()).saveLength(anyString(), anyString(), anyInt());
		verify(dao, never()).saveCast(anyString(), anyString(), any(), anyBoolean());
	}

	@Test
	void aCharacterIsFoundByItsWholeNameInTheTitleOrTheStory() {
		cast();
		Map<String, Object> one = viewOf(told("", "Arun and the river", "Arun walks. ARUN runs; arun's boat. Meenakshi waits.", List.of(), false, 0));
		assertEquals("name", one.get("charactersBy"));
		// the character of another channel is not offered
		assertEquals(2, people(one).size());
		Map<String, Object> arun = people(one).get(0);
		assertEquals(true, arun.get("on"));
		assertEquals(true, arun.get("inTitle"));
		assertEquals(3, arun.get("inStory"));
		assertEquals(true, arun.get("built"));
		assertEquals(3, arun.get("aiRefs"));
		// "Meenakshi" is another name
		Map<String, Object> meena = people(one).get(1);
		assertEquals(false, meena.get("on"));
		assertEquals(0, meena.get("inStory"));
		assertEquals(0, VideoMakeServiceImple.count("", "anything"));
		assertEquals(0, VideoMakeServiceImple.count("Arun", null));
		assertEquals(1, VideoMakeServiceImple.count("a.b", "axb a.b"));
	}

	@Test
	void theOwnersTicksWinOverTheNames() {
		cast();
		Map<String, Object> one = viewOf(told("", "Arun and the river", "Arun walks.", List.of(MEENA), true, 0));
		assertEquals("you", one.get("charactersBy"));
		assertEquals(false, people(one).get(0).get("on"));
		assertEquals(true, people(one).get(0).get("inTitle"));
		assertEquals(true, people(one).get(1).get("on"));
	}

	@Test
	void savingCharactersKeepsOnlyThisChannelsOwnAndCanGoBackToNames() {
		cast();
		when(dao.findVideo("user", IDEA)).thenReturn(plain());
		when(dao.saveChoices(anyString(), anyString(), anyString(), any(), any(), anyString(), anyBoolean())).thenReturn(true);
		assertEquals(VideoMakeServiceImple.NOTE_CAST, call("make-save", choices("characters", List.of(ARUN, RAVI))).getNote());
		assertEquals(VideoMakeServiceImple.NOTE_CAST, call("make-save", choices("characters", List.of("x"))).getNote());
		verify(dao, never()).saveChoices(anyString(), anyString(), anyString(), any(), any(), anyString(), anyBoolean());
		assertTrue(call("make-save", choices("characters", List.of(MEENA.toUpperCase(), ARUN, MEENA))).isOk());
		verify(dao).saveCast("user", IDEA, List.of(MEENA, ARUN), true);
		assertTrue(call("make-save", choices("characters", List.of())).isOk());
		verify(dao).saveCast("user", IDEA, List.of(), true);
		assertTrue(call("make-save", choices("characters", List.of(ARUN), "charactersByName", true)).isOk());
		verify(dao).saveCast("user", IDEA, List.of(), false);
	}

	@Test
	void atMostTwelveCharactersAreTicked() {
		List<Cast> many = new java.util.ArrayList<>();
		List<String> ids = new java.util.ArrayList<>();
		for (int n = 10; n < 23; n++) {
			ids.add("eeeeeeee-0000-0000-0000-0000000000" + n);
			many.add(new Cast(ids.get(ids.size() - 1), "Person " + n, TALES, true, 1));
		}
		when(dao.findCast("user")).thenReturn(many);
		when(dao.findVideo("user", IDEA)).thenReturn(plain());
		assertEquals(VideoMakeServiceImple.NOTE_CAST_MAX, call("make-save", choices("characters", ids)).getNote());
		verify(dao, never()).saveChoices(anyString(), anyString(), anyString(), any(), any(), anyString(), anyBoolean());
	}

	@Test
	void picturesASecondFollowTheWayTheVideoIsMade() {
		assertEquals(60, viewOf(plain()).get("fps"));
		assertEquals(2, viewOf(told("", "Episode 01", "", List.of(), false, 2)).get("fps"));
		// an AI video allows the same rates; without one of its own it has its usual 24
		assertEquals(2, viewOf(told("ai_video", "Episode 01", "", List.of(), false, 2)).get("fps"));
		assertEquals(24, viewOf(told("ai_video", "Episode 01", "", List.of(), false, 0)).get("fps"));
		assertEquals(30, viewOf(told("ai_video", "Episode 01", "", List.of(), false, 30)).get("fps"));
		assertEquals(0, viewOf(video(PLAIN, "", List.of(), null, false, "maker", false, "", "", 0, "")).get("fps"));
	}

	@Test
	void aRateIsSavedOnlyWhenTheWayAllowsIt() {
		when(dao.findVideo("user", IDEA)).thenReturn(plain());
		when(dao.saveChoices(anyString(), anyString(), anyString(), any(), any(), anyString(), anyBoolean())).thenReturn(true);
		assertEquals(VideoMakeServiceImple.NOTE_RATE, call("make-save", choices("fps", 25)).getNote());
		assertEquals(VideoMakeServiceImple.NOTE_RATE, call("make-save", choices("fps", 25, "makeAs", "ai_video")).getNote());
		verify(dao, never()).saveChoices(anyString(), anyString(), anyString(), any(), any(), anyString(), anyBoolean());
		assertTrue(call("make-save", choices("fps", 12)).isOk());
		verify(dao).saveFps("user", IDEA, 12);
		assertTrue(call("make-save", choices("fps", 30, "makeAs", "ai_video")).isOk());
		verify(dao).saveFps("user", IDEA, 30);
		assertTrue(call("make-save", choices("fps", 2, "makeAs", "ai_video")).isOk());
		verify(dao).saveFps("user", IDEA, 2);
		// 0 = back to the usual rate
		assertTrue(call("make-save", choices("fps", 0)).isOk());
		verify(dao).saveFps("user", IDEA, 0);
		// a plain explainer video has no rate to choose
		when(dao.findVideo("user", IDEA)).thenReturn(video(PLAIN, "", List.of(), null, false, "maker", false, "", "", 0, ""));
		assertEquals(VideoMakeServiceImple.NOTE_RATE, call("make-save", choices("fps", 60)).getNote());
	}

	@Test
	void aLengthCountsWhileTheWayAllowsIt() {
		assertEquals(0, viewOf(plain()).get("lengthSeconds"));
		assertEquals(900, viewOf(lasting(TALES, "", 900)).get("lengthSeconds"));
		assertEquals(600, viewOf(lasting(TALES, "ai_video", 600)).get("lengthSeconds"));
		// an AI video is at most 10 minutes: a longer length set for a cartoon does not count for it
		assertEquals(0, viewOf(lasting(TALES, "ai_video", 900)).get("lengthSeconds"));
		assertEquals(0, viewOf(lasting(PLAIN, "", 900)).get("lengthSeconds"));
		AiCallResultDto view = call("make-view", Map.of());
		assertEquals(10, view.getData().get("lengthMin"));
		assertEquals(Map.of("cartoon", 3600, "ai_video", 600), view.getData().get("lengthMax"));
	}

	@Test
	void aLengthIsSavedOnlyWithinTheLimits() {
		when(dao.findVideo("user", IDEA)).thenReturn(plain());
		when(dao.saveChoices(anyString(), anyString(), anyString(), any(), any(), anyString(), anyBoolean())).thenReturn(true);
		assertEquals(VideoMakeServiceImple.NOTE_LENGTH, call("make-save", choices("lengthSeconds", 9)).getNote());
		assertEquals(VideoMakeServiceImple.NOTE_LENGTH, call("make-save", choices("lengthSeconds", -60)).getNote());
		assertEquals(VideoMakeServiceImple.NOTE_LENGTH, call("make-save", choices("lengthSeconds", 3601)).getNote());
		assertEquals(VideoMakeServiceImple.NOTE_LENGTH, call("make-save", choices("lengthSeconds", 601, "makeAs", "ai_video")).getNote());
		verify(dao, never()).saveChoices(anyString(), anyString(), anyString(), any(), any(), anyString(), anyBoolean());
		assertTrue(call("make-save", choices("lengthSeconds", 3600)).isOk());
		verify(dao).saveLength("user", IDEA, 3600);
		assertTrue(call("make-save", choices("lengthSeconds", 600, "makeAs", "ai_video")).isOk());
		verify(dao).saveLength("user", IDEA, 600);
		assertTrue(call("make-save", choices("lengthSeconds", 10)).isOk());
		verify(dao).saveLength("user", IDEA, 10);
		// 0 = back to as long as the story needs
		assertTrue(call("make-save", choices("lengthSeconds", 0)).isOk());
		verify(dao).saveLength("user", IDEA, 0);
		// text is not a length: it is left alone, as if it was not sent
		assertTrue(call("make-save", choices("lengthSeconds", "120")).isOk());
		verify(dao, never()).saveLength("user", IDEA, 120);
		// a plain explainer video has no length to choose
		when(dao.findVideo("user", IDEA)).thenReturn(video(PLAIN, "", List.of(), null, false, "maker", false, "", "", 0, ""));
		assertEquals(VideoMakeServiceImple.NOTE_LENGTH, call("make-save", choices("lengthSeconds", 60)).getNote());
	}

	@Test
	void anOnlineGraphicsAccountIsTickedByItsLaptopRow() {
		when(dao.findVideo("user", IDEA)).thenReturn(plain());
		when(dao.saveChoices(anyString(), anyString(), anyString(), any(), any(), anyString(), anyBoolean())).thenReturn(true);
		when(cloudService.devices("user")).thenReturn(List.of(new IfRenderCloudService.Device(ACCOUNT, "Kaggle · Me", false, true)));
		// the account could not get a row: nothing is saved
		assertEquals(VideoMakeServiceImple.NOTE_DEVICE, call("make-save", choices("filmOn", List.of(ACCOUNT))).getNote());
		verify(dao, never()).saveChoices(anyString(), anyString(), anyString(), any(), any(), anyString(), anyBoolean());
		when(cloudService.deviceFor("user", ACCOUNT)).thenReturn(ACCOUNT_ROW);
		assertTrue(call("make-save", choices("filmOn", List.of(STUDIO, ACCOUNT))).isOk());
		verify(dao).saveChoices("user", IDEA, "", List.of(STUDIO, ACCOUNT_ROW), null, "maker", false);
	}

	@Test
	void anAccountTheAppCanStartIsNotCountedAsOff() {
		// between sessions the account's laptop row is cut: it is still listed, once, as the account
		when(renderDao.findLaptops("user")).thenReturn(List.of(laptop(STUDIO, "studio laptop", false, null), laptop(ACCOUNT_ROW, "Kaggle · Me", false, "2026-12-30T10:00")));
		when(cloudService.devices("user")).thenReturn(List.of(new IfRenderCloudService.Device(ACCOUNT_ROW, "Kaggle · Me", false, true)));
		when(dao.findVideos("user")).thenReturn(List.of(video(TALES, "", List.of(ACCOUNT_ROW), null, false, "maker", false, "", "open", 0, "")));
		AiCallResultDto view = call("make-view", Map.of());
		assertEquals(List.of(Map.of("id", STUDIO, "name", "studio laptop", "online", false, "cloud", false, "starts", false, "card", ""),
				Map.of("id", ACCOUNT_ROW, "name", "Kaggle · Me", "online", false, "cloud", true, "starts", true, "card", "")), view.getData().get("devices"));
		assertEquals(List.of(ACCOUNT_ROW), first(view).get("filmOn"));
		assertEquals(0, first(view).get("devicesGone"));
		assertEquals(false, first(view).get("deviceOff"));
		assertEquals("filming", first(view).get("state"));
		// its week is used up: the video waits like one for a laptop that is off
		when(cloudService.devices("user")).thenReturn(List.of(new IfRenderCloudService.Device(ACCOUNT_ROW, "Kaggle · Me", false, false)));
		assertEquals("device_off", first(call("make-view", Map.of())).get("state"));
		// a running session's row is not cut: still one device, not two
		when(renderDao.findLaptops("user")).thenReturn(List.of(laptop(ACCOUNT_ROW, "Kaggle · Me", true, null)));
		when(cloudService.devices("user")).thenReturn(List.of(new IfRenderCloudService.Device(ACCOUNT_ROW, "Kaggle · Me", true, true)));
		assertEquals(1, ((List<?>) call("make-view", Map.of()).getData().get("devices")).size());
	}

	@Test
	void theGraphicsCardALaptopReportedIsShown() {
		assertEquals("Made-up RTX card", VideoMakeServiceImple.card("{\"os\":\"Windows\",\"gpu\":\"Made-up RTX card\"}"));
		assertEquals("", VideoMakeServiceImple.card("{\"os\":\"Windows\"}"));
		assertEquals("", VideoMakeServiceImple.card("not json"));
		assertEquals("", VideoMakeServiceImple.card(null));
		assertEquals(80, VideoMakeServiceImple.card("{\"gpu\":\"" + "x".repeat(200) + "\"}").length());
	}

	@Test
	void savingIsRefusedWithoutAChangeWhenAChoiceIsNotUsable() {
		when(dao.findVideo("user", IDEA)).thenReturn(video(NOTES, "", List.of(), null, false, "maker", false, "", "", 0, ""));
		assertEquals(VideoMakeServiceImple.NOTE_WHICH, call("make-save", choices("ideaId", "x")).getNote());
		assertEquals(VideoMakeServiceImple.NOTE_WAY, call("make-save", choices("makeAs", "ai_video")).getNote());
		assertEquals(VideoMakeServiceImple.NOTE_WAY, call("make-save", choices("makeAs", "film")).getNote());
		assertEquals(VideoMakeServiceImple.NOTE_DEVICE, call("make-save", choices("filmOn", List.of(CUT))).getNote());
		assertEquals(VideoMakeServiceImple.NOTE_DEVICE, call("make-save", choices("filmOn", List.of("dddddddd-0000-0000-0000-000000000009"))).getNote());
		assertEquals(VideoMakeServiceImple.NOTE_TIME, call("make-save", choices("filmAt", "tomorrow")).getNote());
		assertEquals(VideoMakeServiceImple.NOTE_TIME, call("make-save", choices("filmAt", "2029-01-04T22:00")).getNote());
		assertEquals(VideoMakeServiceImple.NOTE_JOIN, call("make-save", choices("joinIn", "cloud")).getNote());
		assertFalse(call("make-save", choices("joinIn", "")).isOk());
		verify(dao, never()).saveChoices(anyString(), anyString(), anyString(), any(), any(), anyString(), anyBoolean());
	}

	@Test
	void aVideoOfAnotherUserOrNoLongerPlannedIsNotChanged() {
		assertEquals(VideoMakeServiceImple.NOTE_GONE, call("make-save", choices()).getNote());
		verify(dao, never()).saveChoices(anyString(), anyString(), anyString(), any(), any(), anyString(), anyBoolean());
		when(dao.findVideo("user", IDEA)).thenReturn(plain());
		// it stopped being planned between the read and the write
		AiCallResultDto late = call("make-save", choices());
		assertFalse(late.isOk());
		assertEquals(VideoMakeServiceImple.NOTE_GONE, late.getNote());
	}

	@Test
	void theChannelSwitchIsKeptOnlyForTheUsersOwnChannel() {
		assertEquals(VideoMakeServiceImple.NOTE_CHANNEL, call("make-channel", Map.of("channelId", "x", "aiVideo", true)).getNote());
		assertEquals(VideoMakeServiceImple.NOTE_CHANNEL, call("make-channel", Map.of("channelId", TALES, "aiVideo", true)).getNote());
		when(dao.saveAiVideo("user", TALES, true)).thenReturn(true);
		when(dao.saveAiVideo("user", TALES, false)).thenReturn(true);
		assertEquals(VideoMakeServiceImple.NOTE_AI_ON, call("make-channel", Map.of("channelId", TALES, "aiVideo", true)).getNote());
		// anything but a plain true switches it off
		assertEquals(VideoMakeServiceImple.NOTE_AI_OFF, call("make-channel", Map.of("channelId", TALES, "aiVideo", "true")).getNote());
	}

	@Test
	void aPieceOfTheJoinedVideoGoesToItsOwnerUnlessItIsTooLarge() throws IOException {
		when(renderService.videoPiece("user", JOB, 0)).thenReturn(null);
		assertEquals(VideoMakeServiceImple.NOTE_NO_VIDEO, call("make-video", Map.of("jobId", JOB, "offset", 0)).getNote());
		Map<String, Object> piece = new LinkedHashMap<>(Map.of("bytes", "YWJj", "size", 3L));
		when(renderService.videoPiece("user", JOB, 0)).thenReturn(piece);
		assertEquals("YWJj", call("make-video", Map.of("jobId", JOB, "offset", 0)).getData().get("bytes"));
		when(renderService.videoPiece("user", JOB, 0)).thenReturn(new LinkedHashMap<>(Map.of("bytes", "YWJj", "size", VideoMakeServiceImple.WATCH_MAX + 1)));
		assertEquals(VideoMakeServiceImple.NOTE_LARGE, call("make-video", Map.of("jobId", JOB, "offset", 0)).getNote());
		when(renderService.videoPiece("user", JOB, 0)).thenThrow(new IOException("disk"));
		assertEquals(VideoMakeServiceImple.NOTE_NO_VIDEO, call("make-video", Map.of("jobId", JOB, "offset", 0)).getNote());
	}

	@Test
	void theViewStillComesWhenTidyingFails() throws IOException {
		doThrow(new IOException("disk")).when(renderService).tidy("user", "");
		when(dao.findVideos("user")).thenReturn(List.of(plain()));
		assertTrue(call("make-view", Map.of()).isOk());
	}

	@Test
	void theMakerLaptopIsToldTheChoicesWithDeviceNames() {
		when(dao.findVideos("user")).thenReturn(List.of(video(TALES, "ai_video", List.of(HELPER, CUT), "2027-01-04T22:00", false, "app", false, "", "", 0, "")));
		Map<String, Object> told = service.forMaker("user").get(IDEA);
		assertEquals("ai_video", told.get("makeAs"));
		assertEquals(List.of("helper laptop"), told.get("filmOn"));
		assertEquals(true, told.get("filmOnChosen"));
		assertEquals("2027-01-04T22:00", told.get("startFilming"));
		assertEquals("app", told.get("joinIn"));
		assertEquals(true, told.get("aiMark"));
		when(dao.findVideos("user")).thenReturn(List.of(plain()));
		Map<String, Object> free = service.forMaker("user").get(IDEA);
		assertEquals(List.of(), free.get("filmOn"));
		assertEquals(false, free.get("filmOnChosen"));
		assertNull(free.get("startFilming"));
		// an AI video takes a character from its reference images, a cartoon from its 3D model
		assertEquals(24, told.get("fps"));
		assertEquals("reference_images", told.get("characterFrom"));
		assertEquals(60, free.get("fps"));
		assertEquals(0, free.get("lengthSeconds"));
		when(dao.findVideos("user")).thenReturn(List.of(lasting(TALES, "", 120)));
		assertEquals(120, service.forMaker("user").get(IDEA).get("lengthSeconds"));
		assertEquals("model", free.get("characterFrom"));
		assertEquals(List.of(), free.get("characters"));
		cast();
		when(dao.findVideos("user")).thenReturn(List.of(told("", "Arun and the river", "Meena waits.", List.of(), false, 12)));
		Map<String, Object> named = service.forMaker("user").get(IDEA);
		assertEquals(List.of("Arun", "Meena"), named.get("characters"));
		assertEquals(12, named.get("fps"));
		when(dao.findVideos("user")).thenReturn(List.of(video(PLAIN, "", List.of(), null, false, "maker", false, "", "", 0, "")));
		assertFalse(service.forMaker("user").get(IDEA).containsKey("fps"));
		assertFalse(service.forMaker("user").get(IDEA).containsKey("lengthSeconds"));
		assertTrue(service.aiVideo("user", TALES));
		assertFalse(service.aiVideo("user", NOTES));
		assertFalse(service.aiVideo("other", TALES));
	}

	@Test
	void anUnknownCallIsRefused() {
		AiCallResultDto result = call("make-else", Map.of());
		assertFalse(result.isOk());
		assertEquals(VideoMakeServiceImple.NOTE_UNKNOWN, result.getNote());
	}

	@Test
	void anAiVideoNeedsNoSoundAndShowsShotsThatWaitForTheOwner() {
		assertEquals("joining", VideoMakeServiceImple.aiState("sound", "", 0, true));
		assertEquals("joining", VideoMakeServiceImple.aiState("collecting", "", 0, true));
		assertEquals("join_failed", VideoMakeServiceImple.aiState("sound", "The clips could not be joined.", 0, true));
		assertEquals("shot_failed", VideoMakeServiceImple.aiState("filming", "", 2, true));
		assertEquals("shot_failed", VideoMakeServiceImple.aiState("device_off", "", 1, true));
		// while a laptop still makes a shot, it is simply being made
		assertEquals("filming", VideoMakeServiceImple.aiState("filming", "", 2, false));
		assertEquals("joined", VideoMakeServiceImple.aiState("joined", "", 0, true));
	}
}
