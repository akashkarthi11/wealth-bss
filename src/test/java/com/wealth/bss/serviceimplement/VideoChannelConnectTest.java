package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthCommonConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.common.model.entity.WealthCommonConnectionEntity;
import com.wealth.bss.common.utils.security.LoginRateLimiter;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.YoutubeClient;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.videoideas.VideoChannelConnectDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoChannelsDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// Connect with Google for a channel. Every client, secret, code, token and id here is made up; Google is a mock.
class VideoChannelConnectTest {

	private static final String USER = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
	private static final String OTHER_USER = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";
	private static final String MINE = "11111111-1111-1111-1111-111111111111";
	private static final String NOT_MINE = "22222222-2222-2222-2222-222222222222";
	private static final String REDIRECT = "https://app.example/my-connections/gmail/callback";
	private static final String YT = "UCmadeupchannel000000001";
	private static final String YT_OTHER = "UCmadeupchannel000000002";
	private static final String ALL = "https://www.googleapis.com/auth/youtube.upload https://www.googleapis.com/auth/youtube.force-ssl https://www.googleapis.com/auth/yt-analytics.readonly";
	private static final Instant NOW = Instant.parse("2026-12-28T10:00:00Z");

	private IfWealthVideoChannelDao dao;
	private IfRequestContextService context;
	private YoutubeClient youtube;
	private IfWealthCommonConnectionDao commonDao;
	private LoginRateLimiter once;
	private VideoChannelServiceImple service;
	private VideoChannelDto channel;
	private final SettingsCipher cipher = new SettingsCipher(Base64.getEncoder().encodeToString("0123456789abcdef".getBytes(StandardCharsets.UTF_8)));

	@BeforeEach
	void setUp() {
		RequestHeaderUtil.setUserId(USER);
		dao = mock(IfWealthVideoChannelDao.class);
		context = mock(IfRequestContextService.class);
		youtube = mock(YoutubeClient.class);
		commonDao = mock(IfWealthCommonConnectionDao.class);
		once = mock(LoginRateLimiter.class);
		channel = new VideoChannelDto();
		channel.setId(MINE);
		channel.setTitle("Digital Intelligence");
		when(dao.findByUser(USER)).thenReturn(List.of(channel));
		when(dao.findCards(any(), any())).thenReturn(List.of(channel));
		WealthCommonConnectionEntity saved = new WealthCommonConnectionEntity();
		saved.setCredentialEnc(cipher.encrypt("{\"clientId\":\"made-up-client\",\"clientSecret\":\"made-up-secret\",\"statementDays\":\"45\"}"));
		when(commonDao.find("gmail")).thenReturn(saved);
		when(once.attempt(anyString(), anyLong(), anyLong())).thenReturn(true);
		when(youtube.consentUrl(anyString(), anyString(), anyString())).thenAnswer(call -> "https://google.example/page?state=" + call.getArgument(2));
		when(youtube.exchange("made-up-client", "made-up-secret", REDIRECT, "made-up-code")).thenReturn(new YoutubeClient.Granted("made-up-refresh", "made-up-token", ALL));
		when(youtube.ownChannel("made-up-token")).thenReturn(new YoutubeClient.OwnChannel(YT, "Digital Intelligence"));
		when(dao.saveConnect(any(), any(), any(), any(), any())).thenReturn(true);
		service = at(NOW, cipher);
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.setUserId(null);
	}

	private VideoChannelServiceImple at(Instant now, SettingsCipher with) {
		return new VideoChannelServiceImple(dao, context, with, youtube, commonDao, once, Clock.fixed(now, ZoneId.of("Asia/Kolkata")), Runnable::run);
	}

	private static VideoChannelConnectDto start(String id, String redirect) {
		VideoChannelConnectDto request = new VideoChannelConnectDto();
		request.setId(id);
		request.setRedirectUri(redirect);
		return request;
	}

	private static VideoChannelConnectDto back(String code, String state) {
		VideoChannelConnectDto request = new VideoChannelConnectDto();
		request.setCode(code);
		request.setState(state);
		request.setRedirectUri(REDIRECT);
		return request;
	}

	// A state as the start makes it for the signed-in user.
	private String state() {
		String url = service.connectYoutubeUrl(start(MINE, REDIRECT)).getUrl();
		return url.substring(url.indexOf("state=") + "state=".length());
	}

	@Test
	void theStartGivesGooglesPageWithAStateOnlyThisServerCanRead() {
		VideoChannelConnectDto answer = service.connectYoutubeUrl(start(MINE, REDIRECT));

		assertNull(answer.getNote());
		assertEquals(MINE, answer.getId());
		ArgumentCaptor<String> state = ArgumentCaptor.forClass(String.class);
		verify(youtube).consentUrl(eq("made-up-client"), eq(REDIRECT), state.capture());
		assertTrue(state.getValue().startsWith("yt."));
		String[] parts = cipher.decrypt(state.getValue().substring(3)).split("\\|");
		assertEquals(5, parts.length);
		assertEquals("yt", parts[0]);
		assertEquals(USER, parts[1]);
		assertEquals(MINE, parts[2]);
		assertEquals(NOW.plusSeconds(600).toEpochMilli(), Long.parseLong(parts[3]));
		assertTrue(parts[4].length() >= 20);
		assertFalse(answer.getUrl().contains("made-up-secret"));
		// Each start has its own one-time word.
		assertFalse(state().equals(state()));
	}

	@Test
	void theStartIsOnlyForAnAdminsOwnChannelAndTheAppsReturnAddress() {
		assertEquals(BaseError.INVALID_REQUEST, assertThrows(KarthiException.class, () -> service.connectYoutubeUrl(start(NOT_MINE, REDIRECT))).getMessage());
		assertEquals(BaseError.INVALID_REQUEST, assertThrows(KarthiException.class, () -> service.connectYoutubeUrl(null)).getMessage());
		for (String bad : new String[] { null, "", "http://app.example/my-connections/gmail/callback", "https://app.example/other", "https://app.example/my-connections/gmail/callback?x=1",
				"https://app.example/my-connections/gmail/callback#x", "https://u:p@app.example/my-connections/gmail/callback", "not an address" }) {
			assertEquals(BaseError.INVALID_REQUEST, assertThrows(KarthiException.class, () -> service.connectYoutubeUrl(start(MINE, bad))).getMessage());
		}
		assertTrue(service.connectYoutubeUrl(start(MINE, "http://localhost:3000/my-connections/gmail/callback")).getUrl().startsWith("https://google.example/"));
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireMenu("video-ideas");
		assertEquals(BaseError.ADMIN_ONLY_ACTION, assertThrows(KarthiException.class, () -> service.connectYoutubeUrl(start(MINE, REDIRECT))).getMessage());
		assertEquals(BaseError.ADMIN_ONLY_ACTION, assertThrows(KarthiException.class, () -> service.connectYoutubeFinish(back("made-up-code", "yt.x"))).getMessage());
	}

	@Test
	void withoutASavedGoogleClientOrTheSettingsKeyTheStartSaysSo() {
		when(commonDao.find("gmail")).thenReturn(null);
		VideoChannelConnectDto none = service.connectYoutubeUrl(start(MINE, REDIRECT));
		assertEquals(VideoChannelServiceImple.NOTE_CONNECT_NOT_SET_UP, none.getNote());
		assertNull(none.getUrl());

		WealthCommonConnectionEntity half = new WealthCommonConnectionEntity();
		half.setCredentialEnc(cipher.encrypt("{\"clientId\":\"made-up-client\"}"));
		when(commonDao.find("gmail")).thenReturn(half);
		assertEquals(VideoChannelServiceImple.NOTE_CONNECT_NOT_SET_UP, service.connectYoutubeUrl(start(MINE, REDIRECT)).getNote());

		assertEquals(VideoChannelServiceImple.NOTE_CONNECT_NO_KEY, at(NOW, new SettingsCipher("")).connectYoutubeUrl(start(MINE, REDIRECT)).getNote());
		verify(youtube, never()).consentUrl(any(), any(), any());
	}

	@Test
	void youtubesOwnGoogleClientIsUsedBeforeTheOneOfGmail() {
		WealthCommonConnectionEntity own = new WealthCommonConnectionEntity();
		own.setCredentialEnc(cipher.encrypt("{\"clientId\":\"made-up-youtube-client\",\"clientSecret\":\"made-up-youtube-secret\"}"));
		when(commonDao.find("youtube-app")).thenReturn(own);
		assertNull(service.connectYoutubeUrl(start(MINE, REDIRECT)).getNote());
		verify(youtube).consentUrl(eq("made-up-youtube-client"), eq(REDIRECT), anyString());

		// A row that is not a full client is passed over: the client Gmail uses is taken.
		WealthCommonConnectionEntity half = new WealthCommonConnectionEntity();
		half.setCredentialEnc(cipher.encrypt("{\"clientId\":\"made-up-youtube-client\"}"));
		when(commonDao.find("youtube-app")).thenReturn(half);
		service.connectYoutubeUrl(start(MINE, REDIRECT));
		verify(youtube).consentUrl(eq("made-up-client"), eq(REDIRECT), anyString());
	}

	@Test
	void aFinishedConnectKeepsTheSigninSealedFillsTheYouTubeIdAndSaysWhichChannel() {
		VideoChannelsDto view = service.connectYoutubeFinish(back("made-up-code", state()));

		assertEquals(MINE, view.getSavedId());
		assertEquals("YouTube is connected: Digital Intelligence.", view.getNote());
		ArgumentCaptor<String> sealed = ArgumentCaptor.forClass(String.class);
		verify(dao).saveConnect(eq(USER), eq(MINE), eq(YT), sealed.capture(), eq("upload manage numbers"));
		// Exactly the form the daily check and the upload calls read.
		assertEquals("{\"clientId\":\"made-up-client\",\"clientSecret\":\"made-up-secret\",\"refreshToken\":\"made-up-refresh\"}", cipher.decrypt(sealed.getValue()));
		for (String secret : List.of("made-up-secret", "made-up-refresh", "made-up-token", "made-up-code")) {
			assertFalse(view.getNote().contains(secret));
		}
	}

	@Test
	void aChannelThatAlreadyHasThisYouTubeIdIsConnectedAgain() {
		channel.setYoutubeChannelId(YT);
		assertEquals(MINE, service.connectYoutubeFinish(back("made-up-code", state())).getSavedId());
		verify(dao).saveConnect(eq(USER), eq(MINE), eq(YT), anyString(), eq("upload manage numbers"));
	}

	@Test
	void aSigninOfAnotherYouTubeChannelIsRefusedAndNothingIsKept() {
		channel.setYoutubeChannelId(YT_OTHER);
		when(youtube.ownChannel("made-up-token")).thenReturn(new YoutubeClient.OwnChannel(YT, "Some\u0000 other\nchannel"));
		VideoChannelsDto view = service.connectYoutubeFinish(back("made-up-code", state()));
		assertNull(view.getSavedId());
		assertEquals("This sign-in is for another YouTube channel (Some  other channel). Nothing was kept. Start again and choose the account of this channel.", view.getNote());
		verify(dao, never()).saveConnect(any(), any(), any(), any(), any());
	}

	@Test
	void aYouTubeChannelAnotherChannelOfTheAppHoldsIsRefused() {
		when(dao.saveConnect(any(), any(), any(), any(), any())).thenReturn(false);
		VideoChannelsDto view = service.connectYoutubeFinish(back("made-up-code", state()));
		assertNull(view.getSavedId());
		assertEquals(VideoChannelServiceImple.NOTE_CONNECT_TAKEN, view.getNote());
	}

	@Test
	void withoutALastingSigninTheUploadRightOrAChannelNothingIsKept() {
		when(youtube.exchange(any(), any(), any(), any())).thenReturn(new YoutubeClient.Granted("", "made-up-token", ALL));
		assertEquals(VideoChannelServiceImple.NOTE_CONNECT_NO_KEEP, service.connectYoutubeFinish(back("made-up-code", state())).getNote());

		when(youtube.exchange(any(), any(), any(), any())).thenReturn(new YoutubeClient.Granted("made-up-refresh", "made-up-token", "https://www.googleapis.com/auth/yt-analytics.readonly"));
		assertEquals(VideoChannelServiceImple.NOTE_CONNECT_NO_UPLOAD, service.connectYoutubeFinish(back("made-up-code", state())).getNote());
		when(youtube.exchange(any(), any(), any(), any())).thenReturn(new YoutubeClient.Granted("made-up-refresh", "made-up-token", ""));
		assertEquals(VideoChannelServiceImple.NOTE_CONNECT_NO_UPLOAD, service.connectYoutubeFinish(back("made-up-code", state())).getNote());
		verify(youtube, never()).ownChannel(any());

		when(youtube.exchange(any(), any(), any(), any())).thenReturn(new YoutubeClient.Granted("made-up-refresh", "made-up-token", ALL));
		when(youtube.ownChannel("made-up-token")).thenReturn(null);
		assertEquals(VideoChannelServiceImple.NOTE_CONNECT_NO_CHANNEL, service.connectYoutubeFinish(back("made-up-code", state())).getNote());
		when(youtube.ownChannel("made-up-token")).thenReturn(new YoutubeClient.OwnChannel("not-a-channel-id", "Odd"));
		assertEquals(VideoChannelServiceImple.NOTE_CONNECT_NO_CHANNEL, service.connectYoutubeFinish(back("made-up-code", state())).getNote());

		verify(dao, never()).saveConnect(any(), any(), any(), any(), any());
	}

	@Test
	void theUploadRightAloneIsEnoughAndOnlyTheRightsGivenAreSaved() {
		when(youtube.exchange(any(), any(), any(), any())).thenReturn(new YoutubeClient.Granted("made-up-refresh", "made-up-token", "https://www.googleapis.com/auth/youtube.upload"));
		assertEquals(MINE, service.connectYoutubeFinish(back("made-up-code", state())).getSavedId());
		verify(dao).saveConnect(eq(USER), eq(MINE), eq(YT), anyString(), eq("upload"));
	}

	@Test
	void whatGoogleOrYouTubeRefusesIsSaidInPlainWordsAndNothingIsKept() {
		doThrow(new ExternalApiException(Code.REFUSED, 400, "Google answered HTTP 400 to the YouTube connect")).when(youtube).exchange(any(), any(), any(), any());
		assertEquals(VideoChannelServiceImple.NOTE_CONNECT_GOOGLE, service.connectYoutubeFinish(back("made-up-code", state())).getNote());
		for (Code code : List.of(Code.SLOW_DOWN, Code.TIMEOUT, Code.UNREACHABLE, Code.REMOTE_ERROR)) {
			doThrow(new ExternalApiException(code, "not now")).when(youtube).exchange(any(), any(), any(), any());
			assertEquals(VideoChannelServiceImple.NOTE_CONNECT_UNSURE, service.connectYoutubeFinish(back("made-up-code", state())).getNote());
		}
		verify(youtube, never()).ownChannel(any());
	}

	@Test
	void whenYouTubeDoesNotNameTheChannelNothingIsKept() {
		doThrow(new ExternalApiException(Code.CONFIG_ERROR, 403, "off")).when(youtube).ownChannel(any());
		assertEquals(VideoChannelServiceImple.NOTE_CONNECT_API_OFF, service.connectYoutubeFinish(back("made-up-code", state())).getNote());
		doThrow(new ExternalApiException(Code.SLOW_DOWN, 403, "limit")).when(youtube).ownChannel(any());
		assertEquals(VideoChannelServiceImple.NOTE_CONNECT_UNSURE, service.connectYoutubeFinish(back("made-up-code", state())).getNote());
		for (Code code : List.of(Code.REFUSED, Code.AUTH_REFUSED, Code.MAPPING_FAILED)) {
			doThrow(new ExternalApiException(code, 403, "refused")).when(youtube).ownChannel(any());
			assertEquals(VideoChannelServiceImple.NOTE_CONNECT_YOUTUBE, service.connectYoutubeFinish(back("made-up-code", state())).getNote());
		}
		verify(dao, never()).saveConnect(any(), any(), any(), any(), any());
	}

	@Test
	void aStateWorksOnce() {
		String state = state();
		assertEquals(MINE, service.connectYoutubeFinish(back("made-up-code", state)).getSavedId());
		ArgumentCaptor<String> word = ArgumentCaptor.forClass(String.class);
		verify(once).attempt(word.capture(), eq(1L), eq(600L));
		assertTrue(word.getValue().startsWith("ytconnect:"));

		// The counter says this word was used: Google is not asked again.
		when(once.attempt(anyString(), anyLong(), anyLong())).thenReturn(false);
		VideoChannelsDto again = service.connectYoutubeFinish(back("made-up-code", state));
		assertNull(again.getSavedId());
		assertEquals(VideoChannelServiceImple.NOTE_CONNECT_ENDED, again.getNote());
		verify(youtube, times(1)).exchange(any(), any(), any(), any());
		verify(dao, times(1)).saveConnect(any(), any(), any(), any(), any());
	}

	@Test
	void aStateThatEndedIsAnotherUsersOrWasNotMadeHereIsRefusedBeforeGoogleIsAsked() {
		String good = state();
		// Ten minutes and a second later.
		assertEquals(VideoChannelServiceImple.NOTE_CONNECT_ENDED, at(NOW.plusSeconds(601), cipher).connectYoutubeFinish(back("made-up-code", good)).getNote());

		RequestHeaderUtil.setUserId(OTHER_USER);
		when(dao.findByUser(OTHER_USER)).thenReturn(List.of(channel));
		assertEquals(VideoChannelServiceImple.NOTE_CONNECT_ENDED, service.connectYoutubeFinish(back("made-up-code", good)).getNote());
		RequestHeaderUtil.setUserId(USER);

		String gmailState = cipher.encrypt(USER + "|" + NOW.plusSeconds(600).toEpochMilli());
		String noMark = "yt." + cipher.encrypt(String.join("|", "gm", USER, MINE, String.valueOf(NOW.plusSeconds(600).toEpochMilli()), "word"));
		String badTime = "yt." + cipher.encrypt(String.join("|", "yt", USER, MINE, "soon", "word"));
		String otherKey = "yt." + new SettingsCipher(Base64.getEncoder().encodeToString("fedcba9876543210".getBytes(StandardCharsets.UTF_8))).encrypt(String.join("|", "yt", USER, MINE, "9999999999999", "word"));
		for (String bad : List.of(gmailState, "yt." + gmailState, good.substring(3), noMark, badTime, otherKey, "yt.", "yt.not-base64!", good + "x")) {
			assertEquals(VideoChannelServiceImple.NOTE_CONNECT_ENDED, service.connectYoutubeFinish(back("made-up-code", bad)).getNote());
		}

		// A channel that is no longer the user's.
		when(dao.findByUser(USER)).thenReturn(List.of());
		assertEquals(VideoChannelServiceImple.NOTE_CONNECT_ENDED, service.connectYoutubeFinish(back("made-up-code", good)).getNote());

		verify(youtube, never()).exchange(any(), any(), any(), any());
		verifyNoInteractions(once);
		verify(dao, never()).saveConnect(any(), any(), any(), any(), any());
	}

	@Test
	void aFinishWithoutCodeStateOrTheAppsReturnAddressIsRefused() {
		String state = state();
		for (VideoChannelConnectDto bad : List.of(back(null, state), back(" ", state), back("made-up-code", null), back("made-up-code", ""), back("x".repeat(2001), state), back("made-up-code", "y".repeat(2001)))) {
			assertEquals(BaseError.INVALID_REQUEST, assertThrows(KarthiException.class, () -> service.connectYoutubeFinish(bad)).getMessage());
		}
		assertEquals(BaseError.INVALID_REQUEST, assertThrows(KarthiException.class, () -> service.connectYoutubeFinish(null)).getMessage());
		VideoChannelConnectDto elsewhere = back("made-up-code", state);
		elsewhere.setRedirectUri("https://app.example/elsewhere");
		assertEquals(BaseError.INVALID_REQUEST, assertThrows(KarthiException.class, () -> service.connectYoutubeFinish(elsewhere)).getMessage());
		verify(youtube, never()).exchange(any(), any(), any(), any());
	}

	@Test
	void theGoogleClientGoneBetweenStartAndFinishIsSaidAndNothingIsKept() {
		String state = state();
		when(commonDao.find("gmail")).thenReturn(null);
		assertEquals(VideoChannelServiceImple.NOTE_CONNECT_NOT_SET_UP, service.connectYoutubeFinish(back("made-up-code", state)).getNote());
		verify(youtube, never()).exchange(any(), any(), any(), any());
	}

	@Test
	void theOlderWayOfMakingTheServiceSaysConnectIsNotSetUp() {
		VideoChannelServiceImple older = new VideoChannelServiceImple(dao, context, cipher, youtube, Clock.fixed(NOW, ZoneId.of("Asia/Kolkata")), Runnable::run);
		assertEquals(VideoChannelServiceImple.NOTE_CONNECT_NOT_SET_UP, older.connectYoutubeUrl(start(MINE, REDIRECT)).getNote());
	}
}
