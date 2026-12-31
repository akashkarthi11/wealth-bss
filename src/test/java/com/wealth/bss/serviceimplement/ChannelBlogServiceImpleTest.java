package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthChannelCountDao;
import com.wealth.bss.common.model.dao.IfWealthCommonConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthVideoBlogPostDao;
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao.BlogSignin;
import com.wealth.bss.common.model.entity.WealthCommonConnectionEntity;
import com.wealth.bss.common.utils.security.LoginRateLimiter;
import com.wealth.bss.config.BloggerClient;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.config.SearchConsoleClient;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.YoutubeClient;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.videoideas.VideoChannelConnectDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoChannelsDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// A channel's own blog. Every client, secret, code, token and blog here is made up; Google and Blogger are mocks.
class ChannelBlogServiceImpleTest {

	private static final String USER = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
	private static final String MINE = "11111111-1111-1111-1111-111111111111";
	private static final String NOT_MINE = "22222222-2222-2222-2222-222222222222";
	private static final String REDIRECT = "https://app.example/my-connections/gmail/callback";
	private static final Instant NOW = Instant.parse("2026-12-30T10:00:00Z");
	private static final BloggerClient.Blog NOTES = new BloggerClient.Blog("1234567890", "Digital notes", "http://Digital-Notes.blogspot.com");
	private static final BloggerClient.Blog OTHER = new BloggerClient.Blog("555", "Other blog", "https://other.blogspot.com/");

	private IfWealthVideoChannelDao dao;
	private IfWealthVideoBlogPostDao posts;
	private IfWealthChannelCountDao counts;
	private YoutubeClient google;
	private BloggerClient blogger;
	private LoginRateLimiter once;
	private ChannelBlogServiceImple service;
	private VideoChannelDto channel;
	private String sealed;
	private final SettingsCipher cipher = new SettingsCipher(Base64.getEncoder().encodeToString("0123456789abcdef".getBytes(StandardCharsets.UTF_8)));

	@BeforeEach
	void setUp() {
		RequestHeaderUtil.setUserId(USER);
		dao = mock(IfWealthVideoChannelDao.class);
		posts = mock(IfWealthVideoBlogPostDao.class);
		counts = mock(IfWealthChannelCountDao.class);
		google = mock(YoutubeClient.class);
		blogger = mock(BloggerClient.class);
		once = mock(LoginRateLimiter.class);
		IfWealthCommonConnectionDao commonDao = mock(IfWealthCommonConnectionDao.class);
		channel = new VideoChannelDto();
		channel.setId(MINE);
		channel.setTitle("Digital Intelligence");
		when(dao.findByUser(USER)).thenReturn(List.of(channel));
		when(dao.findCards(any(), any())).thenReturn(List.of(channel));
		WealthCommonConnectionEntity saved = new WealthCommonConnectionEntity();
		saved.setCredentialEnc(cipher.encrypt("{\"clientId\":\"made-up-client\",\"clientSecret\":\"made-up-secret\"}"));
		when(commonDao.find("youtube-app")).thenReturn(saved);
		when(once.attempt(anyString(), anyLong(), anyLong())).thenReturn(true);
		when(google.consentUrl(anyString(), anyString(), anyString(), anyString())).thenAnswer(call -> "https://google.example/page?scope=" + call.getArgument(3) + "&state=" + call.getArgument(2));
		when(google.exchange("made-up-client", "made-up-secret", REDIRECT, "made-up-code")).thenReturn(new YoutubeClient.Granted("made-up-refresh", "made-up-token", BloggerClient.SCOPE));
		when(google.access("made-up-client", "made-up-secret", "made-up-refresh")).thenReturn(new YoutubeClient.Access("made-up-token", BloggerClient.SCOPE));
		when(blogger.blogs("made-up-token")).thenReturn(List.of(NOTES));
		when(dao.saveBlogConnect(any(), any(), any(), anyBoolean())).thenReturn(true);
		when(dao.saveBlog(any(), any(), any(), any(), any())).thenReturn(true);
		sealed = cipher.encrypt("{\"clientId\":\"made-up-client\",\"clientSecret\":\"made-up-secret\",\"refreshToken\":\"made-up-refresh\"}");
		service = new ChannelBlogServiceImple(dao, posts, counts, mock(IfRequestContextService.class), cipher, google, blogger, commonDao, once, Clock.fixed(NOW, ZoneId.of("Asia/Kolkata")));
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.setUserId(null);
	}

	private static VideoChannelDto id(String id) {
		VideoChannelDto request = new VideoChannelDto();
		request.setId(id);
		return request;
	}

	private String state() {
		VideoChannelConnectDto request = new VideoChannelConnectDto();
		request.setId(MINE);
		request.setRedirectUri(REDIRECT);
		String url = service.connectUrl(request).getUrl();
		return url.substring(url.indexOf("&state=") + 7);
	}

	private VideoChannelsDto finish(String state) {
		VideoChannelConnectDto request = new VideoChannelConnectDto();
		request.setCode("made-up-code");
		request.setState(state);
		request.setRedirectUri(REDIRECT);
		return service.connectFinish(request);
	}

	private void kept(String blogId, boolean on) {
		when(dao.findBlogSignin(USER, MINE)).thenReturn(new BlogSignin(MINE, sealed, blogId, on));
	}

	@Test
	void theConnectAsksForTheBlogAndGoogleSearchAndMarksItsState() {
		VideoChannelConnectDto request = new VideoChannelConnectDto();
		request.setId(MINE);
		request.setRedirectUri(REDIRECT);
		String url = service.connectUrl(request).getUrl();
		assertTrue(url.contains("scope=https://www.googleapis.com/auth/blogger https://www.googleapis.com/auth/webmasters&state=blog."));
	}

	@Test
	void aChannelOfSomeoneElseIsRefused() {
		VideoChannelConnectDto request = new VideoChannelConnectDto();
		request.setId(NOT_MINE);
		request.setRedirectUri(REDIRECT);
		assertThrows(KarthiException.class, () -> service.connectUrl(request));
		assertThrows(KarthiException.class, () -> service.posts(id(NOT_MINE)));
	}

	@Test
	void theOnlyBlogOfTheAccountIsTakenWithAnHttpsAddress() {
		VideoChannelsDto view = finish(state());
		assertEquals("The blog is connected: Digital notes.", view.getNote());
		assertEquals(MINE, view.getSavedId());
		ArgumentCaptor<String> stored = ArgumentCaptor.forClass(String.class);
		verify(dao).saveBlogConnect(eq(USER), eq(MINE), stored.capture(), eq(false));
		assertTrue(cipher.decrypt(stored.getValue()).contains("made-up-refresh"));
		verify(dao).saveBlog(USER, MINE, "1234567890", "https://digital-notes.blogspot.com/", "Digital notes");
		// Google Search was not allowed in this connect; the blog is kept all the same.
		verify(dao).saveBlogSearch(MINE, false);
	}

	@Test
	void aConnectThatAllowsGoogleSearchIsMarked() {
		when(google.exchange("made-up-client", "made-up-secret", REDIRECT, "made-up-code"))
				.thenReturn(new YoutubeClient.Granted("made-up-refresh", "made-up-token", SearchConsoleClient.SCOPE + " " + BloggerClient.SCOPE));
		finish(state());
		verify(dao).saveBlogSearch(MINE, true);
	}

	@Test
	void severalBlogsAreOfferedAndNoneIsChosen() {
		when(blogger.blogs("made-up-token")).thenReturn(List.of(NOTES, OTHER));
		VideoChannelsDto view = finish(state());
		assertEquals(ChannelBlogServiceImple.NOTE_PICK, view.getNote());
		assertEquals(2, view.getBlogs().size());
		verify(dao, never()).saveBlog(any(), any(), any(), any(), any());
	}

	@Test
	void anAccountWithoutABlogKeepsTheSignIn() {
		when(blogger.blogs("made-up-token")).thenReturn(List.of());
		VideoChannelsDto view = finish(state());
		assertEquals(ChannelBlogServiceImple.NOTE_NO_BLOGS, view.getNote());
		assertTrue(view.getBlogs().isEmpty());
		verify(dao).saveBlogConnect(eq(USER), eq(MINE), anyString(), eq(false));
	}

	@Test
	void aBlogChosenBeforeStaysWhenTheAccountStillShowsIt() {
		channel.setBlogId("1234567890");
		channel.setBlogName("Digital notes");
		when(blogger.blogs("made-up-token")).thenReturn(List.of(NOTES, OTHER));
		assertEquals("The blog is connected: Digital notes.", finish(state()).getNote());
		verify(dao).saveBlogConnect(eq(USER), eq(MINE), anyString(), eq(true));
	}

	@Test
	void aStateIsUsedOnceAndAYoutubeStateIsNotABlogState() {
		String state = state();
		when(once.attempt(anyString(), anyLong(), anyLong())).thenReturn(false);
		assertEquals(VideoChannelServiceImple.NOTE_CONNECT_ENDED, finish(state).getNote());
		when(once.attempt(anyString(), anyLong(), anyLong())).thenReturn(true);
		assertEquals(VideoChannelServiceImple.NOTE_CONNECT_ENDED, finish("yt." + state.substring(5)).getNote());
		verify(dao, never()).saveBlogConnect(any(), any(), any(), anyBoolean());
	}

	@Test
	void nothingIsKeptWithoutTheBlogPermissionOrWhenTheApiIsOff() {
		when(google.exchange("made-up-client", "made-up-secret", REDIRECT, "made-up-code")).thenReturn(new YoutubeClient.Granted("made-up-refresh", "made-up-token", "openid"));
		VideoChannelsDto refused = finish(state());
		assertEquals(ChannelBlogServiceImple.NOTE_NO_RIGHT, refused.getNote());
		// Not read is not the same as none: the screen must not say the account has no blog.
		assertNull(refused.getBlogs());
		when(google.exchange("made-up-client", "made-up-secret", REDIRECT, "made-up-code")).thenReturn(new YoutubeClient.Granted("made-up-refresh", "made-up-token", BloggerClient.SCOPE));
		when(blogger.blogs("made-up-token")).thenThrow(new ExternalApiException(Code.CONFIG_ERROR, 403, "off"));
		assertEquals(ChannelBlogServiceImple.NOTE_API_OFF + ChannelBlogServiceImple.NOTE_NOT_KEPT, finish(state()).getNote());
		verify(dao, never()).saveBlogConnect(any(), any(), any(), anyBoolean());
	}

	@Test
	void aBlogIsChosenOnlyFromTheAccountsList() {
		kept(null, false);
		when(blogger.blogs("made-up-token")).thenReturn(List.of(NOTES, OTHER));
		VideoChannelDto request = id(MINE);
		request.setBlogId("999");
		assertEquals(ChannelBlogServiceImple.NOTE_NOT_LISTED, service.set(request).getNote());
		request.setBlogId("555");
		assertEquals("The blog is connected: Other blog.", service.set(request).getNote());
		verify(dao).saveBlog(USER, MINE, "555", "https://other.blogspot.com/", "Other blog");
		verify(dao, never()).setBlogOn(any(), any(), anyBoolean());
	}

	@Test
	void theSwitchTurnsOnAndOffButNotForTheLaptopsChannel() {
		VideoChannelDto on = id(MINE);
		on.setBlogOn(true);
		assertEquals(ChannelBlogServiceImple.NOTE_ON_NOT_READY, service.set(on).getNote());
		channel.setBlogSignin("ok");
		channel.setBlogId("1234567890");
		assertEquals(ChannelBlogServiceImple.NOTE_ON, service.set(on).getNote());
		assertEquals(ChannelBlogServiceImple.NOTE_OFF, service.set(id(MINE)).getNote());
		verify(dao).setBlogOn(USER, MINE, false);
		channel.setBlogLaptop(true);
		assertEquals(ChannelBlogServiceImple.NOTE_LAPTOP, service.set(on).getNote());
		verify(dao, org.mockito.Mockito.times(2)).setBlogOn(USER, MINE, true);
	}

	@Test
	void aCheckSaysWhatGoogleSays() {
		assertEquals(ChannelBlogServiceImple.NOTE_SIGNIN_NONE, service.check(id(MINE)).getNote());
		kept("1234567890", true);
		assertEquals(ChannelBlogServiceImple.NOTE_SIGNIN_OK, service.check(id(MINE)).getNote());
		verify(dao).saveBlogSigninCheck(MINE, "ok");
		when(google.access(any(), any(), any())).thenThrow(new ExternalApiException(Code.TIMEOUT, "slow"));
		assertEquals(VideoChannelServiceImple.NOTE_SIGNIN_UNSURE, service.check(id(MINE)).getNote());
		verify(dao, never()).saveBlogSigninCheck(MINE, "ended");
	}

	@Test
	void anEndedSignInIsSavedAsEndedAndGivesNoAccess() {
		kept("1234567890", true);
		when(google.access(any(), any(), any())).thenThrow(new ExternalApiException(Code.AUTH_REFUSED, 400, "ended"));
		assertEquals(ChannelBlogServiceImple.NOTE_SIGNIN_ENDED, service.check(id(MINE)).getNote());
		assertNull(service.access(USER, MINE));
		verify(dao, org.mockito.Mockito.times(2)).saveBlogSigninCheck(MINE, "ended");
	}

	@Test
	void accessCarriesTheTokenAndTheBlogWithoutShowingThem() {
		kept("1234567890", true);
		assertEquals("made-up-token", service.access(USER, MINE).token());
		assertEquals("1234567890", service.access(USER, MINE).blogId());
		assertEquals("Access", service.access(USER, MINE).toString());
	}

	@Test
	void theDailyLookCountsThePageViewsOfABlogThatIsOn() {
		when(dao.findBlogSigninsDue(any())).thenReturn(List.of(new BlogSignin(MINE, sealed, "1234567890", true), new BlogSignin(NOT_MINE, sealed, "555", false)));
		when(blogger.pageViews("made-up-token", "1234567890")).thenReturn(412L);
		when(posts.countOnline(MINE)).thenReturn(3);
		service.checkDue(NOW);
		verify(counts).saveBlog(MINE, LocalDate.of(2026, 12, 30), 3, 412L);
		verify(dao).saveBlogSigninCheck(MINE, "ok");
		verify(dao).saveBlogSigninCheck(NOT_MINE, "ok");
		verify(blogger, never()).pageViews("made-up-token", "555");
	}

	@Test
	void aCountBloggerDidNotGiveIsTriedAgainAtTheNextLook() {
		when(dao.findBlogSigninsDue(any())).thenReturn(List.of(new BlogSignin(MINE, sealed, "1234567890", true)));
		when(blogger.pageViews("made-up-token", "1234567890")).thenThrow(new ExternalApiException(Code.REMOTE_ERROR, 500, "down"));
		service.checkDue(NOW);
		verify(counts, never()).saveBlog(any(), any(), org.mockito.ArgumentMatchers.anyInt(), anyLong());
		verify(dao, never()).saveBlogSigninCheck(any(), any());
	}

	@Test
	void forgettingSaysWhatWasThere() {
		when(dao.clearBlog(USER, MINE)).thenReturn(true, false);
		assertEquals(ChannelBlogServiceImple.NOTE_FORGOTTEN, service.forget(id(MINE)).getNote());
		assertEquals(ChannelBlogServiceImple.NOTE_SIGNIN_NONE, service.forget(id(MINE)).getNote());
	}
}
