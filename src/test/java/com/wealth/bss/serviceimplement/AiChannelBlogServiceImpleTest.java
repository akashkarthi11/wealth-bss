package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthVideoBlogPostDao;
import com.wealth.bss.common.model.dao.IfWealthVideoBlogPostDao.Row;
import com.wealth.bss.common.model.dao.IfWealthVideoUploadDao;
import com.wealth.bss.common.model.dao.IfWealthVideoUploadDao.Upload;
import com.wealth.bss.config.BloggerClient;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.config.YoutubeClient;
import com.wealth.bss.serviceinterface.IfAiUploadService.Caller;
import com.wealth.bss.serviceinterface.IfChannelBlogService;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;

// The blog calls of an AI key for a channel whose own blog is on. Blogger and YouTube are mocks; every id, token and address is made up.
class AiChannelBlogServiceImpleTest {

	private static final String USER = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
	private static final String CHANNEL = "11111111-1111-1111-1111-111111111111";
	private static final String IDEA = "33333333-3333-3333-3333-333333333333";
	private static final String UPLOAD = "44444444-4444-4444-4444-444444444444";
	private static final String ROW = "55555555-5555-5555-5555-555555555555";
	private static final String VIDEO = "abcDEF_123-";
	private static final String BLOG = "1234567890";
	private static final String POST = "987654321";
	private static final String URL = "https://digital-notes.blogspot.com/2026/12/protect-yourself-from-ai-scams.html";
	private static final String LINE = "Learn & stay safe with Digital Intelligence.";
	private static final String TITLE = "How to protect yourself from AI scams in India";
	private static final String HTML = "<p>To protect yourself from AI scams, check the caller and never share an OTP.</p>\n"
			+ "<iframe src=\"https://www.youtube.com/embed/" + VIDEO + "\" width=\"560\" height=\"315\"></iframe>\n<h2>How the scams work</h2><p>Text.</p><h2>What to do</h2><p>Text.</p><h2>Where to report</h2><p>Text.</p>";
	private static final Instant NOW = Instant.parse("2026-12-30T10:00:00Z");
	private static final Instant PUBLIC_AT = Instant.parse("2026-12-31T11:30:00Z");

	private IfChannelBlogService blog;
	private IfWealthVideoBlogPostDao posts;
	private IfWealthVideoUploadDao uploads;
	private BloggerClient blogger;
	private YoutubeClient youtube;
	private AiChannelBlogServiceImple service;
	private VideoChannelDto channel;

	@BeforeEach
	void setUp() {
		blog = mock(IfChannelBlogService.class);
		posts = mock(IfWealthVideoBlogPostDao.class);
		uploads = mock(IfWealthVideoUploadDao.class);
		blogger = mock(BloggerClient.class);
		youtube = mock(YoutubeClient.class);
		channel = new VideoChannelDto();
		channel.setId(CHANNEL);
		channel.setTitle("Digital Intelligence");
		channel.setDescriptionLine(LINE);
		channel.setBlogOn(true);
		channel.setBlogSignin("ok");
		channel.setBlogId(BLOG);
		channel.setYoutubeSignin("ok");
		channel.getYoutubeRights().addAll(List.of("upload", "manage"));
		when(uploads.findLive(IDEA)).thenReturn(upload("uploaded", PUBLIC_AT));
		when(blog.access(USER, CHANNEL)).thenReturn(new IfChannelBlogService.Access("made-up-blog-token", BLOG));
		when(blogger.draft(any(), any(), any(), any(), any())).thenReturn(new BloggerClient.Post(POST, null, null, "DRAFT"));
		when(blogger.schedule(any(), any(), any(), any())).thenAnswer(call -> new BloggerClient.Post(POST, URL.replace("https://", "http://"), call.getArgument(3), "SCHEDULED"));
		when(youtube.addToDescription(any(), any(), any(), any())).thenReturn(YoutubeClient.Added.ADDED);
		service = new AiChannelBlogServiceImple(blog, posts, uploads, blogger, youtube, caller -> "made-up-youtube-token", Clock.fixed(NOW, ZoneId.of("Asia/Kolkata")));
	}

	private static Upload upload(String state, Instant publishAt) {
		return new Upload(UPLOAD, CHANNEL, IDEA, "key", "Laptop maker", "en", "long", state, "How to protect yourself from AI-powered online scams in India", "Description", "[]", "{}", "words", true, publishAt, null, 1,
				"uploaded".equals(state) || "done".equals(state) ? VIDEO : null, null, NOW);
	}

	private AiCallResultDto call(String name, Map<String, Object> data) {
		AiCallRequestDto request = new AiCallRequestDto();
		request.setCall(name);
		request.setIdeaId(IDEA);
		request.setData(data);
		return service.handle(new Caller("key", "Laptop maker", USER, channel), request);
	}

	private AiCallResultDto check(String title, String html, Object labels) {
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("title", title);
		data.put("html", html);
		data.put("labels", labels);
		return call("blog-check", data);
	}

	@SuppressWarnings("unchecked")
	private static List<String> failed(AiCallResultDto result) {
		return (List<String>) result.getData().get("failed");
	}

	private void row(String state, String postId, boolean linkAdded) {
		boolean sent = "sent".equals(state);
		when(posts.findByUpload(UPLOAD)).thenReturn(new Row(ROW, state, "failed".equals(state) ? null : TITLE, List.of("AI safety"), "failed".equals(state) ? null : HTML, postId, sent ? URL : null,
				sent ? PUBLIC_AT.plusSeconds(900) : null, linkAdded));
	}

	@Test
	void theCallsAreOnlyForAChannelWhoseOwnBlogIsReady() {
		channel.setBlogOn(false);
		assertEquals(AiChannelBlogServiceImple.NOTE_OFF, call("blog-check", Map.of()).getNote());
		channel.setBlogOn(true);
		channel.setBlogSignin("ended");
		assertEquals(AiChannelBlogServiceImple.NOTE_NOT_CONNECTED, call("blog-publish", Map.of()).getNote());
		channel.setBlogSignin("ok");
		channel.setBlogLaptop(true);
		assertEquals(AiChannelBlogServiceImple.NOTE_LAPTOP, call("blog-check", Map.of()).getNote());
		verifyNoInteractions(uploads, posts, blogger, blog);
	}

	@Test
	void aPostNeedsAVideoOfThisChannelOnYoutube() {
		when(uploads.findLive(IDEA)).thenReturn(upload("open", PUBLIC_AT));
		assertEquals(AiChannelBlogServiceImple.NOTE_NO_VIDEO, check(TITLE, HTML, List.of("AI safety")).getNote());
		when(uploads.findLive(IDEA)).thenReturn(null);
		assertEquals(AiChannelBlogServiceImple.NOTE_NO_VIDEO, call("blog-publish", Map.of()).getNote());
		verifyNoInteractions(posts, blogger);
	}

	@Test
	void aGoodPostPassesAndIsKeptWithTheChannelsLine() {
		AiCallResultDto result = check(TITLE, HTML, List.of("AI safety", "AI safety", "Scams"));
		assertTrue(result.isOk());
		assertEquals(true, result.getData().get("pass"));
		assertEquals(true, result.getData().get("channelLineAdded"));
		assertEquals(List.of("AI safety", "Scams"), result.getData().get("labels"));
		ArgumentCaptor<String> html = ArgumentCaptor.forClass(String.class);
		verify(posts).saveCheck(eq(CHANNEL), eq(UPLOAD), eq("checked"), eq(TITLE), eq("[\"AI safety\",\"Scams\"]"), html.capture(), eq("[]"));
		assertTrue(html.getValue().endsWith("\n<p>Learn &amp; stay safe with Digital Intelligence.</p>"));
	}

	@Test
	void aTextThatCarriesTheLineIsLeftAsItIs() {
		String html = HTML + "<p>Learn &amp; stay safe with Digital Intelligence.</p>";
		assertEquals(false, check(TITLE, html, List.of("AI safety")).getData().get("channelLineAdded"));
		verify(posts).saveCheck(CHANNEL, UPLOAD, "checked", TITLE, "[\"AI safety\"]", html, "[]");
	}

	@Test
	void everyBrokenRuleIsNamedAndTheFailedPostKeepsNoText() {
		String html = "<h2>One heading</h2><p>Nothing about the subject.</p><script>x()</script><iframe src=\"https://example.com/x\"></iframe>";
		AiCallResultDto result = check("PROTECT YOURSELF FROM EVERY SCAM NOW!!", html, List.of("a", "b", "c", "d"));
		assertTrue(result.isOk());
		assertEquals(false, result.getData().get("pass"));
		List<String> failed = failed(result);
		assertTrue(failed.contains("The title is written in capitals."));
		assertTrue(failed.contains("The title has !! or ??, which reads as clickbait."));
		assertTrue(failed.stream().anyMatch(one -> one.startsWith("The text holds a part that runs code")));
		assertTrue(failed.stream().anyMatch(one -> one.startsWith("The post embeds this video once")));
		assertTrue(failed.contains("The post has at least 3 headings (h2); it has 1."));
		assertTrue(failed.contains("The answer comes first: a paragraph before the first heading."));
		assertTrue(failed.contains("labels is a list of 1 to 3 topics of 1 to 60 letters each."));
		verify(posts).saveCheck(eq(CHANNEL), eq(UPLOAD), eq("failed"), eq(null), eq("[]"), eq(null), anyString());
	}

	@Test
	void theOtherRulesAreCheckedToo() {
		assertTrue(failed(check("x".repeat(71), HTML, List.of("a"))).contains("The title is longer than 70 letters."));
		assertTrue(failed(check("", "", List.of("a"))).containsAll(List.of("The title is empty.", "html is the post's text, not empty.")));
		assertTrue(failed(check(TITLE, HTML.replace("To protect yourself from AI scams, check", "Check"), List.of("a")))
				.contains("The first paragraph does not carry the title's main search words (at least two words of the title)."));
		assertTrue(failed(check(TITLE, HTML + "<p onclick=\"x()\">More</p>", List.of("a"))).stream().anyMatch(one -> one.startsWith("The text holds a part that runs code")));
		assertTrue(failed(check(TITLE, HTML + "<p>" + "x".repeat(80_000) + "</p>", List.of("a"))).contains("The text is larger than 80,000 bytes (the channel's line is counted)."));
		assertTrue(failed(check(TITLE, HTML.replace(VIDEO, "otherVIDEO1"), List.of("a"))).stream().anyMatch(one -> one.startsWith("The post embeds this video once")));
		assertTrue(failed(check(TITLE, HTML, null)).contains("labels is a list of 1 to 3 topics of 1 to 60 letters each."));
	}

	@Test
	void aChannelWithFixedTopicsTakesOnlyThose() {
		channel.setBlogTopics(List.of("AI", "Online Safety"));
		assertTrue(failed(check(TITLE, HTML, List.of("AI", "Scams"))).contains("Every label is one of this channel's fixed topics: AI, Online Safety."));
		assertEquals(true, check(TITLE, HTML, List.of("Online Safety", "AI")).getData().get("pass"));
	}

	@Test
	void aNewTextForAPostThatIsOnTheBlogWaitsInItsRow() {
		row("sent", POST, true);
		assertEquals(true, check(TITLE, HTML, List.of("AI safety")).getData().get("onBlog"));
		verify(posts).saveText(eq(UPLOAD), eq(TITLE), eq("[\"AI safety\"]"), anyString());
		check("", HTML, List.of("AI safety"));
		verify(posts, never()).saveCheck(any(), any(), any(), any(), any(), any(), any());
	}

	@Test
	void publishNeedsAPassedCheck() {
		assertEquals(AiChannelBlogServiceImple.NOTE_CHECK_FIRST, call("blog-publish", Map.of()).getNote());
		row("failed", null, false);
		assertEquals(AiChannelBlogServiceImple.NOTE_CHECK_FIRST, call("blog-publish", Map.of()).getNote());
		verifyNoInteractions(blogger, blog);
	}

	@Test
	void aCheckedPostGoesOutFifteenMinutesAfterItsVideoAndTheLinkIsAdded() {
		row("checked", null, false);
		AiCallResultDto result = call("blog-publish", Map.of());
		assertTrue(result.isOk());
		verify(blogger).draft("made-up-blog-token", BLOG, TITLE, HTML, List.of("AI safety"));
		verify(posts).saveDraft(ROW, POST);
		verify(blogger).schedule("made-up-blog-token", BLOG, POST, PUBLIC_AT.plusSeconds(900));
		verify(posts).saveSent(ROW, POST, URL, "protect-yourself-from-ai-scams", PUBLIC_AT.plusSeconds(900));
		verify(youtube).addToDescription("made-up-youtube-token", VIDEO, "Written guide: " + URL, URL);
		verify(posts).saveLinkAdded(ROW);
		assertEquals(URL, result.getData().get("url"));
		assertEquals("2026-12-31 17:15", result.getData().get("onlineAtIndia"));
		assertEquals(true, result.getData().get("linkAdded"));
		assertEquals("The post is on the blog and goes online at its time.", result.getNote());
	}

	@Test
	void aPostForAnOldVideoGoesOnlineAtOnce() {
		when(uploads.findLive(IDEA)).thenReturn(upload("done", NOW.minusSeconds(86_400)));
		row("checked", null, false);
		assertEquals("The post is online on the blog.", call("blog-publish", Map.of()).getNote());
		verify(blogger).schedule("made-up-blog-token", BLOG, POST, NOW);
	}

	@Test
	void aSecondTryChangesTheDraftAndMakesNoSecondPost() {
		row("checked", POST, false);
		assertTrue(call("blog-publish", Map.of()).isOk());
		verify(blogger, never()).draft(any(), any(), any(), any(), any());
		verify(blogger).change("made-up-blog-token", BLOG, POST, TITLE, HTML, List.of("AI safety"));
		verify(blogger).schedule("made-up-blog-token", BLOG, POST, PUBLIC_AT.plusSeconds(900));
	}

	@Test
	void aPostThatIsOnTheBlogKeepsItsTimeAndAddress() {
		row("sent", POST, true);
		AiCallResultDto result = call("blog-publish", Map.of());
		assertTrue(result.isOk());
		verify(blogger).change("made-up-blog-token", BLOG, POST, TITLE, HTML, List.of("AI safety"));
		verify(blogger, never()).schedule(any(), any(), any(), any());
		verify(posts, never()).saveSent(any(), any(), any(), any(), any());
		verifyNoInteractions(youtube);
		assertEquals(URL, result.getData().get("url"));
	}

	@Test
	void aLinkThatCouldNotBeAddedLeavesThePostOnTheBlog() {
		row("checked", null, false);
		when(youtube.addToDescription(any(), any(), any(), any())).thenThrow(new ExternalApiException(Code.SLOW_DOWN, 403, "quota"));
		AiCallResultDto result = call("blog-publish", Map.of());
		assertTrue(result.isOk());
		assertEquals(false, result.getData().get("linkAdded"));
		assertEquals(List.of(AiChannelBlogServiceImple.NOT_DONE_LATER), result.getData().get("notDone"));
		verify(posts).saveSent(any(), any(), any(), any(), any());
		verify(posts, never()).saveLinkAdded(any());
	}

	@Test
	void theLinkNeedsTheRightAndRoomInTheDescription() {
		row("sent", POST, false);
		when(youtube.addToDescription(any(), any(), any(), any())).thenReturn(YoutubeClient.Added.TOO_LONG);
		assertEquals(List.of(AiChannelBlogServiceImple.NOT_DONE_FULL), call("blog-publish", Map.of()).getData().get("notDone"));
		channel.getYoutubeRights().remove("manage");
		assertEquals(List.of(AiChannelBlogServiceImple.NOT_DONE_NO_RIGHT), call("blog-publish", Map.of()).getData().get("notDone"));
		verify(posts, never()).saveLinkAdded(any());
	}

	@Test
	void aRefusalOfBloggerIsSaidInWordsAndNothingIsMarkedSent() {
		row("checked", null, false);
		when(blogger.draft(any(), any(), any(), any(), any())).thenThrow(new ExternalApiException(Code.SLOW_DOWN, 429, "limit"));
		AiCallResultDto result = call("blog-publish", Map.of());
		assertFalse(result.isOk());
		assertEquals(AiChannelBlogServiceImple.NOTE_LIMIT, result.getNote());
		when(blog.access(USER, CHANNEL)).thenReturn(null);
		assertEquals(AiChannelBlogServiceImple.NOTE_NOT_CONNECTED, call("blog-publish", Map.of()).getNote());
		verify(posts, never()).saveSent(any(), any(), any(), any(), any());
	}

	@Test
	void theSlugComesFromThePostsAddress() {
		assertEquals("a-title", AiChannelBlogServiceImple.slug("https://x.blogspot.com/2026/12/a-title.html", POST));
		assertEquals("post-" + POST, AiChannelBlogServiceImple.slug("https://x.blogspot.com/", POST));
	}

	@Test
	void theHelpNamesBothCalls() {
		assertEquals(List.of("blog-check", "blog-publish"), service.help().stream().map(one -> one.get("call")).toList());
		assertTrue(service.handles("blog-check") && service.handles("blog-publish") && !service.handles("blog-save"));
	}
}
