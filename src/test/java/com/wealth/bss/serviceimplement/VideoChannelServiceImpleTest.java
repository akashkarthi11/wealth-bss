package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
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
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.YoutubeClient;
import com.wealth.bss.serviceinterface.IfChannelBlogSeoService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoChannelsDto;

class VideoChannelServiceImpleTest {

	private static final String MINE = "11111111-1111-1111-1111-111111111111";
	private static final String OTHER = "22222222-2222-2222-2222-222222222222";
	private static final LocalDate TODAY = LocalDate.of(2026, 12, 27);

	private IfWealthVideoChannelDao dao;
	private IfRequestContextService context;
	private YoutubeClient youtube;
	private VideoChannelServiceImple service;
	// A made-up key and a made-up sign-in; nothing here is real.
	private final SettingsCipher cipher = new SettingsCipher(Base64.getEncoder().encodeToString("0123456789abcdef".getBytes(StandardCharsets.UTF_8)));
	private static final Instant NOW = Instant.parse("2026-12-27T10:00:00Z");
	private static final String UPLOAD_AND_MANAGE = "https://www.googleapis.com/auth/youtube.force-ssl https://www.googleapis.com/auth/youtube.upload";

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthVideoChannelDao.class);
		context = mock(IfRequestContextService.class);
		when(dao.findByUser(any())).thenReturn(List.of(stored(MINE, "Rupee Basics")));
		when(dao.findCards(any(), any())).thenReturn(List.of(stored(MINE, "Rupee Basics")));
		youtube = mock(YoutubeClient.class);
		service = at(NOW);
	}

	// The background look runs on the calling thread, so a test sees its result at once.
	private VideoChannelServiceImple at(Instant now) {
		return new VideoChannelServiceImple(dao, context, cipher, youtube, Clock.fixed(now, ZoneId.of("Asia/Kolkata")), Runnable::run);
	}

	private String kept() {
		return cipher.encrypt("{\"clientId\":\"made-up-client\",\"clientSecret\":\"made-up-secret\",\"refreshToken\":\"made-up-refresh\"}");
	}

	@Test
	void aCheckAsksGoogleAndSavesWhatTheSigninAllows() {
		when(dao.findSignin(any(), any())).thenReturn(kept());
		when(youtube.access("made-up-client", "made-up-secret", "made-up-refresh")).thenReturn(new YoutubeClient.Access("made-up-token", UPLOAD_AND_MANAGE));
		assertEquals(VideoChannelServiceImple.NOTE_SIGNIN_OK, service.checkYoutube(asked(MINE, null)).getNote());
		verify(dao).saveSigninCheck(MINE, "ok", "upload manage");
	}

	private static final String NUMBERS_ONLY = "https://www.googleapis.com/auth/youtube.readonly https://www.googleapis.com/auth/yt-analytics.readonly";

	private String keptWithNumbers() {
		return cipher.encrypt("{\"clientId\":\"made-up-client\",\"clientSecret\":\"made-up-secret\",\"refreshToken\":\"made-up-refresh\",\"numbersRefreshToken\":\"made-up-numbers\"}");
	}

	@Test
	void aNumbersPartGoogleAcceptsAddsTheWordNumbers() {
		when(dao.findSignin(any(), any())).thenReturn(keptWithNumbers());
		when(youtube.access("made-up-client", "made-up-secret", "made-up-refresh")).thenReturn(new YoutubeClient.Access("made-up-token", UPLOAD_AND_MANAGE));
		when(youtube.access("made-up-client", "made-up-secret", "made-up-numbers")).thenReturn(new YoutubeClient.Access("made-up-token-2", NUMBERS_ONLY));
		assertEquals(VideoChannelServiceImple.NOTE_SIGNIN_OK, service.checkYoutube(asked(MINE, null)).getNote());
		verify(dao).saveSigninCheck(MINE, "ok", "upload manage numbers");
	}

	@Test
	void aNumbersPartGoogleRefusesOrThatCannotReadTheNumbersLeavesTheWordOut() {
		when(dao.findSignin(any(), any())).thenReturn(keptWithNumbers());
		when(youtube.access("made-up-client", "made-up-secret", "made-up-refresh")).thenReturn(new YoutubeClient.Access("made-up-token", UPLOAD_AND_MANAGE));
		when(youtube.access("made-up-client", "made-up-secret", "made-up-numbers")).thenThrow(new ExternalApiException(Code.AUTH_REFUSED, 400, "over"))
				.thenReturn(new YoutubeClient.Access("made-up-token-2", "https://www.googleapis.com/auth/youtube.readonly"));
		assertEquals(VideoChannelServiceImple.NOTE_SIGNIN_OK, service.checkYoutube(asked(MINE, null)).getNote());
		assertEquals(VideoChannelServiceImple.NOTE_SIGNIN_OK, service.checkYoutube(asked(MINE, null)).getNote());
		// the upload sign-in is fine both times: only the word is missing
		verify(dao, times(2)).saveSigninCheck(MINE, "ok", "upload manage");
	}

	@Test
	void whenTheNumbersPartCannotBeAskedTheSavedWordsStay() {
		when(dao.findSignin(any(), any())).thenReturn(keptWithNumbers());
		when(youtube.access("made-up-client", "made-up-secret", "made-up-refresh")).thenReturn(new YoutubeClient.Access("made-up-token", UPLOAD_AND_MANAGE));
		when(youtube.access("made-up-client", "made-up-secret", "made-up-numbers")).thenThrow(new ExternalApiException(Code.UNREACHABLE, "away")).thenReturn(new YoutubeClient.Access("made-up-token-2", " "));
		service.checkYoutube(asked(MINE, null));
		service.checkYoutube(asked(MINE, null));
		verify(dao, times(2)).saveSigninCheck(MINE, "ok", null);
	}

	@Test
	void aSigninThatReadsTheNumbersItselfIsNotAskedTwice() {
		when(dao.findSignin(any(), any())).thenReturn(keptWithNumbers());
		when(youtube.access("made-up-client", "made-up-secret", "made-up-refresh"))
				.thenReturn(new YoutubeClient.Access("made-up-token", UPLOAD_AND_MANAGE + " https://www.googleapis.com/auth/yt-analytics.readonly"));
		service.checkYoutube(asked(MINE, null));
		verify(dao).saveSigninCheck(MINE, "ok", "upload manage numbers");
		verify(youtube, times(1)).access(anyString(), anyString(), anyString());
	}

	@Test
	void aSigninGoogleNoLongerAcceptsIsMarkedEnded() {
		when(dao.findSignin(any(), any())).thenReturn(kept());
		when(youtube.access(anyString(), anyString(), anyString())).thenThrow(new ExternalApiException(Code.AUTH_REFUSED, 400, "over"));
		assertEquals(VideoChannelServiceImple.NOTE_SIGNIN_ENDED, service.checkYoutube(asked(MINE, null)).getNote());
		verify(dao).saveSigninCheck(MINE, "ended", null);
	}

	@Test
	void whenGoogleCannotBeAskedTheSavedStateStays() {
		when(dao.findSignin(any(), any())).thenReturn(kept());
		for (Code code : List.of(Code.UNREACHABLE, Code.TIMEOUT, Code.REMOTE_ERROR, Code.SLOW_DOWN, Code.REFUSED, Code.MAPPING_FAILED)) {
			doThrow(new ExternalApiException(code, "not now")).when(youtube).access(anyString(), anyString(), anyString());
			assertEquals(VideoChannelServiceImple.NOTE_SIGNIN_UNSURE, service.checkYoutube(asked(MINE, null)).getNote());
		}
		verify(dao, never()).saveSigninCheck(any(), any(), any());
	}

	@Test
	void aSigninThisServerCannotReadIsMarkedEndedWithoutAskingGoogle() {
		when(dao.findSignin(any(), any())).thenReturn("not-what-this-server-wrote", cipher.encrypt("{\"clientId\":\"only-this\"}"));
		assertEquals(VideoChannelServiceImple.NOTE_SIGNIN_ENDED, service.checkYoutube(asked(MINE, null)).getNote());
		assertEquals(VideoChannelServiceImple.NOTE_SIGNIN_ENDED, service.checkYoutube(asked(MINE, null)).getNote());
		verify(dao, times(2)).saveSigninCheck(MINE, "ended", null);
		verifyNoInteractions(youtube);
	}

	@Test
	void aServerWithoutTheSettingsKeyDecidesNothing() {
		when(dao.findSignin(any(), any())).thenReturn(kept());
		VideoChannelServiceImple keyless = new VideoChannelServiceImple(dao, context, new SettingsCipher(""), youtube, Clock.fixed(NOW, ZoneId.of("Asia/Kolkata")), Runnable::run);
		assertEquals(VideoChannelServiceImple.NOTE_SIGNIN_UNSURE, keyless.checkYoutube(asked(MINE, null)).getNote());
		verify(dao, never()).saveSigninCheck(any(), any(), any());
		verifyNoInteractions(youtube);
	}

	@Test
	void aChannelWithoutASigninSaysSo() {
		assertEquals(VideoChannelServiceImple.NOTE_SIGNIN_NONE, service.checkYoutube(asked(MINE, null)).getNote());
		assertEquals(VideoChannelServiceImple.NOTE_SIGNIN_NONE, service.forgetYoutube(asked(MINE, null)).getNote());
		verifyNoInteractions(youtube);
	}

	@Test
	void forgettingRemovesOnlyTheUsersOwnSignin() {
		when(dao.clearSignin(any(), any())).thenReturn(true);
		assertEquals(VideoChannelServiceImple.NOTE_SIGNIN_FORGOTTEN, service.forgetYoutube(asked(MINE, null)).getNote());
		verify(dao).clearSignin(any(), org.mockito.ArgumentMatchers.eq(MINE));
		assertThrows(KarthiException.class, () -> service.forgetYoutube(asked(OTHER, null)));
		assertThrows(KarthiException.class, () -> service.checkYoutube(asked(OTHER, null)));
		assertThrows(KarthiException.class, () -> service.checkYoutube(asked("short", null)));
		assertThrows(KarthiException.class, () -> service.checkYoutube(null));
		verify(dao, times(1)).clearSignin(any(), any());
		verify(dao, never()).findSignin(any(), any());
	}

	@Test
	void removeWithoutTheNameOnlySaysWhatWouldGo() {
		when(dao.removalLoad(any(), any())).thenReturn(new long[] { 87, 13, 3, 2, 1, 0 });

		VideoChannelsDto view = service.remove(asked(MINE, null));

		assertEquals("Removing Rupee Basics deletes for good: 87 ideas, 13 guide versions, 3 upload records, its numbers and the YouTube sign-in kept here."
				+ " 2 AI keys made only for this channel are deleted too (tools that use them stop working). 1 key shared with other channels stays and loses this channel."
				+ " The channel and its videos on YouTube are not touched.", view.getNote());
		assertNull(view.getSavedId());
		VideoChannelDto wrong = asked(MINE, null);
		wrong.setTitle("rupee basics");
		assertNull(service.remove(wrong).getSavedId());
		verify(dao, never()).remove(any(), any());
	}

	@Test
	void theOldestChannelGetsAnExtraWarning() {
		when(dao.removalLoad(any(), any())).thenReturn(new long[] { 0, 0, 0, 0, 0, 1 });
		String note = service.remove(asked(MINE, null)).getNote();
		assertTrue(note.endsWith(VideoChannelServiceImple.NOTE_REMOVE_OLDEST));
		// No keys hang on it: the note has no key line at all.
		assertTrue(note.startsWith("Removing Rupee Basics deletes for good: 0 ideas, 0 guide versions, 0 upload records, its numbers and the YouTube sign-in kept here. The channel and its videos"));

		when(dao.removalLoad(any(), any())).thenReturn(new long[] { 1, 1, 1, 1, 2, 0 });
		assertEquals("Removing Rupee Basics deletes for good: 1 idea, 1 guide version, 1 upload record, its numbers and the YouTube sign-in kept here."
				+ " 1 AI key made only for this channel is deleted too (tools that use it stop working). 2 keys shared with other channels stay and lose this channel."
				+ " The channel and its videos on YouTube are not touched.", service.remove(asked(MINE, null)).getNote());
	}

	@Test
	void removeWithTheChannelsOwnNameRemovesItAndGivesItsId() {
		when(dao.remove(any(), any())).thenReturn(true);
		VideoChannelDto named = asked(MINE, null);
		named.setTitle(" Rupee Basics ");

		VideoChannelsDto view = service.remove(named);

		assertEquals(MINE, view.getSavedId());
		assertEquals("Removed: Rupee Basics.", view.getNote());
		verify(dao).remove(any(), org.mockito.ArgumentMatchers.eq(MINE));
		verify(dao, never()).removalLoad(any(), any());
	}

	@Test
	void aChannelThatWentAwayMeanwhileSaysSoAndAnotherUsersIsRefused() {
		VideoChannelDto named = asked(MINE, null);
		named.setTitle("Rupee Basics");
		assertEquals(VideoChannelServiceImple.NOTE_REMOVE_GONE, service.remove(named).getNote());
		assertEquals(VideoChannelServiceImple.NOTE_REMOVE_GONE, service.remove(asked(MINE, null)).getNote());
		VideoChannelDto other = asked(OTHER, null);
		other.setTitle("Rupee Basics");
		assertThrows(KarthiException.class, () -> service.remove(other));
		assertThrows(KarthiException.class, () -> service.remove(asked("short", null)));
		assertThrows(KarthiException.class, () -> service.remove(null));
		verify(dao, times(1)).remove(any(), any());
	}

	@Test
	void removeNeedsTheVideoIdeasMenu() {
		doThrow(new KarthiException(BaseError.INVALID_REQUEST)).when(context).requireMenu("video-ideas");
		assertThrows(KarthiException.class, () -> service.remove(asked(MINE, null)));
		verifyNoInteractions(dao);
	}

	@Test
	void theSigninCallsAreForAdminsOnly() {
		doThrow(new KarthiException(BaseError.INVALID_REQUEST)).when(context).requireMenu("video-ideas");
		assertThrows(KarthiException.class, () -> service.checkYoutube(asked(MINE, null)));
		assertThrows(KarthiException.class, () -> service.forgetYoutube(asked(MINE, null)));
		verifyNoInteractions(dao);
	}

	@Test
	void theTickLooksOnceAnHourAndChecksTheSigninsThatAreDue() {
		when(dao.findSigninsDue(any())).thenReturn(List.of(new IfWealthVideoChannelDao.Signin(MINE, kept()), new IfWealthVideoChannelDao.Signin(OTHER, kept())));
		when(youtube.access(anyString(), anyString(), anyString())).thenReturn(new YoutubeClient.Access("made-up-token", "")).thenThrow(new ExternalApiException(Code.AUTH_REFUSED, 400, "over"));
		service.checkSigninsDue();
		service.checkSigninsDue();
		verify(dao, times(1)).findSigninsDue(NOW.minus(Duration.ofHours(20)));
		// Google named no rights, so the saved ones stay.
		verify(dao).saveSigninCheck(MINE, "ok", null);
		verify(dao).saveSigninCheck(OTHER, "ended", null);
	}

	@Test
	void theTickAlsoStartsTheBlogsOwnSeoRuns() {
		service.blogSeo = mock(IfChannelBlogSeoService.class);
		service.checkSigninsDue();
		service.checkSigninsDue();
		verify(service.blogSeo, times(1)).runDue(NOW);
	}

	@Test
	void aFailedLookDoesNotStopTheTick() {
		when(dao.findSigninsDue(any())).thenThrow(new IllegalStateException("database away"));
		service.checkSigninsDue();
		verify(dao, never()).saveSigninCheck(any(), any(), any());
	}

	@Test
	void googlesScopesBecomeTheAppsWords() {
		assertEquals("upload manage", VideoChannelServiceImple.rights(UPLOAD_AND_MANAGE));
		assertEquals("upload", VideoChannelServiceImple.rights("https://www.googleapis.com/auth/youtube.upload  https://www.googleapis.com/auth/youtube.upload"));
		assertEquals("upload manage numbers", VideoChannelServiceImple.rights("https://www.googleapis.com/auth/yt-analytics.readonly https://www.googleapis.com/auth/youtube"));
		assertEquals("", VideoChannelServiceImple.rights("https://www.googleapis.com/auth/gmail.readonly"));
		assertNull(VideoChannelServiceImple.rights(" "));
		assertNull(VideoChannelServiceImple.rights(null));
	}

	@Test
	void theListIsForAdminsOnly() {
		doThrow(new KarthiException(BaseError.INVALID_REQUEST)).when(context).requireMenu("video-ideas");
		assertThrows(KarthiException.class, () -> service.list());
		assertThrows(KarthiException.class, () -> service.save(asked(null, "Tamil Kitchen")));
		verifyNoInteractions(dao);
	}

	@Test
	void theListReadsTheCardsFromToday() {
		VideoChannelsDto view = service.list();
		assertEquals(1, view.getChannels().size());
		assertNull(view.getNote());
		assertNull(view.getSavedId());
		verify(dao).findCards(null, TODAY);
	}

	@Test
	void aNewChannelIsStoredCleanedAndItsIdComesBack() {
		when(dao.insert(any(), any())).thenReturn(OTHER);
		VideoChannelDto request = asked(null, "  Tamil   Kitchen ");
		request.setTopic(" Home <b>cooking</b> ");
		request.setSearchWords(Arrays.asList(" Sambar  Recipe ", "sambar recipe", "dosa"));
		request.setLongDays(Arrays.asList(7, 2, 7));
		request.setLanguages(Arrays.asList("ta", "ta"));
		VideoChannelsDto view = service.save(request);
		assertEquals(OTHER, view.getSavedId());
		assertNull(view.getNote());
		ArgumentCaptor<VideoChannelDto> saved = ArgumentCaptor.forClass(VideoChannelDto.class);
		verify(dao).insert(any(), saved.capture());
		assertEquals("Tamil Kitchen", saved.getValue().getTitle());
		assertEquals("Home cooking", saved.getValue().getTopic());
		assertEquals(List.of("sambar recipe", "dosa"), saved.getValue().getSearchWords());
		assertEquals(List.of(2, 7), saved.getValue().getLongDays());
		assertEquals(List.of("ta"), saved.getValue().getLanguages());
		verify(dao, never()).update(any(), any());
	}

	@Test
	void aNameTheUserAlreadyHasIsNotSavedTwice() {
		VideoChannelsDto view = service.save(asked(null, "rupee basics"));
		assertEquals(VideoChannelServiceImple.NOTE_NAME_TAKEN, view.getNote());
		assertNull(view.getSavedId());
		verify(dao, never()).insert(any(), any());
	}

	@Test
	void aChannelKeepsItsOwnNameOnSave() {
		when(dao.update(any(), any())).thenReturn(true);
		VideoChannelDto request = asked(MINE, "Rupee Basics");
		request.setActive(false);
		VideoChannelsDto view = service.save(request);
		assertEquals(MINE, view.getSavedId());
		ArgumentCaptor<VideoChannelDto> saved = ArgumentCaptor.forClass(VideoChannelDto.class);
		verify(dao).update(any(), saved.capture());
		assertFalse(saved.getValue().isActive());
		verify(dao, never()).insert(any(), any());
	}

	@Test
	void anotherUsersChannelIsRefused() {
		assertThrows(KarthiException.class, () -> service.save(asked(OTHER, "Tamil Kitchen")));
		verify(dao, never()).update(any(), any());
	}

	@Test
	void theEleventhChannelIsNotAdded() {
		List<VideoChannelDto> ten = new ArrayList<>();
		for (int i = 0; i < VideoChannelServiceImple.CHANNELS_MAX; i++) {
			ten.add(stored(MINE.substring(0, 35) + i, "Channel " + i));
		}
		when(dao.findByUser(any())).thenReturn(ten);
		VideoChannelsDto view = service.save(asked(null, "One more"));
		assertEquals(VideoChannelServiceImple.NOTE_TOO_MANY, view.getNote());
		verify(dao, never()).insert(any(), any());
	}

	@Test
	void settingsThatAreNotValidAreRefused() {
		refused(request -> request.setTitle("  "));
		refused(request -> request.setTitle("x".repeat(81)));
		refused(request -> request.setTopic("x".repeat(201)));
		refused(request -> request.setDescriptionLine("x".repeat(201)));
		refused(request -> request.setLanguages(Collections.emptyList()));
		refused(request -> request.setLanguages(List.of("ta", "fr")));
		refused(request -> request.setLongTime("25:00"));
		refused(request -> request.setShortTime(null));
		refused(request -> request.setLongDays(Collections.emptyList()));
		refused(request -> request.setShortDays(List.of(0)));
		refused(request -> request.setShortDays(Arrays.asList(3, null)));
		refused(request -> request.setSearchWords(List.of("ppf; drop")));
		refused(request -> request.setSearchWords(List.of("a")));
		refused(request -> request.setId("not-an-id"));
		List<String> many = new ArrayList<>();
		for (int i = 0; i < 25; i++) {
			many.add("word " + i);
		}
		refused(request -> request.setSearchWords(many));
		verify(dao, never()).insert(any(), any());
		verify(dao, never()).update(any(), any());
	}

	@Test
	void aChannelThatWentAwayLeavesNoSavedId() {
		when(dao.update(any(), any())).thenReturn(false);
		assertNull(service.save(asked(MINE, "Rupee Basics")).getSavedId());
		assertTrue(service.save(asked(MINE, "Rupee Basics")).getChannels().size() == 1);
	}

	private void refused(Consumer<VideoChannelDto> change) {
		VideoChannelDto request = asked(null, "Tamil Kitchen");
		change.accept(request);
		assertThrows(KarthiException.class, () -> service.save(request));
	}

	@Test
	void focusCountriesAreKeptInOrderOnceEachAndAnUnknownOneIsRefused() {
		VideoChannelDto request = asked(null, "Scams");
		request.setSearchWords(List.of("online scams"));
		request.setCountries(List.of("US", "GB", "US"));
		service.save(request);
		ArgumentCaptor<VideoChannelDto> kept = ArgumentCaptor.forClass(VideoChannelDto.class);
		verify(dao).insert(any(), kept.capture());
		assertEquals(List.of("US", "GB"), kept.getValue().getCountries());
		request.setCountries(List.of("XX"));
		assertThrows(KarthiException.class, () -> service.save(request));
	}

	@Test
	void aChannelForOtherCountriesNeedsItsOwnSearchWords() {
		VideoChannelDto request = asked(null, "Scams");
		request.setCountries(List.of("US"));
		assertEquals(VideoChannelServiceImple.NOTE_COUNTRY_WORDS, service.save(request).getNote());
		verify(dao, never()).insert(any(), any());
	}

	private static VideoChannelDto asked(String id, String title) {
		VideoChannelDto channel = stored(id, title);
		channel.setTopic("Home cooking");
		channel.setDescriptionLine("Made at home.");
		return channel;
	}

	private static VideoChannelDto stored(String id, String title) {
		VideoChannelDto channel = new VideoChannelDto();
		channel.setId(id);
		channel.setTitle(title);
		channel.setLanguages(List.of("ta", "en"));
		channel.setLongDays(List.of(2, 5));
		channel.setShortDays(List.of(3, 6));
		channel.setLongTime("17:00");
		channel.setShortTime("18:00");
		channel.setActive(true);
		return channel;
	}
}
