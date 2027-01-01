package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.common.model.dao.IfWealthVideoIdeaDao;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao;
import com.wealth.bss.common.model.dao.IfWealthVideoUploadDao;
import com.wealth.bss.common.model.dao.IfWealthVideoUploadDao.Upload;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.YoutubeClient;
import com.wealth.bss.config.YoutubeClient.Session;
import com.wealth.bss.serviceinterface.IfAiUploadService.Caller;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaDto;

// Every id, key, token and address here is made up; YouTube and the database are mocks.
class AiUploadServiceImpleTest {

	private static final String CHANNEL = "11111111-1111-1111-1111-111111111111";
	private static final String IDEA = "22222222-2222-2222-2222-222222222222";
	private static final String UPLOAD = "33333333-3333-3333-3333-333333333333";
	private static final String KEY = "44444444-4444-4444-4444-444444444444";
	private static final String OTHER_KEY = "55555555-5555-5555-5555-555555555555";
	private static final String USER = "66666666-6666-6666-6666-666666666666";
	private static final String YT_CHANNEL = "UCmadeupchannel000000000";
	private static final String VIDEO = "abcDEF_123-";
	private static final String TOKEN = "made-up-token";
	private static final String ADDRESS = "https://www.googleapis.com/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status&upload_id=made-up";
	private static final String LINE = "Computer voice. For education only, not financial advice.";
	// Monday 28 December 2026, 10:00 in India.
	private static final Instant NOW = Instant.parse("2026-12-28T04:30:00Z");
	private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
	// Tuesday 29 December 2026, 17:00 in India: the idea's own day at the channel's time for a long video.
	private static final Instant OWN_SLOT = Instant.parse("2026-12-29T11:30:00Z");
	private static final String TITLE = "PF Withdrawal Tamil 2026: புதிய விதிகள் | 3 படிகள்";
	private static final String DESCRIPTION = "PF withdrawal 2026: மூன்று படிகளில் பணம் எடுப்பது எப்படி.\n\nஉதாரணம்: ₹50,000.\n\n#PF #EPF #Tamil";
	private static final List<String> TAGS = List.of("pf withdrawal", "pf withdrawal tamil", "epf", "epf claim", "pf online", "pf rules 2026", "pf advance", "uan");

	private IfWealthVideoUploadDao uploads;
	private IfWealthVideoIdeaDao ideas;
	private IfWealthVideoChannelDao channels;
	private YoutubeClient youtube;
	private AiUploadServiceImple service;
	private final SettingsCipher cipher = new SettingsCipher(Base64.getEncoder().encodeToString("0123456789abcdef".getBytes(StandardCharsets.UTF_8)));

	@BeforeEach
	void setUp() {
		uploads = mock(IfWealthVideoUploadDao.class);
		ideas = mock(IfWealthVideoIdeaDao.class);
		channels = mock(IfWealthVideoChannelDao.class);
		youtube = mock(YoutubeClient.class);
		service = new AiUploadServiceImple(uploads, ideas, channels, cipher, youtube, Clock.fixed(NOW, INDIA));
		when(ideas.findIdea(IDEA)).thenReturn(idea("approved", "long", "2026-12-29"));
		when(uploads.findTakenDays(anyString(), anyString(), any())).thenReturn(List.of());
		when(uploads.findStale(anyString(), any())).thenReturn(List.of());
		when(channels.findSignin(USER, CHANNEL)).thenReturn(cipher.encrypt("{\"clientId\":\"made-up-id\",\"clientSecret\":\"made-up-secret\",\"refreshToken\":\"made-up-refresh\"}"));
		when(youtube.access("made-up-id", "made-up-secret", "made-up-refresh")).thenReturn(new YoutubeClient.Access(TOKEN, "made-up-scope"));
	}

	private static VideoChannelDto channel() {
		VideoChannelDto channel = new VideoChannelDto();
		channel.setId(CHANNEL);
		channel.setTitle("Made-up channel");
		channel.setYoutubeChannelId(YT_CHANNEL);
		channel.setLanguages(new ArrayList<>(List.of("ta", "en")));
		channel.setLongDays(new ArrayList<>(List.of(2, 5)));
		channel.setShortDays(new ArrayList<>(List.of(3, 6)));
		channel.setLongTime("17:00");
		channel.setShortTime("18:00");
		channel.setDescriptionLine(LINE);
		channel.setActive(true);
		channel.setYoutubeSignin("ok");
		channel.setYoutubeRights(new ArrayList<>(List.of("upload", "manage")));
		return channel;
	}

	private static Caller caller() {
		return new Caller(KEY, "Claude on the laptop", USER, channel());
	}

	private static VideoIdeaDto idea(String status, String format, String plannedOn) {
		VideoIdeaDto idea = new VideoIdeaDto();
		idea.setId(IDEA);
		idea.setChannelId(CHANNEL);
		idea.setTitle("pf withdrawal tamil 2026");
		idea.setAngle("Three steps");
		idea.setFormat(format);
		idea.setStatus(status);
		idea.setPlannedOn(plannedOn);
		return idea;
	}

	private Upload upload(String state, String keyId, String session, int sessions, String videoId, Instant publishAt) {
		boolean checked = !"claimed".equals(state);
		return new Upload(UPLOAD, CHANNEL, IDEA, keyId, "Claude on the laptop", "ta", "long", state, checked ? TITLE : null, checked ? DESCRIPTION : null, "[\"pf withdrawal\",\"epf\"]",
				"{\"en\":{\"title\":\"PF Withdrawal 2026\",\"description\":\"How to take out PF.\"}}", "PF பணம் 3 படிகள்", checked ? Boolean.TRUE : null, publishAt, session == null ? null : cipher.encrypt(session),
				sessions, videoId, null, NOW);
	}

	private Upload upload(String state) {
		return upload(state, KEY, "open".equals(state) ? ADDRESS : null, "open".equals(state) ? 1 : 0, "uploaded".equals(state) || "done".equals(state) ? VIDEO : null, OWN_SLOT);
	}

	private static AiCallRequestDto request(String call, Map<String, Object> data) {
		AiCallRequestDto request = new AiCallRequestDto();
		request.setCall(call);
		request.setChannelId(CHANNEL);
		request.setIdeaId(IDEA);
		request.setData(new LinkedHashMap<>(data));
		return request;
	}

	private AiCallResultDto run(String call, Map<String, Object> data) {
		return service.handle(caller(), request(call, data));
	}

	private AiCallResultDto run(String call) {
		return run(call, Map.of());
	}

	private static void refused(String note, AiCallResultDto result) {
		assertFalse(result.isOk());
		assertEquals("refused", result.getCode());
		assertEquals(note, result.getNote());
		assertTrue(result.getData().isEmpty());
	}

	private static Map<String, Object> texts() {
		Map<String, Object> texts = new LinkedHashMap<>();
		texts.put("title", TITLE);
		texts.put("description", DESCRIPTION);
		texts.put("tags", TAGS);
		texts.put("thumbnailText", "PF பணம் 3 படிகள்");
		texts.put("texts", Map.of("en", Map.of("title", "PF Withdrawal 2026: New Rules in 3 Steps", "description", "PF withdrawal 2026 in three steps.\n\nExample: ₹50,000.\n\n#PF #EPF #Withdrawal")));
		return texts;
	}

	private static YoutubeClient.OwnVideo onYoutube(String channelId, String title, String privacy, Instant publishAt) {
		return new YoutubeClient.OwnVideo(VIDEO, channelId, title, privacy, publishAt, "uploaded");
	}

	// ---- the calls it answers ----

	@Test
	void itAnswersItsSixCallsAndDescribesEachOne() {
		for (String call : List.of("claim", "seo-check", "open-upload", "finish", "after-public", "release")) {
			assertTrue(service.handles(call));
		}
		assertFalse(service.handles("ideas"));
		assertFalse(service.handles(null));
		List<Map<String, String>> help = service.help();
		assertEquals(6, help.size());
		for (Map<String, String> one : help) {
			assertEquals(List.of("call", "does", "send", "returns"), new ArrayList<>(one.keySet()));
			assertTrue(service.handles(one.get("call")));
		}
	}

	@Test
	void aCallWithoutAChannelOrAnIdeaIsRefusedBeforeAnythingIsRead() {
		refused(AiUploadServiceImple.NOTE_NO_CHANNEL, service.handle(new Caller(KEY, "k", USER, null), request("claim", Map.of())));
		AiCallRequestDto noIdea = request("claim", Map.of());
		noIdea.setIdeaId("not-an-id");
		refused(AiUploadServiceImple.NOTE_NO_IDEA, service.handle(caller(), noIdea));
		noIdea.setIdeaId(null);
		refused(AiUploadServiceImple.NOTE_NO_IDEA, service.handle(caller(), noIdea));
		verifyNoInteractions(uploads, ideas, channels, youtube);
	}

	@Test
	void aFailureInsideIsARefusalNotAnException() {
		when(uploads.findLive(IDEA)).thenThrow(new IllegalStateException("made-up database failure"));
		refused(AiUploadServiceImple.NOTE_NOT_NOW, run("release"));
		refused("This call is not one of the upload calls.", run("ideas"));
	}

	// ---- claim ----

	@Test
	void anApprovedIdeaIsClaimedForItsOwnDayAtTheChannelsTime() {
		when(uploads.claim(CHANNEL, IDEA, KEY, "Claude on the laptop", "ta", OWN_SLOT)).thenReturn(UPLOAD);
		when(uploads.findLive(IDEA)).thenReturn(null, upload("claimed"));

		AiCallResultDto result = run("claim");

		assertTrue(result.isOk());
		assertEquals("ok", result.getCode());
		assertEquals(UPLOAD, result.getData().get("uploadId"));
		assertEquals("claimed", result.getData().get("state"));
		assertEquals("ta", result.getData().get("language"));
		assertEquals(List.of("ta", "en"), result.getData().get("languages"));
		assertEquals("2026-12-29T11:30:00Z", result.getData().get("publicAt"));
		assertEquals("2026-12-29 17:00", result.getData().get("publicAtIndia"));
		assertEquals(LINE, result.getData().get("descriptionLine"));
		assertEquals("pf withdrawal tamil 2026", result.getData().get("title"));
		verify(uploads).findTakenDays(CHANNEL, IDEA, LocalDate.of(2026, 12, 28));
		verifyNoInteractions(youtube);
	}

	@Test
	void aChannelWithoutAWorkingSigninOrTheUploadRightCannotClaim() {
		VideoChannelDto ended = channel();
		ended.setYoutubeSignin("ended");
		refused(AiUploadServiceImple.NOTE_NO_SIGNIN, service.handle(new Caller(KEY, "k", USER, ended), request("claim", Map.of())));
		VideoChannelDto none = channel();
		none.setYoutubeSignin(null);
		refused(AiUploadServiceImple.NOTE_NO_SIGNIN, service.handle(new Caller(KEY, "k", USER, none), request("claim", Map.of())));
		VideoChannelDto noRight = channel();
		noRight.setYoutubeRights(new ArrayList<>(List.of("manage")));
		refused(AiUploadServiceImple.NOTE_NO_SIGNIN, service.handle(new Caller(KEY, "k", USER, noRight), request("claim", Map.of())));
		verify(uploads, never()).claim(any(), any(), any(), any(), any(), any());
	}

	@Test
	void onlyAnApprovedIdeaOfThatChannelCanBeClaimed() {
		when(ideas.findIdea(IDEA)).thenReturn(null);
		refused(AiUploadServiceImple.NOTE_NOT_THIS_CHANNEL, run("claim"));

		VideoIdeaDto elsewhere = idea("approved", "long", "2026-12-29");
		elsewhere.setChannelId("99999999-9999-9999-9999-999999999999");
		when(ideas.findIdea(IDEA)).thenReturn(elsewhere);
		refused(AiUploadServiceImple.NOTE_NOT_THIS_CHANNEL, run("claim"));

		for (String status : List.of("proposed", "rejected", "expired", "uploaded")) {
			when(ideas.findIdea(IDEA)).thenReturn(idea(status, "long", "2026-12-29"));
			refused("Only an approved idea can be made; this one is " + status + ".", run("claim"));
		}
		verify(uploads, never()).claim(any(), any(), any(), any(), any(), any());
	}

	@Test
	void anIdeaAnotherKeyHoldsIsRefusedAndTheOwnClaimComesBackAsItIs() {
		when(uploads.findLive(IDEA)).thenReturn(upload("checked", OTHER_KEY, null, 0, null, OWN_SLOT));
		refused(AiUploadServiceImple.NOTE_OTHER_KEY, run("claim"));

		when(uploads.findLive(IDEA)).thenReturn(upload("checked"));
		AiCallResultDto own = run("claim");
		assertTrue(own.isOk());
		assertEquals("checked", own.getData().get("state"));
		verify(uploads).touch(UPLOAD);

		when(uploads.findLive(IDEA)).thenReturn(upload("uploaded"));
		AiCallResultDto held = run("claim");
		assertTrue(held.isOk());
		assertEquals(AiUploadServiceImple.NOTE_ON_YOUTUBE, held.getNote());
		assertEquals(VIDEO, held.getData().get("videoId"));
		verify(uploads, never()).claim(any(), any(), any(), any(), any(), any());
	}

	@Test
	void aChannelMakesAtMostTwoVideosAtATimeAndARaceIsLost() {
		when(uploads.countUnfinished(CHANNEL)).thenReturn(2);
		refused(AiUploadServiceImple.NOTE_TOO_MANY, run("claim"));
		verify(uploads, never()).claim(any(), any(), any(), any(), any(), any());

		when(uploads.countUnfinished(CHANNEL)).thenReturn(1);
		when(uploads.claim(any(), any(), any(), any(), any(), any())).thenReturn(null);
		refused(AiUploadServiceImple.NOTE_JUST_TAKEN, run("claim"));
	}

	@Test
	void aDayThatIsTakenPastOrTooNearMovesToTheNextFreeUploadDay() {
		when(uploads.claim(any(), any(), any(), any(), any(), any())).thenReturn(UPLOAD);
		when(uploads.findLive(IDEA)).thenReturn(null, upload("claimed"), null, upload("claimed"), null, upload("claimed"), null, upload("claimed"));

		// The idea's own day is today: 17:00 is less than 12 hours away, so Tuesday 29 December.
		when(ideas.findIdea(IDEA)).thenReturn(idea("approved", "long", "2026-12-28"));
		run("claim");
		// No day planned: the same next upload day.
		when(ideas.findIdea(IDEA)).thenReturn(idea("approved", "long", null));
		run("claim");
		verify(uploads, org.mockito.Mockito.times(2)).claim(CHANNEL, IDEA, KEY, "Claude on the laptop", "ta", OWN_SLOT);

		// The own day holds another video: the next long day, Friday 1 January 2027.
		when(ideas.findIdea(IDEA)).thenReturn(idea("approved", "long", "2026-12-29"));
		when(uploads.findTakenDays(anyString(), anyString(), any())).thenReturn(List.of(LocalDate.of(2026, 12, 29)));
		run("claim");
		verify(uploads).claim(CHANNEL, IDEA, KEY, "Claude on the laptop", "ta", Instant.parse("2027-01-01T11:30:00Z"));

		// A short goes out on the channel's short days at its short time: Wednesday 30 December, 18:00.
		when(ideas.findIdea(IDEA)).thenReturn(idea("approved", "short", "2026-12-20"));
		when(uploads.findTakenDays(anyString(), anyString(), any())).thenReturn(List.of());
		run("claim");
		verify(uploads).claim(CHANNEL, IDEA, KEY, "Claude on the laptop", "ta", Instant.parse("2026-12-30T12:30:00Z"));
	}

	@Test
	void whenEveryUploadDayIsTakenNothingIsClaimed() {
		List<LocalDate> all = new ArrayList<>();
		for (int i = 0; i <= 120; i++) {
			all.add(LocalDate.of(2026, 12, 28).plusDays(i));
		}
		when(uploads.findTakenDays(anyString(), anyString(), any())).thenReturn(all);
		refused(AiUploadServiceImple.NOTE_NO_DAY, run("claim"));
		verify(uploads, never()).claim(any(), any(), any(), any(), any(), any());
	}

	@Test
	void anOldClaimFreesItselfUnlessYouTubeAlreadyHasItsFile() {
		Upload forgotten = new Upload("77777777-7777-7777-7777-777777777777", CHANNEL, "88888888-8888-8888-8888-888888888888", OTHER_KEY, "old", "ta", "long", "checked", TITLE, DESCRIPTION, "[]", "{}", "", true,
				OWN_SLOT, null, 0, null, null, NOW.minus(Duration.ofHours(49)));
		Upload waiting = new Upload("77777777-7777-7777-7777-777777777778", CHANNEL, "88888888-8888-8888-8888-888888888889", OTHER_KEY, "old", "ta", "long", "open", TITLE, DESCRIPTION, "[]", "{}", "", true,
				OWN_SLOT, cipher.encrypt(ADDRESS + "-waiting"), 1, null, null, NOW.minus(Duration.ofHours(50)));
		Upload sent = new Upload("77777777-7777-7777-7777-777777777779", CHANNEL, "88888888-8888-8888-8888-88888888888a", OTHER_KEY, "old", "ta", "long", "open", TITLE, DESCRIPTION, "[]", "{}", "", true,
				OWN_SLOT, cipher.encrypt(ADDRESS + "-sent"), 1, null, null, NOW.minus(Duration.ofHours(51)));
		Upload unsure = new Upload("77777777-7777-7777-7777-77777777777a", CHANNEL, "88888888-8888-8888-8888-88888888888b", OTHER_KEY, "old", "ta", "long", "open", TITLE, DESCRIPTION, "[]", "{}", "", true,
				OWN_SLOT, cipher.encrypt(ADDRESS + "-unsure"), 1, null, null, NOW.minus(Duration.ofHours(52)));
		when(uploads.findStale(CHANNEL, NOW.minus(Duration.ofHours(48)))).thenReturn(List.of(forgotten, waiting, sent, unsure));
		when(youtube.session(ADDRESS + "-waiting")).thenReturn(new Session(Session.State.WAITING, null));
		when(youtube.session(ADDRESS + "-sent")).thenReturn(new Session(Session.State.DONE, VIDEO));
		when(youtube.session(ADDRESS + "-unsure")).thenThrow(new ExternalApiException(Code.UNREACHABLE, "YouTube could not be reached"));
		when(youtube.video(TOKEN, VIDEO)).thenReturn(onYoutube(YT_CHANNEL, TITLE, "private", OWN_SLOT));
		when(uploads.markUploaded(sent.id(), VIDEO)).thenReturn(true);
		when(uploads.claim(any(), any(), any(), any(), any(), any())).thenReturn(UPLOAD);
		when(uploads.findLive(IDEA)).thenReturn(null, upload("claimed"));

		assertTrue(run("claim").isOk());

		verify(uploads).release(forgotten.id());
		verify(uploads).release(waiting.id());
		verify(uploads).markUploaded(sent.id(), VIDEO);
		verify(uploads, never()).release(sent.id());
		verify(uploads, never()).release(unsure.id());
	}

	// ---- seo-check ----

	@Test
	void textsThatMeetEveryRulePassAndAreKeptWithTheChannelsLineAdded() {
		when(uploads.findLive(IDEA)).thenReturn(upload("claimed"));
		when(uploads.saveCheck(eq(UPLOAD), any())).thenReturn(true);

		AiCallResultDto result = run("seo-check", texts());

		assertTrue(result.isOk());
		assertEquals(Boolean.TRUE, result.getData().get("pass"));
		assertEquals(List.of(), result.getData().get("failed"));
		assertEquals(Boolean.TRUE, result.getData().get("descriptionLineAdded"));
		String sent = (String) result.getData().get("description");
		assertTrue(sent.contains("\n" + LINE + "\n\n#PF #EPF #Tamil"));
		ArgumentCaptor<IfWealthVideoUploadDao.Check> stored = ArgumentCaptor.forClass(IfWealthVideoUploadDao.Check.class);
		verify(uploads).saveCheck(eq(UPLOAD), stored.capture());
		assertTrue(stored.getValue().passed());
		assertEquals(TITLE, stored.getValue().title());
		assertEquals(sent, stored.getValue().description());
		assertTrue(stored.getValue().tags().startsWith("[\"pf withdrawal\","));
		assertTrue(stored.getValue().texts().contains("\"en\":{\"title\":\"PF Withdrawal 2026: New Rules in 3 Steps\""));
		assertTrue(stored.getValue().texts().contains(LINE));
		assertEquals("[]", stored.getValue().failed());
		verifyNoInteractions(youtube);
	}

	@Test
	void aFailedCheckNamesEachBrokenRuleAndKeepsNoTexts() {
		when(uploads.findLive(IDEA)).thenReturn(upload("checked"));
		when(uploads.saveCheck(eq(UPLOAD), any())).thenReturn(true);
		Map<String, Object> bad = texts();
		bad.put("title", "x".repeat(101));
		bad.put("tags", List.of("one"));

		AiCallResultDto result = run("seo-check", bad);

		assertTrue(result.isOk());
		assertEquals(Boolean.FALSE, result.getData().get("pass"));
		List<?> failed = (List<?>) result.getData().get("failed");
		assertTrue(failed.contains("The title is longer than 100 characters, YouTube's limit."));
		assertTrue(failed.contains("Give 8 to 13 tags; there are 1."));
		ArgumentCaptor<IfWealthVideoUploadDao.Check> stored = ArgumentCaptor.forClass(IfWealthVideoUploadDao.Check.class);
		verify(uploads).saveCheck(eq(UPLOAD), stored.capture());
		assertFalse(stored.getValue().passed());
		assertNull(stored.getValue().title());
		assertNull(stored.getValue().description());
		assertTrue(stored.getValue().failed().contains("YouTube's limit"));
	}

	@Test
	void aCheckNeedsTheOwnClaimThatIsNotYetOpen() {
		when(uploads.findLive(IDEA)).thenReturn(null);
		refused(AiUploadServiceImple.NOTE_NO_CLAIM, run("seo-check", texts()));
		Upload elsewhere = new Upload(UPLOAD, "99999999-9999-9999-9999-999999999999", IDEA, KEY, "k", "ta", "long", "claimed", null, null, "[]", "{}", "", null, OWN_SLOT, null, 0, null, null, NOW);
		when(uploads.findLive(IDEA)).thenReturn(elsewhere);
		refused(AiUploadServiceImple.NOTE_NO_CLAIM, run("seo-check", texts()));
		when(uploads.findLive(IDEA)).thenReturn(upload("claimed", OTHER_KEY, null, 0, null, OWN_SLOT));
		refused(AiUploadServiceImple.NOTE_OTHER_KEY, run("seo-check", texts()));
		when(uploads.findLive(IDEA)).thenReturn(upload("open"));
		refused(AiUploadServiceImple.NOTE_TEXTS_SENT, run("seo-check", texts()));
		when(uploads.findLive(IDEA)).thenReturn(upload("uploaded"));
		refused(AiUploadServiceImple.NOTE_ON_YOUTUBE, run("seo-check", texts()));
		verify(uploads, never()).saveCheck(any(), any());

		when(uploads.findLive(IDEA)).thenReturn(upload("claimed"));
		when(uploads.saveCheck(eq(UPLOAD), any())).thenReturn(false);
		refused(AiUploadServiceImple.NOTE_CHANGED, run("seo-check", texts()));
	}

	private static List<String> failedFor(String title, String description, List<String> tags, String thumbnail, Map<String, YoutubeClient.Text> others) {
		return AiUploadServiceImple.seo(channel(), "ta", title, description, tags, thumbnail, others).failed();
	}

	private static Map<String, YoutubeClient.Text> english() {
		return Map.of("en", new YoutubeClient.Text("PF Withdrawal 2026: New Rules in 3 Steps", "PF withdrawal 2026 in three steps.\n\n#PF #EPF #Withdrawal"));
	}

	@Test
	void theTitleRules() {
		assertEquals(List.of(), failedFor(TITLE, DESCRIPTION, TAGS, "PF பணம் 3 படிகள்", english()));
		assertTrue(failedFor("", DESCRIPTION, TAGS, "PF பணம் 3 படிகள்", english()).contains("The title is empty."));
		String long71 = "PF withdrawal Tamil 2026 " + "x".repeat(46);
		assertTrue(failedFor(long71, DESCRIPTION, TAGS, "PF பணம் 3 படிகள்", english()).contains("The title has 71 characters; put the main search words first and stay near 65."));
		String long68 = "PF withdrawal Tamil 2026 " + "x".repeat(43);
		AiUploadServiceImple.Seo advised = AiUploadServiceImple.seo(channel(), "ta", long68, DESCRIPTION, TAGS, "PF பணம் 3 படிகள்", english());
		assertTrue(advised.passed());
		assertEquals(List.of("The title has 68 characters; 65 or fewer show in full."), advised.advice());
		assertTrue(failedFor("PF WITHDRAWAL TAMIL 2026 RULES", DESCRIPTION, TAGS, "PF பணம் 3 படிகள்", english()).contains("The title is written in capitals."));
		assertTrue(failedFor("PF withdrawal Tamil 2026!!", DESCRIPTION, TAGS, "PF பணம் 3 படிகள்", english()).contains("The title has !! or ??, which reads as clickbait."));
		assertTrue(failedFor("PF withdrawal <b>Tamil</b> 2026", DESCRIPTION, TAGS, "PF பணம் 3 படிகள்", english()).contains("The title or description holds < or >, which YouTube refuses."));
	}

	@Test
	void theDescriptionRules() {
		assertTrue(failedFor(TITLE, "", TAGS, "PF பணம் 3 படிகள்", english()).contains("The description is empty."));
		String huge = "PF withdrawal 2026.\n" + "அ".repeat(1700) + "\n#PF #EPF #Tamil";
		assertTrue(failedFor(TITLE, huge, TAGS, "PF பணம் 3 படிகள்", english()).contains("The description is longer than 5,000 bytes, YouTube's limit (the channel's line is counted)."));
		assertTrue(failedFor(TITLE, "Something else entirely.\n\n#PF #EPF #Tamil", TAGS, "PF பணம் 3 படிகள்", english())
				.contains("The first line of the description does not carry the title's main search words (at least two words of the title)."));
		assertTrue(failedFor(TITLE, "PF withdrawal 2026 steps.\n\n#PF #EPF", TAGS, "PF பணம் 3 படிகள்", english()).contains("The description carries 3 or 4 hashtags; it has 2."));
		assertTrue(failedFor(TITLE, "PF withdrawal 2026 steps.\n\n#PF #EPF #Tamil #UAN #Claim", TAGS, "PF பணம் 3 படிகள்", english()).contains("The description carries 3 or 4 hashtags; it has 5."));
		assertTrue(failedFor(TITLE, "PF withdrawal 2026 steps.\nTags: pf, epf\n\n#PF #EPF #Tamil", TAGS, "PF பணம் 3 படிகள்", english())
				.contains("The description lists tags; that breaks YouTube's spam rules. Tags go in the tags field only."));
		assertTrue(failedFor(TITLE, "PF withdrawal 2026: guaranteed returns for all.\n\n#PF #EPF #Tamil", TAGS, "PF பணம் 3 படிகள்", english())
				.contains("The text says \"guaranteed return\"; the channel teaches only, with no promised result and no advice to buy or sell."));
	}

	@Test
	void theTagAndThumbnailRules() {
		List<String> fourteen = new ArrayList<>();
		for (int i = 0; i < 14; i++) {
			fourteen.add("pf tag " + i);
		}
		assertTrue(failedFor(TITLE, DESCRIPTION, fourteen, "PF பணம் 3 படிகள்", english()).contains("Give 8 to 13 tags; there are 14."));
		List<String> comma = new ArrayList<>(TAGS);
		comma.set(0, "pf, epf");
		assertTrue(failedFor(TITLE, DESCRIPTION, comma, "PF பணம் 3 படிகள்", english()).contains("Each tag is 2 to 60 characters, without commas, < or >."));
		List<String> twice = new ArrayList<>(TAGS);
		twice.set(1, "PF Withdrawal");
		assertTrue(failedFor(TITLE, DESCRIPTION, twice, "PF பணம் 3 படிகள்", english()).contains("A tag is there twice."));
		List<String> heavy = new ArrayList<>();
		for (int i = 0; i < 9; i++) {
			heavy.add("pf withdrawal rules explained in tamil for employees number " + i);
		}
		assertTrue(failedFor(TITLE, DESCRIPTION, heavy, "PF பணம் 3 படிகள்", english()).contains("The tags together are longer than 500 characters, YouTube's limit."));
		assertTrue(failedFor(TITLE, DESCRIPTION, TAGS, "", english()).contains("The thumbnail carries 3 to 5 large words (thumbnailText); it has 0."));
		assertTrue(failedFor(TITLE, DESCRIPTION, TAGS, "one two three four five six", english()).contains("The thumbnail carries 3 to 5 large words (thumbnailText); it has 6."));
		assertTrue(failedFor("PF withdrawal Tamil 2026", "PF withdrawal Tamil.\n\n#PF #EPF #Tamil", TAGS, "pf withdrawal tamil 2026", english()).contains("The thumbnail text only repeats the title; it should add to it."));
	}

	@Test
	void everyOtherLanguageOfTheChannelNeedsItsOwnTextsAndNoOthers() {
		assertTrue(failedFor(TITLE, DESCRIPTION, TAGS, "PF பணம் 3 படிகள்", Map.of()).contains("The title and description in English are missing (texts.en)."));
		Map<String, YoutubeClient.Text> weak = Map.of("en", new YoutubeClient.Text("PF Withdrawal 2026: New Rules in 3 Steps", "PF withdrawal 2026 in three steps."));
		assertTrue(failedFor(TITLE, DESCRIPTION, TAGS, "PF பணம் 3 படிகள்", weak).contains("English: The description carries 3 or 4 hashtags; it has 0."));
		Map<String, YoutubeClient.Text> extra = new LinkedHashMap<>(english());
		extra.put("hi", new YoutubeClient.Text("PF", "PF"));
		extra.put("ta", new YoutubeClient.Text("PF", "PF"));
		List<String> failed = failedFor(TITLE, DESCRIPTION, TAGS, "PF பணம் 3 படிகள்", extra);
		assertTrue(failed.contains("texts holds \"hi\", which is not another language of this channel."));
		assertTrue(failed.contains("texts holds \"ta\", which is not another language of this channel."));
	}

	@Test
	void theChannelsLineGoesAboveTheHashtagsOrAtTheEndAndNeverTwice() {
		assertEquals("First line.\n\n" + LINE + "\n\n#PF #EPF", AiUploadServiceImple.withLine("First line.\n\n#PF #EPF", LINE));
		assertEquals("First line.\n\n" + LINE, AiUploadServiceImple.withLine("First line.", LINE));
		assertEquals("First line.\n" + LINE + "\n\n#PF", AiUploadServiceImple.withLine("First line.\n" + LINE + "\n\n#PF", LINE));
		assertEquals("First line.", AiUploadServiceImple.withLine("First line.", ""));
		assertFalse(AiUploadServiceImple.seo(channel(), "ta", TITLE, DESCRIPTION.replace("\n\n#PF", "\n" + LINE + "\n\n#PF"), TAGS, "PF பணம் 3 படிகள்", english()).lineAdded());
	}

	// ---- open-upload ----

	@Test
	void theUploadIsOpenedOnlyAfterAPassedCheck() {
		when(uploads.findLive(IDEA)).thenReturn(upload("claimed"));
		refused(AiUploadServiceImple.NOTE_CHECK_FIRST, run("open-upload"));
		when(uploads.findLive(IDEA)).thenReturn(null);
		refused(AiUploadServiceImple.NOTE_NO_CLAIM, run("open-upload"));
		when(uploads.findLive(IDEA)).thenReturn(upload("uploaded"));
		refused(AiUploadServiceImple.NOTE_ON_YOUTUBE, run("open-upload"));
		when(uploads.findLive(IDEA)).thenReturn(upload("checked"));
		refused(AiUploadServiceImple.NOTE_FILE_TYPE, run("open-upload", Map.of("fileType", "text/html")));
		verifyNoInteractions(youtube);
	}

	@Test
	void anOpenedUploadIsPrivateWithThePublicTimeAndOnlyTheAddressGoesToTheAi() {
		when(uploads.findLive(IDEA)).thenReturn(upload("checked"));
		when(youtube.openVideo(eq(TOKEN), any())).thenReturn(ADDRESS);
		when(uploads.saveSession(eq(UPLOAD), anyString(), eq(OWN_SLOT))).thenReturn(true);

		AiCallResultDto result = run("open-upload", Map.of("bytes", 1048576));

		assertTrue(result.isOk());
		assertEquals(ADDRESS, result.getData().get("uploadAddress"));
		assertEquals("video/mp4", result.getData().get("fileType"));
		assertEquals("2026-12-29T11:30:00Z", result.getData().get("publicAt"));
		assertEquals(Boolean.FALSE, result.getData().get("publicTimeMoved"));
		assertFalse(result.getData().toString().contains(TOKEN));
		assertFalse(result.getData().toString().contains("made-up-refresh"));
		ArgumentCaptor<YoutubeClient.NewVideo> sent = ArgumentCaptor.forClass(YoutubeClient.NewVideo.class);
		verify(youtube).openVideo(eq(TOKEN), sent.capture());
		assertEquals(TITLE, sent.getValue().title());
		assertEquals(OWN_SLOT, sent.getValue().publishAt());
		assertEquals("ta", sent.getValue().language());
		assertEquals(List.of("pf withdrawal", "epf"), sent.getValue().tags());
		assertEquals("PF Withdrawal 2026", sent.getValue().texts().get("en").title());
		assertEquals(1048576L, sent.getValue().bytes());
		ArgumentCaptor<String> stored = ArgumentCaptor.forClass(String.class);
		verify(uploads).saveSession(eq(UPLOAD), stored.capture(), eq(OWN_SLOT));
		assertFalse(stored.getValue().contains("upload_id"));
		assertEquals(ADDRESS, cipher.decrypt(stored.getValue()));
	}

	@Test
	void anUploadAlreadyOpenGivesTheSameAddressAndCostsNothing() {
		when(uploads.findLive(IDEA)).thenReturn(upload("open"));
		when(youtube.session(ADDRESS)).thenReturn(new Session(Session.State.WAITING, null));

		AiCallResultDto result = run("open-upload");

		assertTrue(result.isOk());
		assertEquals(AiUploadServiceImple.NOTE_SAME_ADDRESS, result.getNote());
		assertEquals(ADDRESS, result.getData().get("uploadAddress"));
		verify(youtube, never()).openVideo(any(), any());
		verify(uploads).touch(UPLOAD);

		when(youtube.session(ADDRESS)).thenReturn(new Session(Session.State.DONE, VIDEO));
		refused(AiUploadServiceImple.NOTE_FILE_THERE, run("open-upload"));
		verify(youtube, never()).openVideo(any(), any());
	}

	@Test
	void anAddressThatIsGoneIsOpenedAgainButNotMoreThanThreeTimes() {
		when(youtube.session(ADDRESS)).thenReturn(new Session(Session.State.GONE, null));
		when(youtube.openVideo(eq(TOKEN), any())).thenReturn(ADDRESS + "2");
		when(uploads.saveSession(eq(UPLOAD), anyString(), any())).thenReturn(true);

		when(uploads.findLive(IDEA)).thenReturn(upload("open", KEY, ADDRESS, 2, null, OWN_SLOT));
		assertEquals(ADDRESS + "2", run("open-upload").getData().get("uploadAddress"));

		when(uploads.findLive(IDEA)).thenReturn(upload("open", KEY, ADDRESS, 3, null, OWN_SLOT));
		refused(AiUploadServiceImple.NOTE_SESSIONS, run("open-upload"));
		verify(youtube, org.mockito.Mockito.times(1)).openVideo(any(), any());
	}

	@Test
	void aPublicTimeThatHasComeTooNearMovesToTheNextFreeDay() {
		// Claimed for today 10:20: only 20 minutes away now.
		when(uploads.findLive(IDEA)).thenReturn(upload("checked", KEY, null, 0, null, NOW.plus(Duration.ofMinutes(20))));
		when(youtube.openVideo(eq(TOKEN), any())).thenReturn(ADDRESS);
		when(uploads.saveSession(eq(UPLOAD), anyString(), any())).thenReturn(true);

		AiCallResultDto result = run("open-upload");

		assertTrue(result.isOk());
		assertEquals(Boolean.TRUE, result.getData().get("publicTimeMoved"));
		assertEquals("2026-12-29 17:00", result.getData().get("publicAtIndia"));
		verify(uploads).saveSession(eq(UPLOAD), anyString(), eq(OWN_SLOT));
	}

	@Test
	void aSigninGoogleNoLongerAcceptsIsMarkedEndedAndNothingIsOpened() {
		when(uploads.findLive(IDEA)).thenReturn(upload("checked"));
		when(youtube.access(any(), any(), any())).thenThrow(new ExternalApiException(Code.AUTH_REFUSED, 400, "Google no longer accepts the YouTube sign-in"));
		refused(AiUploadServiceImple.NOTE_SIGNIN_ENDED, run("open-upload"));
		verify(channels).saveSigninCheck(CHANNEL, "ended", null);
		verify(youtube, never()).openVideo(any(), any());
	}

	@Test
	void withoutAReadableSigninOrWhenYouTubeSaysNoTheReasonIsTold() {
		when(uploads.findLive(IDEA)).thenReturn(upload("checked"));
		when(channels.findSignin(USER, CHANNEL)).thenReturn(null);
		refused(AiUploadServiceImple.NOTE_NO_SIGNIN, run("open-upload"));
		when(channels.findSignin(USER, CHANNEL)).thenReturn("not-a-stored-signin");
		refused(AiUploadServiceImple.NOTE_NO_SIGNIN, run("open-upload"));

		when(channels.findSignin(USER, CHANNEL)).thenReturn(cipher.encrypt("{\"clientId\":\"made-up-id\",\"clientSecret\":\"made-up-secret\",\"refreshToken\":\"made-up-refresh\"}"));
		when(youtube.openVideo(eq(TOKEN), any())).thenThrow(new ExternalApiException(Code.SLOW_DOWN, 403, "YouTube's free daily limit is used up"));
		refused(AiUploadServiceImple.NOTE_QUOTA, run("open-upload"));
		doThrow(new ExternalApiException(Code.TIMEOUT, "YouTube did not answer in time")).when(youtube).openVideo(eq(TOKEN), any());
		refused(AiUploadServiceImple.NOTE_UNREACHABLE, run("open-upload"));
		doThrow(new ExternalApiException(Code.REFUSED, 403, "YouTube answered HTTP 403 (insufficientPermissions)")).when(youtube).openVideo(eq(TOKEN), any());
		refused("YouTube answered HTTP 403 (insufficientPermissions).", run("open-upload"));
		verify(uploads, never()).saveSession(any(), any(), any());
		verify(channels, never()).saveSigninCheck(any(), any(), any());
	}

	@Test
	void anUploadOpenedWhileTheClaimChangedIsNotKept() {
		when(uploads.findLive(IDEA)).thenReturn(upload("checked"));
		when(youtube.openVideo(eq(TOKEN), any())).thenReturn(ADDRESS);
		when(uploads.saveSession(eq(UPLOAD), anyString(), any())).thenReturn(false);
		refused(AiUploadServiceImple.NOTE_CHANGED, run("open-upload"));
	}

	// ---- finish ----

	@Test
	void finishNeedsAnOpenUploadAndTheWholeFile() {
		when(uploads.findLive(IDEA)).thenReturn(upload("checked"));
		refused(AiUploadServiceImple.NOTE_NOT_OPEN, run("finish"));
		verifyNoInteractions(youtube);

		when(uploads.findLive(IDEA)).thenReturn(upload("open"));
		when(youtube.session(ADDRESS)).thenReturn(new Session(Session.State.WAITING, null));
		refused(AiUploadServiceImple.NOTE_NOT_RECEIVED, run("finish"));
		when(youtube.session(ADDRESS)).thenReturn(new Session(Session.State.GONE, null));
		refused(AiUploadServiceImple.NOTE_ADDRESS_GONE, run("finish"));
		refused(AiUploadServiceImple.NOTE_ADDRESS_GONE, run("finish", Map.of("videoId", "not a video id")));
		verify(uploads, never()).markUploaded(any(), any());
	}

	@Test
	void theAppItselfLooksAtYouTubeBeforeAVideoIsRecorded() {
		when(uploads.findLive(IDEA)).thenReturn(upload("open"));
		when(youtube.session(ADDRESS)).thenReturn(new Session(Session.State.DONE, VIDEO));

		when(youtube.video(TOKEN, VIDEO)).thenReturn(null);
		refused(AiUploadServiceImple.NOTE_NO_VIDEO, run("finish"));
		when(youtube.video(TOKEN, VIDEO)).thenReturn(onYoutube("UCsomeoneelse00000000000", TITLE, "private", OWN_SLOT));
		refused(AiUploadServiceImple.NOTE_OTHER_CHANNEL, run("finish"));
		when(youtube.video(TOKEN, VIDEO)).thenReturn(onYoutube(YT_CHANNEL, TITLE, "public", null));
		refused(AiUploadServiceImple.NOTE_NOT_PRIVATE, run("finish"));
		when(youtube.video(TOKEN, VIDEO)).thenReturn(onYoutube(YT_CHANNEL, TITLE, "private", null));
		refused(AiUploadServiceImple.NOTE_NOT_PRIVATE, run("finish"));
		when(youtube.video(TOKEN, VIDEO)).thenReturn(onYoutube(YT_CHANNEL, TITLE, "private", OWN_SLOT.plusSeconds(3600)));
		refused(AiUploadServiceImple.NOTE_NOT_PRIVATE, run("finish"));
		when(youtube.video(TOKEN, VIDEO)).thenReturn(onYoutube(YT_CHANNEL, TITLE, "unlisted", OWN_SLOT));
		refused(AiUploadServiceImple.NOTE_NOT_PRIVATE, run("finish"));
		verify(uploads, never()).markUploaded(any(), any());

		when(youtube.video(TOKEN, VIDEO)).thenReturn(onYoutube(YT_CHANNEL, TITLE, "private", OWN_SLOT));
		when(uploads.markUploaded(UPLOAD, VIDEO)).thenReturn(false);
		refused(AiUploadServiceImple.NOTE_VIDEO_USED, run("finish"));
	}

	@Test
	void aChannelWhoseYouTubeIdIsNotKnownCannotConfirmAVideo() {
		VideoChannelDto unknown = channel();
		unknown.setYoutubeChannelId(null);
		when(uploads.findLive(IDEA)).thenReturn(upload("open"));
		when(youtube.session(ADDRESS)).thenReturn(new Session(Session.State.DONE, VIDEO));
		when(youtube.video(TOKEN, VIDEO)).thenReturn(onYoutube("", TITLE, "private", OWN_SLOT));
		refused(AiUploadServiceImple.NOTE_OTHER_CHANNEL, service.handle(new Caller(KEY, "k", USER, unknown), request("finish", Map.of())));
		verify(uploads, never()).markUploaded(any(), any());
	}

	@Test
	void aVideoIdTheAiNamesIsTakenOnlyWhenItIsTheVideoTheAppOpened() {
		when(uploads.findLive(IDEA)).thenReturn(upload("open"));
		when(youtube.session(ADDRESS)).thenReturn(new Session(Session.State.GONE, null));
		when(youtube.video(TOKEN, VIDEO)).thenReturn(onYoutube(YT_CHANNEL, "Another private video", "private", OWN_SLOT));
		refused(AiUploadServiceImple.NOTE_OTHER_TITLE, run("finish", Map.of("videoId", VIDEO, "thumbnailType", "none", "captions", List.of())));

		when(youtube.video(TOKEN, VIDEO)).thenReturn(onYoutube(YT_CHANNEL, TITLE, "private", OWN_SLOT));
		when(uploads.markUploaded(UPLOAD, VIDEO)).thenReturn(true);
		AiCallResultDto result = run("finish", Map.of("videoId", VIDEO, "thumbnailType", "none", "captions", List.of()));
		assertTrue(result.isOk());
		assertEquals(VIDEO, result.getData().get("videoId"));
		verify(youtube, never()).openThumbnail(any(), any(), any());
		verify(youtube, never()).openCaptions(any(), any(), any());
	}

	@Test
	void aConfirmedVideoIsRecordedAndGetsItsThumbnailCaptionsAndPlaylist() {
		when(uploads.findLive(IDEA)).thenReturn(upload("open"));
		when(youtube.session(ADDRESS)).thenReturn(new Session(Session.State.DONE, VIDEO));
		when(youtube.video(TOKEN, VIDEO)).thenReturn(onYoutube(YT_CHANNEL, "Any title: the address proves it", "private", OWN_SLOT));
		when(uploads.markUploaded(UPLOAD, VIDEO)).thenReturn(true);
		when(youtube.openThumbnail(TOKEN, VIDEO, "image/png")).thenReturn("made-up-thumbnail-address");
		when(youtube.openCaptions(TOKEN, VIDEO, "ta")).thenReturn("made-up-ta-address");
		when(youtube.openCaptions(TOKEN, VIDEO, "en")).thenReturn("made-up-en-address");
		when(youtube.playlist(TOKEN, "PF Basics", "About PF")).thenReturn("PLmadeup0002");

		AiCallResultDto result = run("finish", Map.of("playlist", "PF Basics", "playlistDescription", "About PF"));

		assertTrue(result.isOk());
		assertEquals(VIDEO, result.getData().get("videoId"));
		assertEquals("https://youtu.be/" + VIDEO, result.getData().get("link"));
		assertEquals("2026-12-29 17:00", result.getData().get("publicAtIndia"));
		assertEquals("made-up-thumbnail-address", result.getData().get("thumbnailAddress"));
		assertEquals(Map.of("ta", "made-up-ta-address", "en", "made-up-en-address"), result.getData().get("captionAddresses"));
		assertEquals("PLmadeup0002", result.getData().get("playlistId"));
		assertEquals(List.of(), result.getData().get("notDone"));
		assertFalse(result.getData().toString().contains(TOKEN));
		verify(uploads).markUploaded(UPLOAD, VIDEO);
		verify(youtube).addToPlaylist(TOKEN, "PLmadeup0002", VIDEO);
	}

	@Test
	void extrasThatFailAreNamedButTheVideoStaysRecorded() {
		when(uploads.findLive(IDEA)).thenReturn(upload("open"));
		when(youtube.session(ADDRESS)).thenReturn(new Session(Session.State.DONE, VIDEO));
		when(youtube.video(TOKEN, VIDEO)).thenReturn(onYoutube(YT_CHANNEL, TITLE, "private", OWN_SLOT));
		when(uploads.markUploaded(UPLOAD, VIDEO)).thenReturn(true);
		when(youtube.openThumbnail(TOKEN, VIDEO, "image/jpeg")).thenThrow(new ExternalApiException(Code.REFUSED, 403, "YouTube answered HTTP 403 (forbidden)"));
		when(youtube.openCaptions(TOKEN, VIDEO, "en")).thenThrow(new ExternalApiException(Code.SLOW_DOWN, 403, "limit"));
		when(youtube.playlist(eq(TOKEN), eq("PF Basics"), anyString())).thenThrow(new ExternalApiException(Code.UNREACHABLE, "unreachable"));

		AiCallResultDto result = run("finish", Map.of("thumbnailType", "image/jpeg", "captions", List.of("en", "hi"), "playlist", "PF Basics"));

		assertTrue(result.isOk());
		assertEquals(List.of("Thumbnail: YouTube answered HTTP 403 (forbidden).", "Captions en: " + AiUploadServiceImple.NOTE_QUOTA, "Captions hi: not a language of this channel.",
				"Playlist: " + AiUploadServiceImple.NOTE_UNREACHABLE), result.getData().get("notDone"));
		assertFalse(result.getData().containsKey("thumbnailAddress"));
		verify(uploads).markUploaded(UPLOAD, VIDEO);
	}

	@Test
	void aRecordedVideoIsNotLookedUpAgainUnlessNewAddressesAreAsked() {
		when(uploads.findLive(IDEA)).thenReturn(upload("uploaded"));

		AiCallResultDto same = run("finish");
		assertTrue(same.isOk());
		assertEquals(AiUploadServiceImple.NOTE_RECORDED, same.getNote());
		assertEquals(VIDEO, same.getData().get("videoId"));
		verifyNoInteractions(youtube);

		when(youtube.openThumbnail(TOKEN, VIDEO, "image/png")).thenReturn("made-up-thumbnail-address");
		AiCallResultDto again = run("finish", Map.of("again", true, "captions", List.of()));
		assertEquals("made-up-thumbnail-address", again.getData().get("thumbnailAddress"));
		verify(uploads, never()).markUploaded(any(), any());
		verify(youtube, never()).session(any());
	}

	// ---- after-public ----

	@Test
	void theFirstCommentWaitsUntilTheVideoIsPublic() {
		when(uploads.findLive(IDEA)).thenReturn(upload("open"));
		refused(AiUploadServiceImple.NOTE_NOT_UPLOADED, run("after-public", Map.of("comment", "Which step is unclear?")));
		when(uploads.findLive(IDEA)).thenReturn(upload("done"));
		refused(AiUploadServiceImple.NOTE_COMMENTED, run("after-public", Map.of("comment", "Which step is unclear?")));

		when(uploads.findLive(IDEA)).thenReturn(upload("uploaded"));
		for (String bad : List.of("", "No question here.", "x".repeat(1001) + "?", "Is <b>this</b> fine?")) {
			refused(AiUploadServiceImple.NOTE_COMMENT, run("after-public", Map.of("comment", bad)));
		}
		verifyNoInteractions(youtube);

		when(youtube.video(TOKEN, VIDEO)).thenReturn(onYoutube(YT_CHANNEL, TITLE, "private", OWN_SLOT));
		refused("The video is not public yet. Its public time is 2026-12-29 17:00 India time.", run("after-public", Map.of("comment", "Which step is unclear?")));
		when(youtube.video(TOKEN, VIDEO)).thenReturn(null);
		refused(AiUploadServiceImple.NOTE_NO_VIDEO, run("after-public", Map.of("comment", "Which step is unclear?")));
		verify(youtube, never()).comment(any(), any(), any());
	}

	@Test
	void theFirstCommentIsPostedOnceThePublicVideoIsSeenAndTheWorkIsClosed() {
		when(uploads.findLive(IDEA)).thenReturn(upload("uploaded"));
		when(youtube.video(TOKEN, VIDEO)).thenReturn(onYoutube(YT_CHANNEL, TITLE, "public", null));
		when(youtube.comment(TOKEN, VIDEO, "Which PF step is unclear?\nPlease do not post your PAN or account number.")).thenReturn("made-up-comment-id");
		when(uploads.markDone(UPLOAD, "made-up-comment-id")).thenReturn(true);

		AiCallResultDto result = run("after-public", Map.of("comment", "Which PF step is unclear?\r\nPlease do not post your PAN or account number."));

		assertTrue(result.isOk());
		assertEquals("made-up-comment-id", result.getData().get("commentId"));
		verify(uploads).markDone(UPLOAD, "made-up-comment-id");
	}

	@Test
	void aSigninWithoutTheManageRightCannotComment() {
		VideoChannelDto uploadOnly = channel();
		uploadOnly.setYoutubeRights(new ArrayList<>(List.of("upload")));
		when(uploads.findLive(IDEA)).thenReturn(upload("uploaded"));
		refused(AiUploadServiceImple.NOTE_NO_MANAGE, service.handle(new Caller(KEY, "k", USER, uploadOnly), request("after-public", Map.of("comment", "Which step is unclear?"))));
		verifyNoInteractions(youtube);
	}

	// ---- release ----

	@Test
	void aClaimIsGivenUpOnlyWhileYouTubeHasNoVideoOfIt() {
		when(uploads.findLive(IDEA)).thenReturn(upload("uploaded"));
		refused(AiUploadServiceImple.NOTE_HAS_VIDEO, run("release"));
		when(uploads.findLive(IDEA)).thenReturn(upload("open"));
		when(youtube.session(ADDRESS)).thenReturn(new Session(Session.State.DONE, VIDEO));
		refused(AiUploadServiceImple.NOTE_FILE_THERE, run("release"));
		when(uploads.findLive(IDEA)).thenReturn(upload("claimed", OTHER_KEY, null, 0, null, OWN_SLOT));
		refused(AiUploadServiceImple.NOTE_OTHER_KEY, run("release"));
		verify(uploads, never()).release(any());

		when(uploads.findLive(IDEA)).thenReturn(upload("open"));
		when(youtube.session(ADDRESS)).thenReturn(new Session(Session.State.WAITING, null));
		when(uploads.release(UPLOAD)).thenReturn(true);
		AiCallResultDto result = run("release");
		assertTrue(result.isOk());
		assertEquals("released", result.getData().get("state"));

		when(uploads.findLive(IDEA)).thenReturn(upload("checked"));
		when(uploads.release(UPLOAD)).thenReturn(false);
		refused(AiUploadServiceImple.NOTE_CHANGED, run("release"));
	}

	@Test
	void anAiMadeVideoIsOpenedWithTheAiMark() {
		IfWealthVideoMakeDao making = mock(IfWealthVideoMakeDao.class);
		when(making.aiMark(IDEA)).thenReturn(true);
		service.setMaking(making);
		when(uploads.findLive(IDEA)).thenReturn(upload("checked"));
		when(youtube.openVideo(eq(TOKEN), any(), eq(true))).thenReturn(ADDRESS);
		when(uploads.saveSession(eq(UPLOAD), anyString(), eq(OWN_SLOT))).thenReturn(true);

		AiCallResultDto result = run("open-upload", Map.of("bytes", 1048576));

		assertTrue(result.isOk());
		assertEquals(Boolean.TRUE, result.getData().get("aiMark"));
		assertEquals(ADDRESS, result.getData().get("uploadAddress"));
		verify(youtube, never()).openVideo(eq(TOKEN), any());
	}

	@Test
	void whenYouTubeRefusesTheAiMarkTheUploadOpensWithoutItAndSaysSo() {
		IfWealthVideoMakeDao making = mock(IfWealthVideoMakeDao.class);
		when(making.aiMark(IDEA)).thenReturn(true);
		service.setMaking(making);
		when(uploads.findLive(IDEA)).thenReturn(upload("checked"));
		when(youtube.openVideo(eq(TOKEN), any(), eq(true))).thenThrow(new ExternalApiException(Code.CONFIG_ERROR, 400, "YouTube did not take the video's details"));
		when(youtube.openVideo(eq(TOKEN), any())).thenReturn(ADDRESS);
		when(uploads.saveSession(eq(UPLOAD), anyString(), eq(OWN_SLOT))).thenReturn(true);

		AiCallResultDto result = run("open-upload", Map.of("bytes", 1048576));

		assertTrue(result.isOk());
		assertEquals(Boolean.FALSE, result.getData().get("aiMark"));
		assertTrue(result.getNote().contains("Altered content"));
		assertEquals(ADDRESS, result.getData().get("uploadAddress"));
	}

	@Test
	void aVideoWithoutTheAiMarkIsOpenedAsBefore() {
		IfWealthVideoMakeDao making = mock(IfWealthVideoMakeDao.class);
		service.setMaking(making);
		when(uploads.findLive(IDEA)).thenReturn(upload("checked"));
		when(youtube.openVideo(eq(TOKEN), any())).thenReturn(ADDRESS);
		when(uploads.saveSession(eq(UPLOAD), anyString(), eq(OWN_SLOT))).thenReturn(true);

		AiCallResultDto result = run("open-upload", Map.of("bytes", 1048576));

		assertTrue(result.isOk());
		assertEquals(Boolean.FALSE, result.getData().get("aiMark"));
		verify(youtube, never()).openVideo(eq(TOKEN), any(), eq(true));
	}
}
