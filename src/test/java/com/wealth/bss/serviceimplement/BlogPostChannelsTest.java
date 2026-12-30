package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthBlogPostDao;
import com.wealth.bss.common.model.dao.IfWealthBlogPostDao.Post;
import com.wealth.bss.common.model.dao.IfWealthVideoBlogPostDao;
import com.wealth.bss.common.model.dao.IfWealthVideoBlogPostDao.Shown;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.blog.BlogPostDto;
import com.wealth.common.model.dto.blog.BlogPostRequestDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// The Blog screen with more than one channel: the laptop's posts belong to the oldest channel, the app's own posts to theirs.
class BlogPostChannelsTest {

	private static final Instant NOW = Instant.parse("2026-12-30T06:30:00Z");
	private static final String FIRST = "a1000000-0000-0000-0000-000000000001";
	private static final String SECOND = "a2000000-0000-0000-0000-000000000002";
	private static final String USER = "aaaaaaaa-0000-4000-8000-000000000001";

	private final IfWealthBlogPostDao dao = mock(IfWealthBlogPostDao.class);
	private final IfWealthVideoBlogPostDao channelPosts = mock(IfWealthVideoBlogPostDao.class);
	private final BlogPostServiceImple service = new BlogPostServiceImple(dao, channelPosts, mock(IfRequestContextService.class), Clock.fixed(NOW, ZoneId.of("Asia/Kolkata")));

	@BeforeEach
	void signedIn() {
		RequestHeaderUtil.setUserId(USER);
	}

	@AfterEach
	void signedOut() {
		RequestHeaderUtil.setUserId(null);
	}

	private static Post post(String slug) {
		return new Post(slug, "A title", List.of("Topic"), "https://blog.example/" + slug, "abcDEF_123-", false, NOW.minusSeconds(60), "<p>First.</p>");
	}

	private static BlogPostRequestDto ask(String channelId, String slug) {
		BlogPostRequestDto request = new BlogPostRequestDto();
		request.setChannelId(channelId);
		request.setSlug(slug);
		return request;
	}

	@Test
	void everyPostCarriesItsChannel() {
		when(channelPosts.firstChannel()).thenReturn(new String[] { FIRST, "Rupee Basics" });
		when(dao.findAll()).thenReturn(List.of(post("sip")));
		when(channelPosts.findShown(USER)).thenReturn(List.of(new Shown(post("ai-scams"), SECOND, "Digital Intelligence")));
		List<BlogPostDto> all = service.view();
		assertEquals(List.of("sip|" + FIRST + "|Rupee Basics", "ai-scams|" + SECOND + "|Digital Intelligence"), all.stream().map(one -> one.getSlug() + "|" + one.getChannelId() + "|" + one.getChannelTitle()).toList());
	}

	@Test
	void aPostIsReadFromItsOwnChannel() {
		when(channelPosts.firstChannel()).thenReturn(new String[] { FIRST, "Rupee Basics" });
		when(dao.findOne("sip")).thenReturn(Optional.of(post("sip")));
		when(channelPosts.findShownOne(USER, SECOND, "ai-scams")).thenReturn(Optional.of(new Shown(post("ai-scams"), SECOND, "Digital Intelligence")));
		assertEquals("Digital Intelligence", service.post(ask(SECOND, "ai-scams")).getChannelTitle());
		assertEquals("Rupee Basics", service.post(ask(FIRST, "sip")).getChannelTitle());
		assertEquals("Rupee Basics", service.post(ask(null, "sip")).getChannelTitle());
		assertThrows(KarthiException.class, () -> service.post(ask(SECOND, "sip")));
		assertThrows(KarthiException.class, () -> service.post(ask("not-a-channel", "sip")));
		verify(channelPosts, never()).findShownOne(USER, "not-a-channel", "sip");
	}
}
