package com.wealth.bss.serviceimplement;

import com.wealth.common.utils.generic.RequestHeaderUtil;
import com.wealth.common.model.dto.ThreadLocalDto;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthBlogPostDao;
import com.wealth.bss.common.model.dao.IfWealthBlogPostDao.Post;
import com.wealth.bss.common.model.dao.IfWealthVideoBlogPostDao;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfBlogPostService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.blog.BlogPostDto;
import com.wealth.common.model.dto.blog.BlogPostRequestDto;

@Service
public class BlogPostServiceImple implements IfBlogPostService {

	private static final Pattern CHANNEL_ID = Pattern.compile("^[0-9a-fA-F-]{36}$");

	private final IfWealthBlogPostDao dao;
	// The posts the app itself sent to the other channels' blogs; null in a test without them.
	private final IfWealthVideoBlogPostDao channelPosts;
	private final IfRequestContextService requestContextService;
	private final Clock clock;

	@Autowired
	public BlogPostServiceImple(IfWealthBlogPostDao dao, IfWealthVideoBlogPostDao channelPosts, IfRequestContextService requestContextService) {
		this(dao, channelPosts, requestContextService, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)));
	}

	BlogPostServiceImple(IfWealthBlogPostDao dao, IfRequestContextService requestContextService, Clock clock) {
		this(dao, null, requestContextService, clock);
	}

	BlogPostServiceImple(IfWealthBlogPostDao dao, IfWealthVideoBlogPostDao channelPosts, IfRequestContextService requestContextService, Clock clock) {
		this.dao = dao;
		this.channelPosts = channelPosts;
		this.requestContextService = requestContextService;
		this.clock = clock;
	}

	@Override
	public List<BlogPostDto> view() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_BLOG);
		String[] first = channelPosts == null ? null : channelPosts.firstChannel();
		List<BlogPostDto> all = new ArrayList<>();
		// The laptop's blog belongs to the oldest channel; every other channel's posts carry their own.
		dao.findAll().forEach(post -> all.add(toDto(post, first == null ? null : first[0], first == null ? null : first[1])));
		if (channelPosts != null) {
			channelPosts.findShown(RequestHeaderUtil.getUserId()).forEach(one -> all.add(toDto(one.post(), one.channelId(), one.channelTitle())));
		}
		return all.stream().filter(this::shown).toList();
	}

	@Override
	public BlogPostDto post(BlogPostRequestDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_BLOG);
		if (request == null || request.getSlug() == null || request.getSlug().isBlank()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String[] first = channelPosts == null ? null : channelPosts.firstChannel();
		String channelId = request.getChannelId() == null ? "" : request.getChannelId().trim();
		if (channelPosts != null && !channelId.isEmpty() && (first == null || !first[0].equalsIgnoreCase(channelId))) {
			if (!CHANNEL_ID.matcher(channelId).matches()) {
				throw new KarthiException(BaseError.INVALID_REQUEST);
			}
			return channelPosts.findShownOne(RequestHeaderUtil.getUserId(), channelId, request.getSlug()).map(one -> toDto(one.post(), one.channelId(), one.channelTitle())).filter(this::shown)
					.orElseThrow(() -> new KarthiException(BaseError.INVALID_REQUEST));
		}
		return dao.findOne(request.getSlug()).map(post -> toDto(post, first == null ? null : first[0], first == null ? null : first[1])).filter(this::shown)
				.orElseThrow(() -> new KarthiException(BaseError.INVALID_REQUEST));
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
	private BlogPostDto toDto(Post post, String channelId, String channelTitle) {
		BlogPostDto dto = new BlogPostDto();
		dto.setChannelId(channelId);
		dto.setChannelTitle(channelTitle);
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
