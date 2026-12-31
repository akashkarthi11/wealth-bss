package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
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
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao.BlogSeoDue;
import com.wealth.bss.config.BloggerClient;
import com.wealth.bss.config.BloggerClient.LivePost;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.config.SearchConsoleClient;
import com.wealth.bss.serviceinterface.IfChannelBlogService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.videoideas.ChannelBlogSeoDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// The app's own SEO for a channel's blog. Blogger and Google Search are mocks; every blog, post, id and token is made up.
class ChannelBlogSeoServiceImpleTest {

	private static final String USER = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
	private static final String CHANNEL = "11111111-1111-1111-1111-111111111111";
	private static final String OTHER = "22222222-2222-2222-2222-222222222222";
	private static final String BLOG = "1234567890";
	private static final String TOKEN = "made-up-blog-token";
	private static final String SITE = "https://digital-notes.blogspot.com/";
	private static final String TAMIL = "தமிழ்";
	private static final String GOOD = "<p>The short answer comes first.</p><iframe src=\"https://www.youtube.com/embed/abcDEF_123-\"></iframe>"
			+ "<h2>One</h2><p>Text.</p><h2>Two</h2><p>Text.</p><h2>Three</h2><p>Text.</p>";
	private static final String SOURCE = "<p><small>Source: the tax department's own page.</small></p>";
	// 07:10 in India.
	private static final Instant NOW = Instant.parse("2026-12-31T01:40:00Z");
	private static final String AT = "2026-12-31T07:10";

	private IfWealthVideoChannelDao dao;
	private IfChannelBlogService blog;
	private BloggerClient blogger;
	private SearchConsoleClient search;
	private IfRequestContextService context;
	private ChannelBlogSeoServiceImple service;
	private VideoChannelDto channel;
	private final List<Runnable> waiting = new ArrayList<>();

	@BeforeEach
	void setUp() {
		RequestHeaderUtil.setUserId(USER);
		dao = mock(IfWealthVideoChannelDao.class);
		blog = mock(IfChannelBlogService.class);
		blogger = mock(BloggerClient.class);
		search = mock(SearchConsoleClient.class);
		context = mock(IfRequestContextService.class);
		channel = new VideoChannelDto();
		channel.setId(CHANNEL);
		channel.setBlogOn(true);
		channel.setBlogSignin("ok");
		channel.setBlogId(BLOG);
		channel.setBlogUrl(SITE);
		channel.setBlogTopics(List.of("AI", "Careers", "Cybersecurity"));
		when(dao.findByUser(USER)).thenReturn(List.of(channel));
		when(blog.access(USER, CHANNEL)).thenReturn(new IfChannelBlogService.Access(TOKEN, BLOG));
		when(blogger.content(any(), any(), any(), any())).thenReturn("");
		service = with(Runnable::run);
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.setUserId(null);
	}

	private ChannelBlogSeoServiceImple with(Executor worker) {
		return new ChannelBlogSeoServiceImple(dao, blog, blogger, search, context, Clock.fixed(NOW, ZoneId.of("Asia/Kolkata")), worker);
	}

	private static LivePost post(String id, String body, String... labels) {
		return new LivePost(id, SITE + "2026/12/post-" + id + ".html", "Post " + id, body, List.of(labels));
	}

	private static List<String> urls(List<LivePost> posts) {
		return posts.stream().map(LivePost::url).toList();
	}

	private void online(LivePost... posts) {
		when(blogger.livePosts(TOKEN, BLOG)).thenReturn(List.of(posts));
	}

	private static VideoChannelDto asked(String id) {
		VideoChannelDto request = new VideoChannelDto();
		request.setId(id);
		return request;
	}

	@Test
	void googlesWordsSayListedOrNot() {
		assertTrue(ChannelBlogSeoServiceImple.listed("Submitted and indexed"));
		assertTrue(ChannelBlogSeoServiceImple.listed("Indexed, not submitted in sitemap"));
		assertFalse(ChannelBlogSeoServiceImple.listed("Crawled - currently not indexed"));
		assertFalse(ChannelBlogSeoServiceImple.listed("Discovered - currently not indexed"));
		assertFalse(ChannelBlogSeoServiceImple.listed("URL is unknown to Google"));
		assertFalse(ChannelBlogSeoServiceImple.listed("Excluded by 'noindex' tag"));
		assertFalse(ChannelBlogSeoServiceImple.listed(null));
	}

	@Test
	void theMainTopicIsTheFirstOneThatIsNotTheLanguageMark() {
		assertEquals("PF", ChannelBlogSeoServiceImple.topic(post("1", GOOD, TAMIL, "PF")));
		assertEquals(TAMIL, ChannelBlogSeoServiceImple.topic(post("1", GOOD, TAMIL)));
		assertEquals("", ChannelBlogSeoServiceImple.topic(post("1", GOOD)));
	}

	@Test
	void thePostAfterInTheRingComesFirstThenTheSameTopic() {
		LivePost a = post("1", GOOD, "Careers");
		LivePost b = post("2", GOOD, "Careers");
		LivePost c = post("3", GOOD, "Cybersecurity");
		LivePost d = post("4", GOOD, "AI");
		List<LivePost> live = List.of(a, b, c, d);
		// The ring by topic and address: d (AI), a, b (Careers), c (Cybersecurity).
		assertEquals(urls(List.of(b, c, d)), urls(ChannelBlogSeoServiceImple.readNext(a, live)));
		assertEquals(urls(List.of(c, a, d)), urls(ChannelBlogSeoServiceImple.readNext(b, live)));
		assertEquals(urls(List.of(d, a, b)), urls(ChannelBlogSeoServiceImple.readNext(c, live)));
	}

	@Test
	void aPostIsLinkedOnlyToItsOwnLanguageAndNeverTwice() {
		LivePost linking = post("1", GOOD + "<p>See <a href=\"" + SITE + "2026/12/post-2.html\">this</a>.</p>", "Careers");
		LivePost b = post("2", GOOD, "Careers");
		LivePost c = post("3", GOOD, "AI");
		LivePost tamilOne = post("7", GOOD, TAMIL, "PF");
		LivePost tamilTwo = post("8", GOOD, TAMIL, "PF");
		List<LivePost> live = List.of(linking, b, c, tamilOne, tamilTwo);
		assertEquals(urls(List.of(c)), urls(ChannelBlogSeoServiceImple.readNext(linking, live)));
		assertEquals(urls(List.of(tamilTwo)), urls(ChannelBlogSeoServiceImple.readNext(tamilOne, live)));
		assertTrue(ChannelBlogSeoServiceImple.withNext(tamilOne, live).contains("<h2>அடுத்து படிக்க</h2>"));
	}

	@Test
	void theBlockReplacesAnOlderOneAndStandsBeforeTheSourceLine() {
		String older = "<div class=\"rb-next\"><h2>Read next</h2><ul><li><a href=\"" + SITE + "2026/11/old.html\">Old</a></li></ul></div>\n\n";
		LivePost a = post("1", GOOD + older + SOURCE, "AI");
		LivePost b = new LivePost("2", SITE + "2026/12/post-2.html", "Tax & you <now>", GOOD, List.of("AI"));
		String wanted = ChannelBlogSeoServiceImple.withNext(a, List.of(a, b));
		assertEquals(GOOD + "<div class=\"rb-next\"><h2>Read next</h2><ul><li><a href=\"" + SITE + "2026/12/post-2.html\">Tax &amp; you &lt;now></a></li></ul></div>\n\n" + SOURCE, wanted);
		// Without a source line the block closes the post; a blog with one post gets none and loses an older one.
		assertTrue(ChannelBlogSeoServiceImple.withNext(b, List.of(a, b)).endsWith("post-1.html\">Post 1</a></li></ul></div>\n\n"));
		assertEquals(GOOD + SOURCE, ChannelBlogSeoServiceImple.withNext(a, List.of(a)));
	}

	@Test
	void twoTextsAreTheSameWhenWordsAndLinksAre() {
		assertTrue(ChannelBlogSeoServiceImple.same("<p>A &amp; B</p> <a href=\"http://x.example/1\">x</a>", "<p>A &amp; B</p>\n<a href=\"https://x.example/1\">x</a>\n"));
		assertFalse(ChannelBlogSeoServiceImple.same("<a href=\"https://x.example/1\">x</a>", "<a href=\"https://x.example/2\">x</a>"));
		assertFalse(ChannelBlogSeoServiceImple.same("<p>A</p>", "<p>B</p>"));
	}

	@Test
	void aGoodPostHasNothingToFix() {
		LivePost good = post("1", GOOD, "AI", "Careers");
		assertEquals(List.of(), ChannelBlogSeoServiceImple.faults(good, List.of(good), channel.getBlogTopics(), SITE, false));
	}

	@Test
	void everyPointThatNeedsNewTextIsNamed() {
		String body = "<h2>One</h2><p>Text with <a href=\"" + SITE + "2026/11/gone.html\">a link</a> and <a href=\"https://example.com/\">another</a>.</p>";
		LivePost bad = new LivePost("1", SITE + "2026/12/post-1.html", "x".repeat(71), body, List.of("AI", "Money"));
		assertEquals(List.of("The title has 71 letters, more than 70: Google cuts it in the results.", "The answer is not in the first lines, before the first heading.", "The post has 1 heading, fewer than 3.",
				"No video in the post.", "Links to a post that is not online: /2026/11/gone.html", "The topic \"Money\" is not one of this channel's topics."),
				ChannelBlogSeoServiceImple.faults(bad, List.of(bad), channel.getBlogTopics(), SITE, false));
	}

	@Test
	void topicsAreCheckedOnlyForAChannelThatHasAList() {
		LivePost none = post("1", GOOD);
		assertEquals(List.of("The post has no topic."), ChannelBlogSeoServiceImple.faults(none, List.of(none), channel.getBlogTopics(), SITE, false));
		assertEquals(List.of(), ChannelBlogSeoServiceImple.faults(post("1", GOOD, "Anything"), List.of(none), List.of(), SITE, false));
	}

	@Test
	void aBlogInTwoLanguagesNeedsALinkToTheOtherOne() {
		LivePost tamil = post("7", GOOD, TAMIL, "AI");
		LivePost english = post("1", GOOD, "AI");
		LivePost linked = post("2", GOOD + "<p><a href=\"" + tamil.url() + "\">தமிழில்</a></p>", "AI");
		List<LivePost> live = List.of(tamil, english, linked);
		List<String> topics = List.of("AI", TAMIL);
		assertEquals(List.of("No link to a Tamil version of this post."), ChannelBlogSeoServiceImple.faults(english, live, topics, SITE, true));
		assertEquals(List.of("No link to the English version of this post."), ChannelBlogSeoServiceImple.faults(tamil, live, topics, SITE, true));
		assertEquals(List.of(), ChannelBlogSeoServiceImple.faults(linked, live, topics, SITE, true));
	}

	@Test
	void theBlogsAddressIsMadeTheOneGoogleKnows() {
		assertEquals(SITE, ChannelBlogSeoServiceImple.site("http://digital-notes.blogspot.com"));
		assertEquals(SITE, ChannelBlogSeoServiceImple.site(SITE));
		assertEquals("", ChannelBlogSeoServiceImple.site(null));
	}

	@Test
	void aRunWritesOnlyThePostsWhoseLinksAreNotTheOnesWanted() {
		LivePost a = post("1", GOOD, "AI");
		LivePost b = post("2", GOOD, "AI");
		LivePost c = post("3", GOOD, "Careers");
		LivePost done = new LivePost(a.id(), a.url(), a.title(), ChannelBlogSeoServiceImple.withNext(a, List.of(a, b, c)), a.labels());
		online(done, b, c);
		ChannelBlogSeoDto seo = service.runOne(USER, channel);
		verify(blogger, never()).content(any(), any(), eq("1"), any());
		verify(blogger).content(eq(TOKEN), eq(BLOG), eq("2"), anyString());
		verify(blogger).content(eq(TOKEN), eq(BLOG), eq("3"), anyString());
		assertTrue(seo.isOk());
		assertEquals(AT, seo.getRanAt());
		assertEquals(3, seo.getOnline());
		assertEquals(3, seo.getLinked());
		assertEquals(List.of(), seo.getToFix());
		assertNull(seo.getNote());
	}

	@Test
	void aRunWritesAtMostTwentyFivePostsAndLeavesAPostBloggerRefuses() {
		LivePost[] many = new LivePost[30];
		for (int i = 0; i < many.length; i++) {
			many[i] = post(String.valueOf(100 + i), GOOD, "AI");
		}
		online(many);
		when(blogger.content(any(), any(), eq("100"), any())).thenThrow(new ExternalApiException(Code.REMOTE_ERROR, 500, "away"));
		ChannelBlogSeoDto seo = service.runOne(USER, channel);
		verify(blogger, times(25)).content(any(), any(), any(), any());
		assertTrue(seo.isOk());
		assertEquals(30, seo.getOnline());
		assertEquals(24, seo.getLinked());
	}

	@Test
	void theTextBloggerKeepsIsTheOneLookedAt() {
		LivePost a = post("1", GOOD, "AI");
		LivePost b = post("2", GOOD, "AI");
		online(a, b);
		// Blogger answers a text without the block: the post is then not counted as linked.
		when(blogger.content(any(), any(), eq("1"), any())).thenReturn(GOOD);
		assertEquals(1, service.runOne(USER, channel).getLinked());
	}

	@Test
	void whatNeedsNewTextIsListedWithThePost() {
		LivePost bad = post("1", "<p>Answer.</p><h2>One</h2><h2>Two</h2><h2>Three</h2>", "AI");
		online(bad);
		ChannelBlogSeoDto seo = service.runOne(USER, channel);
		assertEquals(1, seo.getToFix().size());
		assertEquals("Post 1", seo.getToFix().get(0).getTitle());
		assertEquals(bad.url(), seo.getToFix().get(0).getUrl());
		assertEquals("No video in the post.", seo.getToFix().get(0).getPoint());
	}

	@Test
	void whenBloggerCannotBeReadTheFiguresOfTheRunBeforeStay() {
		ChannelBlogSeoDto before = new ChannelBlogSeoDto();
		before.setOk(true);
		before.setOnline(4);
		before.setListed(3);
		channel.setBlogSeo(before);
		when(blogger.livePosts(TOKEN, BLOG)).thenThrow(new ExternalApiException(Code.REMOTE_ERROR, 500, "away"));
		ChannelBlogSeoDto seo = service.runOne(USER, channel);
		assertFalse(seo.isOk());
		assertEquals(ChannelBlogSeoServiceImple.NOTE_BLOGGER, seo.getNote());
		assertEquals(AT, seo.getRanAt());
		assertEquals(4, seo.getOnline());
		assertEquals(3, seo.getListed());
		doThrow(new ExternalApiException(Code.CONFIG_ERROR, 403, "off")).when(blogger).livePosts(TOKEN, BLOG);
		assertEquals(ChannelBlogSeoServiceImple.NOTE_BLOGGER_OFF, service.runOne(USER, channel).getNote());
		when(blog.access(USER, CHANNEL)).thenReturn(null);
		assertEquals(ChannelBlogSeoServiceImple.NOTE_SIGNIN, service.runOne(USER, channel).getNote());
		when(blog.access(USER, CHANNEL)).thenThrow(new ExternalApiException(Code.AUTH_REFUSED, 400, "over"));
		assertEquals(ChannelBlogSeoServiceImple.NOTE_SIGNIN, service.runOne(USER, channel).getNote());
		verifyNoInteractions(search);
		verify(blogger, never()).content(any(), any(), any(), any());
	}

	@Test
	void googleIsNotAskedWithoutThePermission() {
		online(post("1", GOOD, "AI"));
		ChannelBlogSeoDto seo = service.runOne(USER, channel);
		assertEquals(ChannelBlogSeoServiceImple.NOTE_NO_SEARCH, seo.getGoogleNote());
		assertTrue(seo.isOk());
		verifyNoInteractions(search);
	}

	@Test
	void theSitemapIsSentAndEachPostAskedAbout() {
		channel.setBlogSearch(true);
		LivePost a = post("1", GOOD, "AI");
		LivePost b = post("2", GOOD, "AI");
		online(a, b);
		when(search.coverage(TOKEN, SITE, a.url())).thenReturn("Submitted and indexed");
		when(search.coverage(TOKEN, SITE, b.url())).thenReturn("Discovered - currently not indexed");
		ChannelBlogSeoDto seo = service.runOne(USER, channel);
		verify(search).sendSitemap(TOKEN, SITE, SITE + "sitemap.xml");
		assertEquals(AT, seo.getSitemapAt());
		assertEquals(2, seo.getAsked());
		assertEquals(1, seo.getListed());
		assertEquals(List.of(a.url()), seo.getListedUrls());
		assertNull(seo.getGoogleNote());
	}

	@Test
	void googlesRefusalsAreToldApartAndTheBlogPartStillCounts() {
		channel.setBlogSearch(true);
		online(post("1", GOOD, "AI"), post("2", GOOD, "AI"));
		doThrow(new ExternalApiException(Code.CONFIG_ERROR, 403, "off")).when(search).sendSitemap(any(), any(), any());
		ChannelBlogSeoDto off = service.runOne(USER, channel);
		assertEquals(ChannelBlogSeoServiceImple.NOTE_SEARCH_OFF, off.getGoogleNote());
		assertNull(off.getSitemapAt());
		assertTrue(off.isOk());
		assertEquals(2, off.getLinked());
		doThrow(new ExternalApiException(Code.REFUSED, 403, "not yours")).when(search).sendSitemap(any(), any(), any());
		assertEquals(ChannelBlogSeoServiceImple.NOTE_SEARCH_REFUSED, service.runOne(USER, channel).getGoogleNote());
		doThrow(new ExternalApiException(Code.SLOW_DOWN, 429, "later")).when(search).sendSitemap(any(), any(), any());
		assertEquals(ChannelBlogSeoServiceImple.NOTE_SEARCH_LATER, service.runOne(USER, channel).getGoogleNote());
	}

	@Test
	void aPostNotAskedAboutKeepsWhatTheRunBeforeKnew() {
		channel.setBlogSearch(true);
		LivePost a = post("1", GOOD, "AI");
		LivePost b = post("2", GOOD, "AI");
		LivePost c = post("3", GOOD, "AI");
		online(a, b, c);
		ChannelBlogSeoDto before = new ChannelBlogSeoDto();
		before.setListedUrls(new ArrayList<>(List.of(b.url(), SITE + "2026/11/gone.html")));
		channel.setBlogSeo(before);
		when(search.coverage(TOKEN, SITE, a.url())).thenReturn("Submitted and indexed");
		when(search.coverage(TOKEN, SITE, b.url())).thenThrow(new ExternalApiException(Code.SLOW_DOWN, 429, "later"));
		ChannelBlogSeoDto seo = service.runOne(USER, channel);
		assertEquals(1, seo.getAsked());
		assertEquals(List.of(a.url(), b.url()), seo.getListedUrls());
		assertEquals(2, seo.getListed());
		assertEquals(ChannelBlogSeoServiceImple.NOTE_SEARCH_LATER, seo.getGoogleNote());
		assertEquals(AT, seo.getSitemapAt());
	}

	@Test
	void runNowStartsARunForAnOwnConnectedBlogAndSavesWhatItFound() {
		online(post("1", GOOD, "AI"));
		assertEquals(ChannelBlogSeoServiceImple.NOTE_STARTED, service.run(asked(CHANNEL)).getNote());
		ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
		verify(dao).saveBlogSeo(eq(CHANNEL), json.capture());
		assertTrue(json.getValue().contains("\"ok\":true"));
		assertTrue(json.getValue().contains("\"ranAt\":\"" + AT + "\""));
		assertFalse(json.getValue().contains(TOKEN));
	}

	@Test
	void runNowIsForAdminsAndOwnConnectedBlogsOnly() {
		assertThrows(KarthiException.class, () -> service.run(asked(OTHER)));
		channel.setBlogId(null);
		assertEquals(ChannelBlogSeoServiceImple.NOTE_NOT_CONNECTED, service.run(asked(CHANNEL)).getNote());
		channel.setBlogId(BLOG);
		channel.setBlogSignin("ended");
		assertEquals(ChannelBlogSeoServiceImple.NOTE_NOT_CONNECTED, service.run(asked(CHANNEL)).getNote());
		channel.setBlogSignin("ok");
		channel.setBlogOn(false);
		assertEquals(ChannelBlogSeoServiceImple.NOTE_OFF, service.run(asked(CHANNEL)).getNote());
		doThrow(new KarthiException(BaseError.INVALID_REQUEST)).when(context).requireMenu("video-ideas");
		assertThrows(KarthiException.class, () -> service.run(asked(CHANNEL)));
		verifyNoInteractions(blogger, search);
		verify(dao, never()).saveBlogSeo(any(), any());
	}

	@Test
	void theLaptopsChannelRunsWithItsSwitchOff() {
		channel.setBlogOn(false);
		channel.setBlogLaptop(true);
		online(post("1", GOOD, "AI"));
		assertEquals(ChannelBlogSeoServiceImple.NOTE_STARTED, service.run(asked(CHANNEL)).getNote());
		verify(dao).saveBlogSeo(eq(CHANNEL), anyString());
	}

	@Test
	void aSecondRunOfTheSameBlogWaitsForTheFirst() {
		online(post("1", GOOD, "AI"));
		ChannelBlogSeoServiceImple slow = with(waiting::add);
		assertEquals(ChannelBlogSeoServiceImple.NOTE_STARTED, slow.run(asked(CHANNEL)).getNote());
		assertEquals(ChannelBlogSeoServiceImple.NOTE_RUNNING, slow.run(asked(CHANNEL)).getNote());
		assertEquals(1, waiting.size());
		waiting.get(0).run();
		assertEquals(ChannelBlogSeoServiceImple.NOTE_STARTED, slow.run(asked(CHANNEL)).getNote());
		verify(dao, times(1)).saveBlogSeo(eq(CHANNEL), anyString());
	}

	@Test
	void theHourlyLookRunsEveryBlogThatIsDueAndOneFailureDoesNotStopTheRest() {
		VideoChannelDto other = new VideoChannelDto();
		other.setId(OTHER);
		other.setBlogSignin("ok");
		other.setBlogId(BLOG);
		other.setBlogUrl(SITE);
		when(dao.findByUser(USER)).thenReturn(List.of(channel, other));
		when(blog.access(USER, OTHER)).thenReturn(new IfChannelBlogService.Access(TOKEN, BLOG));
		when(dao.findBlogSeoDue(NOW.minus(Duration.ofHours(20)))).thenReturn(List.of(new BlogSeoDue(CHANNEL, USER), new BlogSeoDue(OTHER, USER), new BlogSeoDue("33333333-3333-3333-3333-333333333333", USER)));
		online(post("1", GOOD, "AI"));
		doThrow(new IllegalStateException("database away")).when(dao).saveBlogSeo(eq(CHANNEL), anyString());
		service.runDue(NOW);
		verify(dao).saveBlogSeo(eq(CHANNEL), anyString());
		verify(dao).saveBlogSeo(eq(OTHER), anyString());
		// The failed run left the channel free for the next look.
		service.runDue(NOW);
		verify(dao, times(2)).saveBlogSeo(eq(CHANNEL), anyString());
	}

	@Test
	void aLookThatCannotReadTheBlogsDueDoesNothing() {
		when(dao.findBlogSeoDue(any())).thenThrow(new IllegalStateException("database away"));
		service.runDue(NOW);
		verifyNoInteractions(blogger, search, blog);
	}
}
