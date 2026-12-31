package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthAiKeyDao;
import com.wealth.bss.common.model.dao.IfWealthBlogPostDao;
import com.wealth.bss.common.model.dao.IfWealthBlogPostDao.Listed;
import com.wealth.bss.common.model.dao.IfWealthBlogPostDao.Post;
import com.wealth.bss.common.model.dao.IfWealthBlogPostDao.Saved;
import com.wealth.bss.serviceinterface.IfAiUploadService.Caller;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;

// Every id, post and address here is made up; the database is a mock.
class AiBlogServiceImpleTest {

	private static final String CHANNEL = "11111111-1111-1111-1111-111111111111";
	private static final String OTHER_CHANNEL = "22222222-2222-2222-2222-222222222222";
	private static final String KEY = "44444444-4444-4444-4444-444444444444";
	private static final String USER = "66666666-6666-6666-6666-666666666666";
	private static final String URL = "https://rupeekanakku-in.blogspot.com/2026/12/what-is-sip.html";
	private static final String HTML = "<p>SIP என்றால் என்ன?</p><script>var made = 'up';</script>";
	// Monday 28 December 2026, 10:00 in India.
	private static final Instant NOW = Instant.parse("2026-12-28T04:30:00Z");
	private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

	private IfWealthBlogPostDao posts;
	private IfWealthAiKeyDao keys;
	private AiBlogServiceImple service;

	@BeforeEach
	void setUp() {
		posts = mock(IfWealthBlogPostDao.class);
		keys = mock(IfWealthAiKeyDao.class);
		service = new AiBlogServiceImple(posts, keys, Clock.fixed(NOW, INDIA));
		when(posts.firstChannelId()).thenReturn(CHANNEL);
		when(posts.save(any())).thenReturn(Saved.NEW);
		when(posts.count()).thenReturn(15);
	}

	private static Caller caller(String channelId) {
		VideoChannelDto channel = new VideoChannelDto();
		channel.setId(channelId);
		channel.setTitle("Made-up channel");
		channel.setActive(true);
		return new Caller(KEY, "Made-up key", USER, channel);
	}

	private static AiCallRequestDto asked(String call, Map<String, Object> data) {
		AiCallRequestDto request = new AiCallRequestDto();
		request.setCall(call);
		request.setChannelId(CHANNEL);
		request.setData(data);
		return request;
	}

	private static Map<String, Object> post() {
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("slug", "what-is-sip");
		data.put("title", "What is SIP and how does it work");
		data.put("labels", new ArrayList<>(List.of("SIP", "Mutual funds")));
		data.put("url", URL);
		data.put("videoId", "abcDEF_123-");
		data.put("videoTall", false);
		data.put("onlineAt", "2026-12-27T17:00:00+05:30");
		data.put("html", HTML);
		return data;
	}

	private static Post stored(String html) {
		return new Post("what-is-sip", "What is SIP and how does it work", List.of("SIP"), URL, "abcDEF_123-", false, Instant.parse("2026-12-27T11:30:00Z"), html);
	}

	private AiCallResultDto save(String field, Object value) {
		Map<String, Object> data = post();
		data.put(field, value);
		return service.handle(caller(CHANNEL), asked(AiBlogServiceImple.CALL_SAVE, data));
	}

	private void refusedSave(String field, Object value, String note) {
		AiCallResultDto result = save(field, value);
		assertFalse(result.isOk(), field);
		assertEquals("refused", result.getCode());
		assertEquals(note, result.getNote(), field);
	}

	@Test
	void itAnswersTheThreeBlogCallsAndNoOther() {
		assertTrue(service.handles("blog-posts"));
		assertTrue(service.handles("blog-save"));
		assertTrue(service.handles("blog-remove"));
		assertFalse(service.handles("claim"));
		assertFalse(service.handles(null));
		assertEquals(List.of("blog-posts", "blog-save", "blog-remove"), service.help().stream().map(one -> one.get("call")).toList());
		assertTrue(service.help().stream().allMatch(one -> !one.get("does").isBlank() && !one.get("send").isBlank() && !one.get("returns").isBlank()));
	}

	@Test
	void aCallWithoutAChannelIsRefused() {
		AiCallResultDto result = service.handle(new Caller(KEY, "Made-up key", USER, null), asked(AiBlogServiceImple.CALL_POSTS, Map.of()));
		assertFalse(result.isOk());
		assertEquals(AiBlogServiceImple.NOTE_NO_CHANNEL, result.getNote());
		verify(posts, never()).findListed();
	}

	@Test
	void onlyTheChannelTheBlogBelongsToReachesIt() {
		for (String call : List.of(AiBlogServiceImple.CALL_POSTS, AiBlogServiceImple.CALL_SAVE, AiBlogServiceImple.CALL_REMOVE)) {
			AiCallResultDto result = service.handle(caller(OTHER_CHANNEL), asked(call, post()));
			assertFalse(result.isOk(), call);
			assertEquals(AiBlogServiceImple.NOTE_NO_BLOG, result.getNote());
		}
		when(posts.firstChannelId()).thenReturn(null);
		assertEquals(AiBlogServiceImple.NOTE_NO_BLOG, service.handle(caller(CHANNEL), asked(AiBlogServiceImple.CALL_POSTS, Map.of())).getNote());
		verify(posts, never()).findListed();
		verify(posts, never()).save(any());
		verify(posts, never()).remove(anyString());
	}

	@Test
	void theListHasNoTextButItsSizeAndFingerprint() {
		when(posts.findListed()).thenReturn(List.of(new Listed(stored(null), 1234L, "ab12"),
				new Listed(new Post("later", "Later post", List.of(), URL, null, true, Instant.parse("2027-01-05T11:30:00Z"), null), 10L, "cd34")));
		AiCallResultDto result = service.handle(caller(CHANNEL), asked(AiBlogServiceImple.CALL_POSTS, null));
		assertTrue(result.isOk());
		assertEquals("2 blog posts", result.getNote());
		assertEquals(CHANNEL, result.getData().get("channelId"));
		List<?> list = (List<?>) result.getData().get("posts");
		Map<?, ?> first = (Map<?, ?>) list.get(0);
		assertEquals("what-is-sip", first.get("slug"));
		assertEquals(true, first.get("online"));
		assertEquals("2026-12-27T17:00:00+05:30", first.get("onlineAt"));
		assertEquals(1234L, first.get("htmlBytes"));
		assertEquals("ab12", first.get("htmlSha256"));
		assertFalse(first.containsKey("html"));
		Map<?, ?> second = (Map<?, ?>) list.get(1);
		assertEquals(false, second.get("online"));
		assertEquals(true, second.get("videoTall"));
		assertNull(second.get("videoId"));
	}

	@Test
	void onePostIsReadWithItsTextAsItWasSent() {
		when(posts.findOne("what-is-sip")).thenReturn(Optional.of(stored(HTML)));
		AiCallResultDto result = service.handle(caller(CHANNEL), asked(AiBlogServiceImple.CALL_POSTS, Map.of("slug", "what-is-sip")));
		assertTrue(result.isOk());
		Map<?, ?> one = (Map<?, ?>) ((List<?>) result.getData().get("posts")).get(0);
		assertEquals(HTML, one.get("html"));
		verify(posts, never()).findListed();
	}

	@Test
	void aPostThatIsNotThereOrABadSlugIsRefused() {
		when(posts.findOne("gone")).thenReturn(Optional.empty());
		assertEquals(AiBlogServiceImple.NOTE_NO_POST, service.handle(caller(CHANNEL), asked(AiBlogServiceImple.CALL_POSTS, Map.of("slug", "gone"))).getNote());
		assertEquals(AiBlogServiceImple.NOTE_SLUG, service.handle(caller(CHANNEL), asked(AiBlogServiceImple.CALL_POSTS, Map.of("slug", "Not A Slug"))).getNote());
		assertEquals(AiBlogServiceImple.NOTE_SLUG, service.handle(caller(CHANNEL), asked(AiBlogServiceImple.CALL_POSTS, Map.of("slug", 7))).getNote());
	}

	@Test
	void aSaveWritesEveryFieldAndKeepsTheTextAsSent() {
		AiCallResultDto result = service.handle(caller(CHANNEL), asked(AiBlogServiceImple.CALL_SAVE, post()));
		assertTrue(result.isOk());
		assertEquals("ok", result.getCode());
		assertEquals("New blog post saved: what-is-sip", result.getNote());
		assertEquals("new", result.getData().get("saved"));
		assertEquals(true, result.getData().get("online"));
		assertEquals("2026-12-27T17:00:00+05:30", result.getData().get("onlineAt"));
		ArgumentCaptor<Post> saved = ArgumentCaptor.forClass(Post.class);
		verify(posts).save(saved.capture());
		Post post = saved.getValue();
		assertEquals("what-is-sip", post.slug());
		assertEquals("What is SIP and how does it work", post.title());
		assertEquals(List.of("SIP", "Mutual funds"), post.labels());
		assertEquals(URL, post.url());
		assertEquals("abcDEF_123-", post.videoId());
		assertFalse(post.videoTall());
		assertEquals(Instant.parse("2026-12-27T11:30:00Z"), post.onlineAt());
		// Scripts and all: the Blog screen shows the text in a closed frame.
		assertEquals(HTML, post.html());
	}

	@Test
	void aSaveSaysWhetherThePostWasNewChangedOrTheSame() {
		when(posts.save(any())).thenReturn(Saved.CHANGED);
		AiCallResultDto changed = service.handle(caller(CHANNEL), asked(AiBlogServiceImple.CALL_SAVE, post()));
		assertEquals("changed", changed.getData().get("saved"));
		assertEquals("Blog post changed: what-is-sip", changed.getNote());
		when(posts.save(any())).thenReturn(Saved.UNCHANGED);
		AiCallResultDto same = service.handle(caller(CHANNEL), asked(AiBlogServiceImple.CALL_SAVE, post()));
		assertTrue(same.isOk());
		assertEquals("unchanged", same.getData().get("saved"));
	}

	@Test
	void aScheduledPostIsSavedAsNotYetOnline() {
		AiCallResultDto result = save("onlineAt", "2027-01-05T17:00:00+05:30");
		assertTrue(result.isOk());
		assertEquals(false, result.getData().get("online"));
	}

	@Test
	void whatIsLeftOutTakesItsQuietDefault() {
		Map<String, Object> data = post();
		data.remove("labels");
		data.remove("videoId");
		data.remove("videoTall");
		assertTrue(service.handle(caller(CHANNEL), asked(AiBlogServiceImple.CALL_SAVE, data)).isOk());
		ArgumentCaptor<Post> saved = ArgumentCaptor.forClass(Post.class);
		verify(posts).save(saved.capture());
		assertEquals(List.of(), saved.getValue().labels());
		assertNull(saved.getValue().videoId());
		assertFalse(saved.getValue().videoTall());
		// An empty video id is none, and a topic sent twice is kept once.
		Map<String, Object> again = post();
		again.put("videoId", "");
		again.put("labels", List.of("SIP", " SIP ", "Tax"));
		ArgumentCaptor<Post> second = ArgumentCaptor.forClass(Post.class);
		assertTrue(service.handle(caller(CHANNEL), asked(AiBlogServiceImple.CALL_SAVE, again)).isOk());
		verify(posts, org.mockito.Mockito.times(2)).save(second.capture());
		assertNull(second.getValue().videoId());
		assertEquals(List.of("SIP", "Tax"), second.getValue().labels());
	}

	@Test
	void everyFieldOfASaveIsChecked() {
		refusedSave("slug", "What-Is-SIP", AiBlogServiceImple.NOTE_SLUG);
		refusedSave("slug", "a".repeat(101), AiBlogServiceImple.NOTE_SLUG);
		refusedSave("slug", null, AiBlogServiceImple.NOTE_SLUG);
		refusedSave("title", " ", AiBlogServiceImple.NOTE_TITLE);
		refusedSave("title", "x".repeat(AiBlogServiceImple.TITLE_MAX + 1), AiBlogServiceImple.NOTE_TITLE);
		refusedSave("title", "two\nlines", AiBlogServiceImple.NOTE_TITLE);
		refusedSave("title", 12, AiBlogServiceImple.NOTE_TITLE);
		refusedSave("labels", "SIP", AiBlogServiceImple.NOTE_LABELS);
		refusedSave("labels", List.of("ok", ""), AiBlogServiceImple.NOTE_LABELS);
		refusedSave("labels", List.of("x".repeat(AiBlogServiceImple.LABEL_MAX + 1)), AiBlogServiceImple.NOTE_LABELS);
		refusedSave("labels", List.of(1, 2), AiBlogServiceImple.NOTE_LABELS);
		refusedSave("labels", java.util.Collections.nCopies(AiBlogServiceImple.LABELS_MAX + 1, "t"), AiBlogServiceImple.NOTE_LABELS);
		refusedSave("url", "http://rupeekanakku-in.blogspot.com/2026/12/what-is-sip.html", AiBlogServiceImple.NOTE_URL);
		refusedSave("url", "https://rupeekanakku-in.blogspot.com.evil.example/2026/12/x.html", AiBlogServiceImple.NOTE_URL);
		refusedSave("url", "https://example.com/2026/12/what-is-sip.html", AiBlogServiceImple.NOTE_URL);
		refusedSave("url", "https://rupeekanakku-in.blogspot.com/2026/12/x.html\" onclick=\"x", AiBlogServiceImple.NOTE_URL);
		refusedSave("url", "https://rupeekanakku-in.blogspot.com/", AiBlogServiceImple.NOTE_URL);
		refusedSave("url", null, AiBlogServiceImple.NOTE_URL);
		refusedSave("videoId", "short", AiBlogServiceImple.NOTE_VIDEO);
		refusedSave("videoId", "abcDEF_123-x", AiBlogServiceImple.NOTE_VIDEO);
		refusedSave("videoTall", "yes", AiBlogServiceImple.NOTE_TALL);
		refusedSave("onlineAt", null, AiBlogServiceImple.NOTE_ONLINE_AT);
		refusedSave("onlineAt", "2026-12-27 17:00", AiBlogServiceImple.NOTE_ONLINE_AT);
		refusedSave("onlineAt", "2026-12-27T17:00:00", AiBlogServiceImple.NOTE_ONLINE_AT);
		refusedSave("onlineAt", "2019-12-31T23:59:59+05:30", AiBlogServiceImple.NOTE_ONLINE_AT);
		refusedSave("onlineAt", "2029-01-01T00:00:00+05:30", AiBlogServiceImple.NOTE_ONLINE_AT);
		refusedSave("html", " \n", AiBlogServiceImple.NOTE_HTML);
		refusedSave("html", null, AiBlogServiceImple.NOTE_HTML);
		refusedSave("html", "<p>a\u0000b</p>", AiBlogServiceImple.NOTE_HTML);
		refusedSave("html", List.of("<p>x</p>"), AiBlogServiceImple.NOTE_HTML);
		verify(posts, never()).save(any());
	}

	@Test
	void theTextIsMeasuredInBytes() {
		// One Tamil letter is three bytes.
		refusedSave("html", "அ".repeat(AiBlogServiceImple.HTML_BYTES_MAX / 3 + 1), AiBlogServiceImple.NOTE_HTML_BIG);
		verify(posts, never()).save(any());
		assertTrue(save("html", "x".repeat(AiBlogServiceImple.HTML_BYTES_MAX)).isOk());
	}

	@Test
	void aPostIsTakenOut() {
		when(posts.findOne("what-is-sip")).thenReturn(Optional.of(stored(HTML)));
		when(posts.remove("what-is-sip")).thenReturn(true);
		AiCallResultDto result = service.handle(caller(CHANNEL), asked(AiBlogServiceImple.CALL_REMOVE, Map.of("slug", "what-is-sip")));
		assertTrue(result.isOk());
		assertEquals("Blog post taken out: what-is-sip", result.getNote());
		assertEquals(true, result.getData().get("removed"));
		// The day's count starts at midnight in India.
		verify(keys).countCalls(KEY, AiBlogServiceImple.CALL_REMOVE, Instant.parse("2026-12-27T18:30:00Z"));
	}

	@Test
	void aPostThatIsNotThereIsNotTakenOut() {
		when(posts.findOne("gone")).thenReturn(Optional.empty());
		AiCallResultDto result = service.handle(caller(CHANNEL), asked(AiBlogServiceImple.CALL_REMOVE, Map.of("slug", "gone")));
		assertFalse(result.isOk());
		assertEquals(AiBlogServiceImple.NOTE_NO_POST, result.getNote());
		assertEquals(AiBlogServiceImple.NOTE_SLUG, service.handle(caller(CHANNEL), asked(AiBlogServiceImple.CALL_REMOVE, Map.of())).getNote());
		verify(posts, never()).remove(anyString());
	}

	@Test
	void theLastPostIsNeverTakenOut() {
		when(posts.findOne("what-is-sip")).thenReturn(Optional.of(stored(HTML)));
		when(posts.count()).thenReturn(1);
		AiCallResultDto result = service.handle(caller(CHANNEL), asked(AiBlogServiceImple.CALL_REMOVE, Map.of("slug", "what-is-sip")));
		assertFalse(result.isOk());
		assertEquals(AiBlogServiceImple.NOTE_LAST, result.getNote());
		verify(posts, never()).remove(anyString());
		// Two removals at once: the statement refuses the last one, and the answer says so.
		when(posts.count()).thenReturn(2);
		when(posts.remove("what-is-sip")).thenReturn(false);
		assertEquals(AiBlogServiceImple.NOTE_LAST, service.handle(caller(CHANNEL), asked(AiBlogServiceImple.CALL_REMOVE, Map.of("slug", "what-is-sip"))).getNote());
	}

	@Test
	void aKeyTakesOutAtMostFivePostsADay() {
		when(posts.findOne("what-is-sip")).thenReturn(Optional.of(stored(HTML)));
		when(keys.countCalls(eq(KEY), eq(AiBlogServiceImple.CALL_REMOVE), any())).thenReturn(AiBlogServiceImple.REMOVES_A_DAY);
		AiCallResultDto result = service.handle(caller(CHANNEL), asked(AiBlogServiceImple.CALL_REMOVE, Map.of("slug", "what-is-sip")));
		assertFalse(result.isOk());
		assertEquals(AiBlogServiceImple.NOTE_REMOVE_CAP, result.getNote());
		verify(posts, never()).remove(anyString());
		when(keys.countCalls(eq(KEY), eq(AiBlogServiceImple.CALL_REMOVE), any())).thenReturn(AiBlogServiceImple.REMOVES_A_DAY - 1);
		when(posts.remove("what-is-sip")).thenReturn(true);
		assertTrue(service.handle(caller(CHANNEL), asked(AiBlogServiceImple.CALL_REMOVE, Map.of("slug", "what-is-sip"))).isOk());
	}

	@Test
	void aFailureInsideIsARefusalInPlainWords() {
		when(posts.findListed()).thenThrow(new IllegalStateException("made-up database fault"));
		AiCallResultDto result = service.handle(caller(CHANNEL), asked(AiBlogServiceImple.CALL_POSTS, Map.of()));
		assertFalse(result.isOk());
		assertEquals("refused", result.getCode());
		assertEquals(AiBlogServiceImple.NOTE_NOT_NOW, result.getNote());
		assertEquals("This call is not one of the blog calls.", service.handle(caller(CHANNEL), asked("claim", Map.of())).getNote());
	}
}
