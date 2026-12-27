package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthBlogPostDao;
import com.wealth.bss.common.model.dao.IfWealthBlogPostDao.Post;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.blog.BlogPostDto;
import com.wealth.common.model.dto.blog.BlogPostRequestDto;

class BlogPostServiceImpleTest {

	private static final Instant NOW = Instant.parse("2026-12-27T06:30:00Z");

	private final IfWealthBlogPostDao dao = mock(IfWealthBlogPostDao.class);
	private final IfRequestContextService caller = mock(IfRequestContextService.class);
	private final BlogPostServiceImple service = new BlogPostServiceImple(dao, caller, Clock.fixed(NOW, ZoneId.of("Asia/Kolkata")));

	private static Post post(String slug, Instant at, String html) {
		return new Post(slug, "A title", List.of("SIP"), "https://rupeebasics.blogspot.com/" + slug, "abc", true, at, html);
	}

	private static BlogPostRequestDto slug(String slug) {
		BlogPostRequestDto request = new BlogPostRequestDto();
		request.setSlug(slug);
		return request;
	}

	@Test
	void aPostIsOnlineFromTheMomentOfItsTime() {
		when(dao.findAll()).thenReturn(List.of(post("later", NOW.plusSeconds(1), null), post("now", NOW, "<p>First lines</p>"), post("before", NOW.minusSeconds(60), null)));

		List<BlogPostDto> posts = service.view();
		assertEquals(List.of("later", "now", "before"), posts.stream().map(BlogPostDto::getSlug).toList());
		assertFalse(posts.get(0).isOnline());
		assertTrue(posts.get(1).isOnline());
		assertTrue(posts.get(2).isOnline());
		assertEquals("2026-12-27T12:00:00+05:30", posts.get(1).getOnlineAt());
		assertEquals("<p>First lines</p>", posts.get(1).getHtml());
		assertNull(posts.get(2).getHtml());
	}

	@Test
	void anOpenedPostCarriesItsText() {
		when(dao.findOne("now")).thenReturn(Optional.of(post("now", NOW, "<p>Text</p>")));
		assertEquals("<p>Text</p>", service.post(slug("now")).getHtml());
	}

	@Test
	void anUnknownOrMissingShortNameIsRefused() {
		when(dao.findOne("gone")).thenReturn(Optional.empty());
		assertThrows(KarthiException.class, () -> service.post(slug("gone")));
		assertThrows(KarthiException.class, () -> service.post(slug(" ")));
		assertThrows(KarthiException.class, () -> service.post(null));
	}

	@Test
	void onlyAnAdminReadsThePosts() {
		doThrow(new KarthiException(BaseError.INVALID_REQUEST)).when(caller).requireAdmin();
		assertThrows(KarthiException.class, service::view);
		assertThrows(KarthiException.class, () -> service.post(slug("now")));
		verifyNoInteractions(dao);
	}
}
