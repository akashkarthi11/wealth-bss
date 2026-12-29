package com.wealth.bss.serviceimplement;

import com.wealth.common.utils.generic.RequestHeaderUtil;
import com.wealth.common.model.dto.ThreadLocalDto;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthBlogPostDao;
import com.wealth.bss.common.model.dao.IfWealthBlogPostDao.Post;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfBlogPostService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.blog.BlogPostDto;
import com.wealth.common.model.dto.blog.BlogPostRequestDto;

@Service
public class BlogPostServiceImple implements IfBlogPostService {

	private final IfWealthBlogPostDao dao;
	private final IfRequestContextService requestContextService;
	private final Clock clock;

	@Autowired
	public BlogPostServiceImple(IfWealthBlogPostDao dao, IfRequestContextService requestContextService) {
		this(dao, requestContextService, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)));
	}

	BlogPostServiceImple(IfWealthBlogPostDao dao, IfRequestContextService requestContextService, Clock clock) {
		this.dao = dao;
		this.requestContextService = requestContextService;
		this.clock = clock;
	}

	@Override
	public List<BlogPostDto> view() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_BLOG);
		return dao.findAll().stream().map(this::toDto).filter(this::shown).toList();
	}

	@Override
	public BlogPostDto post(BlogPostRequestDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_BLOG);
		if (request == null || request.getSlug() == null || request.getSlug().isBlank()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return dao.findOne(request.getSlug()).map(this::toDto).filter(this::shown).orElseThrow(() -> new KarthiException(BaseError.INVALID_REQUEST));
	}

	// Only an admin sees a post before it is online.
	private boolean shown(BlogPostDto post) {
		if (post.isOnline()) {
			return true;
		}
		ThreadLocalDto caller = RequestHeaderUtil.getThreadLocalDto();
		return caller != null && WealthServiceConstants.ROLE_ADMIN.equals(caller.getRole());
	}

	// Blogger puts a scheduled post online by itself, so its time alone says whether it is out.
	private BlogPostDto toDto(Post post) {
		BlogPostDto dto = new BlogPostDto();
		dto.setSlug(post.slug());
		dto.setTitle(post.title());
		dto.setLabels(post.labels());
		dto.setUrl(post.url());
		dto.setVideoId(post.videoId());
		dto.setVideoTall(post.videoTall());
		dto.setOnline(!post.onlineAt().isAfter(Instant.now(clock)));
		dto.setOnlineAt(DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(post.onlineAt().atZone(clock.getZone())));
		dto.setHtml(post.html());
		return dto;
	}
}
