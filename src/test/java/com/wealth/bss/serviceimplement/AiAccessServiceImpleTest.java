package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.startsWith;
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
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthAiKeyDao;
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.common.model.dao.IfWealthVideoIdeaDao;
import com.wealth.bss.common.utils.security.LoginRateLimiter;
import com.wealth.bss.serviceinterface.IfAiUploadService;
import com.wealth.bss.serviceinterface.IfChannelReportService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.bss.serviceinterface.IfVideoGuideService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.model.dto.videoideas.AiKeyDto;
import com.wealth.common.model.dto.videoideas.AiKeysDto;
import com.wealth.common.model.dto.videoideas.ChannelReportDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoGuideDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaSourceDto;

class AiAccessServiceImpleTest {

	private static final String FIRST = "11111111-1111-1111-1111-111111111111";
	private static final String SECOND = "22222222-2222-2222-2222-222222222222";
	private static final String PAUSED = "33333333-3333-3333-3333-333333333333";
	private static final String OTHER = "99999999-9999-9999-9999-999999999999";
	private static final String KEY_ID = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
	private static final String USER = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";
	private static final String IDEA = "cccccccc-cccc-cccc-cccc-cccccccccccc";
	// A made-up key of the right shape; nothing here is real.
	private static final String SHOWN = "wk_" + "A".repeat(43);
	// 10:00 in India on 28 Dec 2026; the day began at 18:30 UTC the evening before.
	private static final Instant NOW = Instant.parse("2026-12-28T04:30:00Z");
	private static final Instant TODAY_START = Instant.parse("2026-12-27T18:30:00Z");

	private IfWealthAiKeyDao dao;
	private IfWealthVideoChannelDao channelDao;
	private IfWealthVideoIdeaDao ideaDao;
	private IfVideoGuideService guides;
	private IfChannelReportService reports;
	private IfAiUploadService uploads;
	private IfRequestContextService context;
	private LoginRateLimiter rateLimiter;
	private AiAccessServiceImple service;

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthAiKeyDao.class);
		channelDao = mock(IfWealthVideoChannelDao.class);
		ideaDao = mock(IfWealthVideoIdeaDao.class);
		guides = mock(IfVideoGuideService.class);
		reports = mock(IfChannelReportService.class);
		uploads = mock(IfAiUploadService.class);
		context = mock(IfRequestContextService.class);
		when(context.roleHasMenu("admin", "video-ideas")).thenReturn(true);
		rateLimiter = mock(LoginRateLimiter.class);
		when(rateLimiter.attempt(anyString(), anyLong(), anyLong())).thenReturn(true);
		when(channelDao.findByUser(any())).thenReturn(List.of(channel(FIRST, "Rupee Basics", true), channel(SECOND, "Second", true), channel(PAUSED, "Resting", false)));
		when(dao.findByUser(any(), any())).thenReturn(new ArrayList<>());
		when(uploads.help()).thenReturn(List.of(Map.of("call", "claim", "does", "Takes an idea.", "send", "ideaId", "returns", "claim")));
		service = with(uploads);
	}

	private AiAccessServiceImple with(IfAiUploadService given) {
		return new AiAccessServiceImple(dao, channelDao, ideaDao, guides, reports, given, context, rateLimiter, Clock.fixed(NOW, ZoneId.of("Asia/Kolkata")));
	}

	private static VideoChannelDto channel(String id, String title, boolean active) {
		VideoChannelDto channel = new VideoChannelDto();
		channel.setId(id);
		channel.setTitle(title);
		channel.setActive(active);
		channel.setLanguages(List.of("ta", "en"));
		channel.setLongTime("17:00");
		channel.setShortTime("18:00");
		channel.setDescriptionLine("Computer voice. For education only.");
		return channel;
	}

	private static AiKeyDto stored(String id, String name, boolean cut, String... channelIds) {
		AiKeyDto key = new AiKeyDto();
		key.setId(id);
		key.setName(name);
		key.setCut(cut);
		key.setChannelIds(List.of(channelIds));
		return key;
	}

	private static AiKeyDto wanted(String name, String... channelIds) {
		AiKeyDto key = new AiKeyDto();
		key.setName(name);
		key.setChannelIds(List.of(channelIds));
		return key;
	}

	private static AiKeyDto withId(String id) {
		AiKeyDto key = new AiKeyDto();
		key.setId(id);
		return key;
	}

	// The key in the database: for every channel, or only for those named.
	private void known(boolean allChannels, String... channelIds) {
		when(dao.findByHash(SmsServiceImple.hashOf(SHOWN))).thenReturn(new IfWealthAiKeyDao.Key(KEY_ID, USER, "Claude on the laptop", allChannels, List.of(channelIds), false, true, "admin"));
	}

	private static AiCallRequestDto ask(String call, String channelId) {
		AiCallRequestDto request = new AiCallRequestDto();
		request.setKey(SHOWN);
		request.setCall(call);
		request.setIp("203.0.113.7");
		request.setChannelId(channelId);
		return request;
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> list(AiCallResultDto result, String name) {
		return (List<Map<String, Object>>) result.getData().get(name);
	}

	@Test
	void theKeysAreForAdminsOnly() {
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireMenu("video-ideas");
		assertThrows(KarthiException.class, () -> service.view());
		assertThrows(KarthiException.class, () -> service.create(wanted("Claude")));
		assertThrows(KarthiException.class, () -> service.revoke(withId(KEY_ID)));
		assertThrows(KarthiException.class, () -> service.remove(withId(KEY_ID)));
		assertThrows(KarthiException.class, () -> service.calls(null));
		verifyNoInteractions(dao);
	}

	@Test
	void aNewKeyIsShownOnceAndOnlyItsHashIsStored() {
		AiKeysDto made = service.create(wanted("  Claude on   the laptop ", FIRST));
		String key = made.getNewKey();
		assertTrue(key.matches("^wk_[A-Za-z0-9_-]{43}$"));
		ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
		ArgumentCaptor<String> hint = ArgumentCaptor.forClass(String.class);
		verify(dao).insert(any(), eq("Claude on the laptop"), hash.capture(), hint.capture(), eq(List.of(FIRST)));
		assertEquals(SmsServiceImple.hashOf(key), hash.getValue());
		assertFalse(hash.getValue().contains(key.substring(3)));
		assertEquals(key.substring(key.length() - 4), hint.getValue());
		assertNull(made.getNote());
		// Afterwards the key is never sent again.
		assertNull(service.view().getNewKey());
		assertNull(service.calls(null).getNewKey());
		assertNotEquals(key, service.create(wanted("Another")).getNewKey());
	}

	@Test
	void aKeyForEveryChannelStoresNoChannelList() {
		service.create(wanted("All of them"));
		verify(dao).insert(any(), eq("All of them"), anyString(), anyString(), eq(List.of()));
	}

	@Test
	void aKeyIsMadeOnlyForTheUsersOwnChannelsEachOnce() {
		assertThrows(KarthiException.class, () -> service.create(wanted("Claude", FIRST, OTHER)));
		assertThrows(KarthiException.class, () -> service.create(wanted("Claude", "not-an-id")));
		assertThrows(KarthiException.class, () -> service.create(null));
		verify(dao, never()).insert(any(), any(), any(), any(), any());
		service.create(wanted("Claude", SECOND, FIRST, SECOND));
		verify(dao).insert(any(), eq("Claude"), anyString(), anyString(), eq(List.of(SECOND, FIRST)));
	}

	@Test
	void aKeyNeedsANameOfItsOwn() {
		when(dao.findByUser(any(), any())).thenReturn(List.of(stored("k1", "Claude", false), stored("k2", "Old one", true)));
		assertEquals(AiAccessServiceImple.NOTE_NAME, service.create(wanted("  ")).getNote());
		assertEquals(AiAccessServiceImple.NOTE_NAME, service.create(wanted(null)).getNote());
		assertEquals(AiAccessServiceImple.NOTE_NAME, service.create(wanted("x".repeat(41))).getNote());
		AiKeysDto taken = service.create(wanted("claude"));
		assertEquals(AiAccessServiceImple.NOTE_NAME_TAKEN, taken.getNote());
		assertNull(taken.getNewKey());
		verify(dao, never()).insert(any(), any(), any(), any(), any());
		// The name of a key that was cut is free again.
		assertTrue(service.create(wanted("old one")).getNewKey().startsWith("wk_"));
		assertTrue(service.create(wanted("x".repeat(40))).getNewKey().startsWith("wk_"));
	}

	@Test
	void atMostTenKeysWorkAtOnce() {
		List<AiKeyDto> ten = new ArrayList<>();
		for (int i = 0; i < 10; i++) {
			ten.add(stored("k" + i, "Key " + i, false));
		}
		ten.add(stored("cut", "Cut key", true));
		when(dao.findByUser(any(), any())).thenReturn(ten);
		AiKeysDto refused = service.create(wanted("One more"));
		assertEquals(AiAccessServiceImple.NOTE_TOO_MANY_KEYS, refused.getNote());
		assertNull(refused.getNewKey());
		verify(dao, never()).insert(any(), any(), any(), any(), any());
		ten.remove(0);
		assertTrue(service.create(wanted("One more")).getNewKey().startsWith("wk_"));
	}

	@Test
	void theListNamesEachKeysChannelsAndCountsFromTheStartOfTheIndianDay() {
		when(dao.findByUser(any(), any())).thenReturn(List.of(stored("k1", "Claude", false, SECOND, OTHER), stored("k2", "Every channel", false)));
		AiKeysDto view = service.view();
		assertEquals(List.of("Second"), view.getKeys().get(0).getChannelNames());
		assertEquals(List.of(SECOND, OTHER), view.getKeys().get(0).getChannelIds());
		assertTrue(view.getKeys().get(1).getChannelNames().isEmpty());
		assertTrue(view.getCalls().isEmpty());
		verify(dao).findByUser(any(), eq(TODAY_START));
	}

	@Test
	void aKeyIsCutOnce() {
		when(dao.revoke(any(), eq(KEY_ID))).thenReturn(true, false);
		assertEquals(AiAccessServiceImple.NOTE_CUT, service.revoke(withId(KEY_ID)).getNote());
		assertEquals(AiAccessServiceImple.NOTE_ALREADY_CUT, service.revoke(withId(KEY_ID)).getNote());
		assertThrows(KarthiException.class, () -> service.revoke(withId("k1")));
		assertThrows(KarthiException.class, () -> service.revoke(null));
		verify(dao, times(2)).revoke(any(), any());
	}

	@Test
	void aKeyIsRemovedOnce() {
		when(dao.remove(any(), eq(KEY_ID))).thenReturn(true, false);
		assertEquals(AiAccessServiceImple.NOTE_REMOVED, service.remove(withId(KEY_ID)).getNote());
		assertEquals(AiAccessServiceImple.NOTE_ALREADY_REMOVED, service.remove(withId(KEY_ID)).getNote());
		assertThrows(KarthiException.class, () -> service.remove(withId("k1")));
		assertThrows(KarthiException.class, () -> service.remove(null));
		verify(dao, times(2)).remove(any(), any());
		verify(dao, never()).revoke(any(), any());
	}

	@Test
	void theCallsAreListedForEveryKeyOrForOne() {
		service.calls(null);
		service.calls(withId(" "));
		verify(dao, times(2)).findCalls(any(), isNull());
		service.calls(withId(KEY_ID));
		verify(dao).findCalls(any(), eq(KEY_ID));
		assertThrows(KarthiException.class, () -> service.calls(withId("'; drop")));
	}

	@Test
	void aKeyOfTheWrongShapeNeverReachesTheDatabase() {
		for (String shown : new String[] { null, "", "wk_short", "sk_" + "A".repeat(43), "wk_" + "A".repeat(44), "wk_" + "A".repeat(42) + "!" }) {
			AiCallRequestDto request = ask("start", null);
			request.setKey(shown);
			AiCallResultDto result = service.call(request);
			assertFalse(result.isOk());
			assertEquals("key_invalid", result.getCode());
			assertEquals(AiAccessServiceImple.NOTE_KEY_INVALID, result.getNote());
			assertTrue(result.getData().isEmpty());
		}
		assertEquals("key_invalid", service.call(null).getCode());
		verifyNoInteractions(dao, channelDao, uploads);
		verify(rateLimiter, times(6)).attempt("aikeybad:203.0.113.7", 20, 3600);
	}

	@Test
	void anUnknownOrCutKeyOrOneOfAUserWhoIsNoLongerAnActiveAdminIsRefused() {
		assertEquals("key_invalid", service.call(ask("start", null)).getCode());
		for (IfWealthAiKeyDao.Key dead : List.of(new IfWealthAiKeyDao.Key(KEY_ID, USER, "k", true, List.of(), true, true, "admin"), new IfWealthAiKeyDao.Key(KEY_ID, USER, "k", true, List.of(), false, false, "admin"),
				new IfWealthAiKeyDao.Key(KEY_ID, USER, "k", true, List.of(), false, true, "user"))) {
			when(dao.findByHash(SmsServiceImple.hashOf(SHOWN))).thenReturn(dead);
			assertEquals("key_invalid", service.call(ask("start", null)).getCode());
		}
		verify(dao, never()).insertCall(any(), any(), any(), any(), anyBoolean(), any());
		verify(dao, never()).touch(any());
		verifyNoInteractions(channelDao, uploads);
		verify(rateLimiter, times(4)).attempt(startsWith("aikeybad:"), eq(20L), eq(3600L));
	}

	@Test
	void tooManyWrongKeysFromOneAddressAreToldToWait() {
		when(rateLimiter.attempt(startsWith("aikeybad:"), anyLong(), anyLong())).thenReturn(false);
		AiCallResultDto result = service.call(ask("start", null));
		assertEquals("too_many", result.getCode());
		assertEquals(AiAccessServiceImple.NOTE_TOO_MANY_WRONG, result.getNote());
		// A good key from the same address still works.
		known(true);
		assertTrue(service.call(ask("start", null)).isOk());
	}

	@Test
	void aKeyThatCallsTooOftenIsStoppedAndNotLogged() {
		known(true);
		when(rateLimiter.attempt("aikey:" + KEY_ID, 600, 3600)).thenReturn(false);
		AiCallResultDto result = service.call(ask("ideas", FIRST));
		assertEquals("too_many", result.getCode());
		assertEquals(AiAccessServiceImple.NOTE_TOO_MANY_CALLS, result.getNote());
		verify(dao, never()).insertCall(any(), any(), any(), any(), anyBoolean(), any());
		verifyNoInteractions(ideaDao, channelDao, uploads);
	}

	@Test
	void aChannelThatIsNotTheUsersOrNotTheKeysIsRefused() {
		known(false, SECOND);
		for (String channelId : new String[] { OTHER, FIRST, "not-an-id" }) {
			AiCallResultDto result = service.call(ask("ideas", channelId));
			assertEquals("channel_refused", result.getCode());
			assertEquals(AiAccessServiceImple.NOTE_NOT_KEYS_CHANNEL, result.getNote());
		}
		// A refusal is logged without the channel, so nothing is learned about channels of others.
		verify(dao, times(3)).insertCall(KEY_ID, null, null, "ideas", false, AiAccessServiceImple.NOTE_NOT_KEYS_CHANNEL);
		assertTrue(service.call(ask("ideas", SECOND)).isOk());
		verifyNoInteractions(uploads);
	}

	@Test
	void aPausedChannelIsNotWorkedOn() {
		known(true);
		for (String call : new String[] { "ideas", "guides", "lesson", "claim" }) {
			AiCallResultDto result = service.call(ask(call, PAUSED));
			assertEquals("channel_refused", result.getCode());
			assertEquals(AiAccessServiceImple.NOTE_PAUSED, result.getNote());
		}
		verify(dao, times(4)).insertCall(eq(KEY_ID), eq(PAUSED), isNull(), anyString(), eq(false), eq(AiAccessServiceImple.NOTE_PAUSED));
		verifyNoInteractions(ideaDao, guides, uploads);
	}

	@Test
	void startSaysWhoTheKeyIsAndListsItsChannelsAndEveryCall() {
		known(false, FIRST, PAUSED);
		AiCallResultDto result = service.call(ask(" Start ", null));
		assertTrue(result.isOk());
		assertEquals("ok", result.getCode());
		assertEquals("start", result.getCall());
		assertEquals("Claude on the laptop", result.getData().get("key"));
		List<Map<String, Object>> channels = list(result, "channels");
		assertEquals(List.of(FIRST, PAUSED), channels.stream().map(one -> one.get("id")).toList());
		assertEquals(false, channels.get(0).get("paused"));
		assertEquals(true, channels.get(1).get("paused"));
		assertEquals("none", channels.get(0).get("youtubeSignin"));
		assertEquals(List.of("ta", "en"), channels.get(0).get("languages"));
		assertEquals(List.of("start", "channels", "guides", "ideas", "report", "lesson", "claim"), list(result, "calls").stream().map(one -> one.get("call")).toList());
		assertFalse(((List<?>) result.getData().get("order")).isEmpty());
		assertFalse(((List<?>) result.getData().get("rules")).isEmpty());
		verify(dao).insertCall(KEY_ID, null, null, "start", true, "Started");
		verify(dao).touch(KEY_ID);
		// Asking twice gives the same list, not a longer one.
		assertEquals(7, list(service.call(ask("start", null)), "calls").size());
	}

	@Test
	void channelsListsOnlyWhatTheKeyMayUse() {
		known(false, SECOND);
		AiCallResultDto result = service.call(ask("channels", null));
		assertEquals(List.of(SECOND), list(result, "channels").stream().map(one -> one.get("id")).toList());
		assertEquals("1 channels", result.getNote());
	}

	@Test
	void theCallsAboutAChannelNeedOne() {
		known(true);
		for (String call : new String[] { "guides", "ideas", "report", "lesson" }) {
			AiCallResultDto result = service.call(ask(call, " "));
			assertEquals("refused", result.getCode());
			assertEquals(AiAccessServiceImple.NOTE_NEED_CHANNEL, result.getNote());
		}
		verifyNoInteractions(ideaDao, guides, reports);
	}

	@Test
	void guidesGivesTheTextsInUseOrOneOfThem() {
		known(true);
		List<VideoGuideDto> every = new ArrayList<>();
		for (String kind : VideoGuideServiceImple.KINDS) {
			VideoGuideDto guide = new VideoGuideDto();
			guide.setKind(kind);
			guide.setVersion(3);
			guide.setBody("the " + kind + " text");
			guide.setSavedBy("Karthi");
			guide.setCreatedAt("2026-12-27T21:15");
			every.add(guide);
		}
		when(guides.current(USER, FIRST)).thenReturn(every);
		AiCallResultDto all = service.call(ask("guides", FIRST));
		assertEquals(5, list(all, "guides").size());
		assertEquals(Map.of("kind", "seo", "version", 3, "changedAt", "2026-12-27T21:15", "savedBy", "Karthi", "text", "the seo text"), list(all, "guides").get(1));
		assertEquals(FIRST, all.getData().get("channelId"));
		AiCallRequestDto one = ask("guides", FIRST);
		one.setKind("lessons");
		assertEquals(List.of("lessons"), list(service.call(one), "guides").stream().map(guide -> guide.get("kind")).toList());
		one.setKind("money");
		AiCallResultDto refused = service.call(one);
		assertEquals("refused", refused.getCode());
		assertEquals(AiAccessServiceImple.NOTE_KIND, refused.getNote());
		// The log says what was read, never the text.
		verify(dao).insertCall(KEY_ID, FIRST, null, "guides", true, "Read the guides");
		verify(dao).insertCall(KEY_ID, FIRST, null, "guides", true, "Read the lessons guide");
	}

	private static VideoIdeaDto idea(String id, String title, String status, String format, String plannedOn, String publishAt) {
		VideoIdeaDto idea = new VideoIdeaDto();
		idea.setId(id);
		idea.setTitle(title);
		idea.setStatus(status);
		idea.setFormat(format);
		idea.setPlannedOn(plannedOn);
		idea.setPublishAt(publishAt);
		idea.setFoundOn("2026-12-20");
		return idea;
	}

	@Test
	void ideasGivesWhatIsApprovedWithItsPublicTimeAndWhatWasMade() {
		known(true);
		VideoIdeaDto own = idea("i1", "What is a SIP", "approved", "long", "2026-12-29", "2026-12-29T12:45:00Z");
		VideoIdeaSourceDto source = new VideoIdeaSourceDto();
		source.setTitle("A headline");
		source.setUrl("https://example.com/a");
		own.setSources(List.of(source));
		own.setAngle("Explain with 500 rupees a month");
		when(ideaDao.findIdeas(eq(FIRST), eq(LocalDate.of(2026, 10, 29)), anyInt())).thenReturn(List.of(idea("i0", "Still to decide", "proposed", "long", null, null), own,
				idea("i2", "PPF in 50 seconds", "approved", "short", "2026-12-30", null), idea("i3", "No day yet", "approved", "long", null, null),
				idea("i4", "EPF explained", "uploaded", "long", "2026-12-22", null), idea("i5", "Old video", "uploaded", "long", "2026-09-01", null),
				idea("i6", "Built", "built", "short", null, null), idea("i7", "Refused", "rejected", "long", null, null)));
		AiCallResultDto result = service.call(ask("ideas", FIRST));
		List<Map<String, Object>> toMake = list(result, "toMake");
		assertEquals(List.of("i1", "i2", "i3"), toMake.stream().map(one -> one.get("id")).toList());
		// The idea's own public time, as India time and as UTC.
		assertEquals("2026-12-29T18:15", toMake.get(0).get("publicAtIndia"));
		assertEquals("2026-12-29T12:45:00Z", toMake.get(0).get("publicAtUtc"));
		assertEquals("Explain with 500 rupees a month", toMake.get(0).get("angle"));
		assertEquals("https://example.com/a", ((List<Map<String, Object>>) toMake.get(0).get("sources")).get(0).get("url"));
		// No time of its own: the channel's time for a short video on the planned day.
		assertEquals("2026-12-30T18:00", toMake.get(1).get("publicAtIndia"));
		assertEquals("2026-12-30T12:30:00Z", toMake.get(1).get("publicAtUtc"));
		assertNull(toMake.get(2).get("publicAtIndia"));
		assertEquals(List.of("EPF explained", "Built"), list(result, "made").stream().map(one -> one.get("title")).toList());
		assertEquals("3 ideas to make", result.getNote());
	}

	@Test
	void reportGivesTheChannelsNumbers() {
		known(true);
		ChannelReportDto youtube = new ChannelReportDto();
		youtube.setSource("youtube");
		youtube.setViews(1234);
		when(reports.reports(FIRST)).thenReturn(List.of(youtube));
		AiCallResultDto result = service.call(ask("report", FIRST));
		assertEquals("youtube", list(result, "reports").get(0).get("source"));
		assertEquals(1234, ((Number) list(result, "reports").get(0).get("views")).intValue());
	}

	@Test
	void aLessonIsAddedUnderTheKeysNameAtMostTenADay() {
		known(true);
		when(guides.addLesson(USER, FIRST, "Claude on the laptop", "Question titles work")).thenReturn(new IfVideoGuideService.Lesson(5, null));
		AiCallRequestDto request = ask("lesson", FIRST);
		request.setText("Question titles work");
		AiCallResultDto saved = service.call(request);
		assertTrue(saved.isOk());
		assertEquals(5, saved.getData().get("version"));
		verify(dao).countCalls(KEY_ID, "lesson", TODAY_START);
		verify(dao).insertCall(KEY_ID, FIRST, null, "lesson", true, "Lesson saved as version 5");

		when(guides.addLesson(any(), any(), any(), eq("x"))).thenReturn(new IfVideoGuideService.Lesson(null, VideoGuideServiceImple.NOTE_LESSONS_FULL));
		request.setText("x");
		AiCallResultDto full = service.call(request);
		assertEquals("refused", full.getCode());
		assertEquals(VideoGuideServiceImple.NOTE_LESSONS_FULL, full.getNote());

		when(dao.countCalls(KEY_ID, "lesson", TODAY_START)).thenReturn(10);
		AiCallResultDto capped = service.call(request);
		assertEquals("refused", capped.getCode());
		assertEquals(AiAccessServiceImple.NOTE_LESSON_CAP, capped.getNote());
		verify(guides, times(2)).addLesson(any(), any(), any(), any());
	}

	@Test
	void anUploadCallGoesToTheUploadPartWithTheCheckedCallerAndChannel() {
		known(false, FIRST);
		when(uploads.handles("claim")).thenReturn(true);
		AiCallResultDto claimed = new AiCallResultDto();
		claimed.setOk(true);
		claimed.setNote("Claimed");
		claimed.getData().put("claimId", "c1");
		AiCallRequestDto request = ask("claim", FIRST);
		request.setIdeaId(IDEA);
		when(uploads.handle(any(), eq(request))).thenReturn(claimed);
		AiCallResultDto result = service.call(request);
		assertTrue(result.isOk());
		assertEquals("ok", result.getCode());
		assertEquals("claim", result.getCall());
		assertEquals("c1", result.getData().get("claimId"));
		ArgumentCaptor<IfAiUploadService.Caller> caller = ArgumentCaptor.forClass(IfAiUploadService.Caller.class);
		verify(uploads).handle(caller.capture(), eq(request));
		assertEquals(KEY_ID, caller.getValue().keyId());
		assertEquals("Claude on the laptop", caller.getValue().keyName());
		assertEquals(USER, caller.getValue().userId());
		assertEquals(FIRST, caller.getValue().channel().getId());
		verify(dao).insertCall(KEY_ID, FIRST, IDEA, "claim", true, "Claimed");
	}

	@Test
	void anUploadRefusalIsARefusalWhateverCodeItCarries() {
		known(true);
		when(uploads.handles("finish")).thenReturn(true);
		AiCallResultDto no = new AiCallResultDto();
		no.setNote("This idea is not approved.");
		for (String code : new String[] { null, " ", "ok" }) {
			no.setCode(code);
			when(uploads.handle(any(), any())).thenReturn(no);
			AiCallResultDto result = service.call(ask("finish", FIRST));
			assertFalse(result.isOk());
			assertEquals("refused", result.getCode());
			assertEquals("This idea is not approved.", result.getNote());
		}
		when(uploads.handle(any(), any())).thenReturn(null);
		assertEquals(AiAccessServiceImple.NOTE_FAILED, service.call(ask("finish", FIRST)).getNote());
		when(uploads.handle(any(), any())).thenThrow(new IllegalStateException("made-up failure"));
		AiCallResultDto failed = service.call(ask("finish", FIRST));
		assertEquals("refused", failed.getCode());
		assertEquals(AiAccessServiceImple.NOTE_FAILED, failed.getNote());
		verify(dao, times(5)).insertCall(eq(KEY_ID), eq(FIRST), isNull(), eq("finish"), eq(false), anyString());
	}

	@Test
	void aCallNobodyKnowsIsRefusedAndLogged() {
		known(true);
		AiCallResultDto result = service.call(ask("delete-everything", null));
		assertEquals("unknown_call", result.getCode());
		assertEquals(AiAccessServiceImple.NOTE_UNKNOWN_CALL, result.getNote());
		verify(dao).insertCall(KEY_ID, null, null, "delete-everything", false, AiAccessServiceImple.NOTE_UNKNOWN_CALL);
		// A name that is not a call name at all is logged as unknown, never as it was sent.
		for (String name : new String[] { null, "", "a".repeat(41), "start; drop", "../start" }) {
			assertEquals("unknown_call", service.call(ask(name, null)).getCode());
		}
		verify(dao, times(5)).insertCall(KEY_ID, null, null, "unknown", false, AiAccessServiceImple.NOTE_UNKNOWN_CALL);
		verify(uploads, never()).handle(any(), any());
	}

	@Test
	void withoutTheUploadPartTheOwnCallsStillWork() {
		known(true);
		AiAccessServiceImple alone = with(null);
		assertEquals(6, list(alone.call(ask("start", null)), "calls").size());
		assertEquals("unknown_call", alone.call(ask("claim", FIRST)).getCode());
	}

	@Test
	void aLogThatCannotBeWrittenNeverBreaksTheCall() {
		known(true);
		doThrow(new IllegalStateException("made-up database failure")).when(dao).insertCall(any(), any(), any(), any(), anyBoolean(), any());
		assertTrue(service.call(ask("start", null)).isOk());
	}

	@Test
	void theLogKeepsAWellFormedIdeaIdAShortNoteAndNinetyDays() {
		known(true);
		when(uploads.handles("claim")).thenReturn(true);
		AiCallResultDto no = new AiCallResultDto();
		no.setNote("n".repeat(400) + "\nsecond line");
		when(uploads.handle(any(), any())).thenReturn(no);
		AiCallRequestDto request = ask("claim", FIRST);
		request.setIdeaId("not-an-id");
		service.call(request);
		ArgumentCaptor<String> note = ArgumentCaptor.forClass(String.class);
		verify(dao).insertCall(eq(KEY_ID), eq(FIRST), isNull(), eq("claim"), eq(false), note.capture());
		assertEquals(300, note.getValue().length());
		// The old lines are cleared at most once a day.
		service.call(request);
		verify(dao, times(1)).deleteCallsBefore(Instant.parse("2026-09-29T04:30:00Z"));
	}

	@Test
	void aFailureInsideACallIsARefusalNotAnErrorPage() {
		known(true);
		when(ideaDao.findIdeas(any(), any(), anyInt())).thenThrow(new IllegalStateException("made-up database failure"));
		AiCallResultDto result = service.call(ask("ideas", FIRST));
		assertEquals("refused", result.getCode());
		assertEquals(AiAccessServiceImple.NOTE_FAILED, result.getNote());
		verify(dao).insertCall(KEY_ID, FIRST, null, "ideas", false, AiAccessServiceImple.NOTE_FAILED);
	}

	@Test
	void anIdeaToMakeCarriesTheOwnersChoicesAndAChannelSaysWhetherItMakesAiVideos() {
		known(true);
		com.wealth.bss.serviceinterface.IfVideoMakeService making = mock(com.wealth.bss.serviceinterface.IfVideoMakeService.class);
		when(making.forMaker(any())).thenReturn(Map.of("i1", Map.of("makeAs", "ai_video", "filmOn", List.of("helper laptop"), "filmOnChosen", true, "joinIn", "app", "aiMark", true)));
		when(making.aiVideo(any(), eq(FIRST))).thenReturn(true);
		service.setMaking(making);
		when(ideaDao.findIdeas(eq(FIRST), any(), anyInt())).thenReturn(List.of(idea("i1", "What is a SIP", "approved", "long", "2026-12-29", null), idea("i2", "PPF in 50 seconds", "approved", "short", "2026-12-30", null)));
		List<Map<String, Object>> toMake = list(service.call(ask("ideas", FIRST)), "toMake");
		assertEquals("ai_video", toMake.get(0).get("makeAs"));
		assertEquals(List.of("helper laptop"), toMake.get(0).get("filmOn"));
		assertEquals("app", toMake.get(0).get("joinIn"));
		assertEquals(true, toMake.get(0).get("aiMark"));
		assertEquals("What is a SIP", toMake.get(0).get("title"));
		// an idea with no choices kept is given as before
		assertFalse(toMake.get(1).containsKey("makeAs"));
		List<Map<String, Object>> channels = list(service.call(ask("channels", null)), "channels");
		assertEquals(true, channels.stream().filter(one -> FIRST.equals(one.get("id"))).findFirst().orElseThrow().get("aiVideo"));
	}
}
