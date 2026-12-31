package com.wealth.bss.serviceimplement;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthChannelCountDao;
import com.wealth.bss.common.model.dao.IfWealthCommonConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthVideoBlogPostDao;
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao.BlogSignin;
import com.wealth.bss.common.utils.security.LoginRateLimiter;
import com.wealth.bss.config.BloggerClient;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.config.SearchConsoleClient;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.YoutubeClient;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceimplement.VideoChannelServiceImple.GoogleApp;
import com.wealth.bss.serviceinterface.IfChannelBlogService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.videoideas.ChannelBlogDto;
import com.wealth.common.model.dto.videoideas.VideoChannelConnectDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoChannelsDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// The connect goes through the same Google client, return address and one-time state as YouTube's, with its own mark and its own sign-in.
@Service
public class ChannelBlogServiceImple implements IfChannelBlogService {

	private static final KarthiLogger LOGGER = new KarthiLogger(ChannelBlogServiceImple.class);
	static final String NOTE_NO_RIGHT = "The permission for the blog was not given. Start again and allow the box on Google's page.";
	static final String NOTE_API_OFF = "The Blogger API is not switched on in the app's Google project, so Blogger cannot be asked.";
	static final String NOTE_NOT_KEPT = " Nothing was kept.";
	static final String NOTE_BLOGGER = "Blogger did not answer the app's question. Try again in a while.";
	static final String NOTE_UNSURE = "Blogger could not be asked just now. Try again in a while.";
	static final String NOTE_NO_BLOGS = "This Google account has no blog yet. The sign-in is kept: make the blog on Blogger with this account, then press Look again.";
	static final String NOTE_PICK = "The blog sign-in is kept. Choose the blog the posts go to.";
	static final String NOTE_CONNECTED = "The blog is connected: %s.";
	static final String NOTE_NOT_LISTED = "This Google account does not show that blog. Choose one from the list.";
	static final String NOTE_SIGNIN_NONE = "The app keeps no blog sign-in for this channel.";
	static final String NOTE_SIGNIN_OK = "Google accepts the blog sign-in.";
	static final String NOTE_SIGNIN_ENDED = "Google no longer accepts the blog sign-in. Connect the blog again.";
	static final String NOTE_FORGOTTEN = "The app has forgotten the blog sign-in and the chosen blog. The blog itself and its posts are not touched.";
	static final String NOTE_LAPTOP = "The laptop writes this channel's blog posts as today, so the switch stays off here.";
	static final String NOTE_ON = "A blog post for each video: on.";
	static final String NOTE_ON_NOT_READY = "A blog post for each video: on. Posts start once the blog is connected and chosen.";
	static final String NOTE_OFF = "A blog post for each video: off. Posts already on the blog stay.";
	// The state of a blog connect starts with this mark, so the return page knows whose it is.
	static final String STATE_MARK = "blog";
	private static final String CONNECT_ONCE = "blogconnect:";
	private static final Pattern BLOG_URL = Pattern.compile("^https://[a-z0-9.-]{4,200}/$");
	private static final int NAME_MAX = 120;
	private static final ObjectMapper JSON = new ObjectMapper();

	private final IfWealthVideoChannelDao dao;
	private final IfWealthVideoBlogPostDao posts;
	private final IfWealthChannelCountDao counts;
	private final IfRequestContextService requestContextService;
	private final SettingsCipher cipher;
	private final YoutubeClient google;
	private final BloggerClient blogger;
	private final IfWealthCommonConnectionDao commonDao;
	private final LoginRateLimiter rateLimiter;
	private final SecureRandom random = new SecureRandom();
	private final Clock clock;

	@Autowired
	public ChannelBlogServiceImple(IfWealthVideoChannelDao dao, IfWealthVideoBlogPostDao posts, IfWealthChannelCountDao counts, IfRequestContextService requestContextService, SettingsCipher cipher,
			YoutubeClient google, BloggerClient blogger, IfWealthCommonConnectionDao commonDao, LoginRateLimiter rateLimiter) {
		this(dao, posts, counts, requestContextService, cipher, google, blogger, commonDao, rateLimiter, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)));
	}

	ChannelBlogServiceImple(IfWealthVideoChannelDao dao, IfWealthVideoBlogPostDao posts, IfWealthChannelCountDao counts, IfRequestContextService requestContextService, SettingsCipher cipher,
			YoutubeClient google, BloggerClient blogger, IfWealthCommonConnectionDao commonDao, LoginRateLimiter rateLimiter, Clock clock) {
		this.dao = dao;
		this.posts = posts;
		this.counts = counts;
		this.requestContextService = requestContextService;
		this.cipher = cipher;
		this.google = google;
		this.blogger = blogger;
		this.commonDao = commonDao;
		this.rateLimiter = rateLimiter;
		this.clock = clock;
	}

	@Override
	public VideoChannelConnectDto connectUrl(VideoChannelConnectDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		String userId = RequestHeaderUtil.getUserId();
		VideoChannelDto asked = new VideoChannelDto();
		asked.setId(request == null ? null : request.getId());
		String id = VideoChannelServiceImple.ownChannelRow(dao, userId, asked).getId();
		String redirect = VideoChannelServiceImple.redirect(request.getRedirectUri());
		VideoChannelConnectDto answer = new VideoChannelConnectDto();
		answer.setId(id);
		GoogleApp app = VideoChannelServiceImple.googleApp(commonDao, cipher);
		if (!cipher.isConfigured() || app == null) {
			answer.setNote(cipher.isConfigured() ? VideoChannelServiceImple.NOTE_CONNECT_NOT_SET_UP : VideoChannelServiceImple.NOTE_CONNECT_NO_KEY);
			return answer;
		}
		answer.setUrl(google.consentUrl(app.clientId(), redirect, VideoChannelServiceImple.newState(cipher, clock, random, STATE_MARK, userId, id), BloggerClient.SCOPE + " " + SearchConsoleClient.SCOPE));
		return answer;
	}

	@Override
	public VideoChannelsDto connectFinish(VideoChannelConnectDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		String userId = RequestHeaderUtil.getUserId();
		if (request == null || blank(request.getCode()) || blank(request.getState()) || request.getCode().length() > WealthServiceConstants.GMAIL_CODE_MAX_LENGTH
				|| request.getState().length() > WealthServiceConstants.GMAIL_CODE_MAX_LENGTH) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String redirect = VideoChannelServiceImple.redirect(request.getRedirectUri());
		String[] state = VideoChannelServiceImple.state(cipher, clock, STATE_MARK, userId, request.getState());
		VideoChannelDto channel = state == null ? null : dao.findByUser(userId).stream().filter(one -> one.getId().equals(state[2])).findFirst().orElse(null);
		// The state works once, as YouTube's does.
		if (channel == null || rateLimiter == null || !rateLimiter.attempt(CONNECT_ONCE + state[4], 1, VideoChannelServiceImple.CONNECT_LIFE.toSeconds())) {
			return read(userId, null, VideoChannelServiceImple.NOTE_CONNECT_ENDED);
		}
		GoogleApp app = VideoChannelServiceImple.googleApp(commonDao, cipher);
		if (!cipher.isConfigured() || app == null) {
			return read(userId, null, cipher.isConfigured() ? VideoChannelServiceImple.NOTE_CONNECT_NOT_SET_UP : VideoChannelServiceImple.NOTE_CONNECT_NO_KEY);
		}
		YoutubeClient.Granted granted;
		try {
			granted = google.exchange(app.clientId(), app.clientSecret(), redirect, request.getCode());
		} catch (ExternalApiException e) {
			LOGGER.warn("A blog connect was not completed by Google (" + e.code() + ")");
			return read(userId, null, VideoChannelServiceImple.passing(e) ? VideoChannelServiceImple.NOTE_CONNECT_UNSURE : VideoChannelServiceImple.NOTE_CONNECT_GOOGLE);
		}
		if (blank(granted.refreshToken())) {
			return read(userId, null, VideoChannelServiceImple.NOTE_CONNECT_NO_KEEP);
		}
		// The blog's own right is needed; Google Search is extra and may be left out by the user.
		List<String> rights = granted.scope() == null ? List.of() : Arrays.asList(granted.scope().trim().split("\\s+"));
		if (!rights.contains(BloggerClient.SCOPE)) {
			return read(userId, null, NOTE_NO_RIGHT);
		}
		List<ChannelBlogDto> blogs;
		try {
			blogs = usable(blogger.blogs(granted.token()));
		} catch (ExternalApiException e) {
			LOGGER.warn("Blogger did not list the blogs of a connect (" + e.code() + ")");
			return read(userId, null, bloggerNote(e) + NOTE_NOT_KEPT);
		}
		String sealed = cipher.encrypt(JSON.createObjectNode().put("clientId", app.clientId()).put("clientSecret", app.clientSecret()).put("refreshToken", granted.refreshToken()).toString());
		// A blog chosen before stays chosen only while the new account still shows it.
		boolean keep = channel.getBlogId() != null && blogs.stream().anyMatch(one -> one.getId().equals(channel.getBlogId()));
		if (!dao.saveBlogConnect(userId, channel.getId(), sealed, keep)) {
			return read(userId, null, VideoChannelServiceImple.NOTE_CONNECT_ENDED);
		}
		dao.saveBlogSearch(channel.getId(), rights.contains(SearchConsoleClient.SCOPE));
		return keep ? read(userId, channel.getId(), String.format(NOTE_CONNECTED, channel.getBlogName())) : chosen(userId, channel.getId(), blogs);
	}

	@Override
	public VideoChannelsDto set(VideoChannelDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		String userId = RequestHeaderUtil.getUserId();
		VideoChannelDto channel = VideoChannelServiceImple.ownChannelRow(dao, userId, request);
		if (blank(request.getBlogId())) {
			return turn(userId, channel, request.isBlogOn());
		}
		String wanted = request.getBlogId().trim();
		Listed listed = listed(userId, channel.getId());
		if (listed.note() != null) {
			return read(userId, null, listed.note());
		}
		ChannelBlogDto blog = listed.blogs().stream().filter(one -> one.getId().equals(wanted)).findFirst().orElse(null);
		if (blog == null || !dao.saveBlog(userId, channel.getId(), blog.getId(), blog.getUrl(), blog.getName())) {
			VideoChannelsDto view = read(userId, null, NOTE_NOT_LISTED);
			view.setBlogs(listed.blogs());
			return view;
		}
		return read(userId, channel.getId(), String.format(NOTE_CONNECTED, blog.getName()));
	}

	// The switch. It can be on before the blog is connected; posts start once all three are there.
	private VideoChannelsDto turn(String userId, VideoChannelDto channel, boolean on) {
		if (on && channel.isBlogLaptop()) {
			return read(userId, null, NOTE_LAPTOP);
		}
		dao.setBlogOn(userId, channel.getId(), on);
		boolean ready = VideoChannelServiceImple.SIGNIN_OK.equals(channel.getBlogSignin()) && !blank(channel.getBlogId());
		return read(userId, channel.getId(), !on ? NOTE_OFF : ready ? NOTE_ON : NOTE_ON_NOT_READY);
	}

	@Override
	public VideoChannelsDto blogs(VideoChannelDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		String userId = RequestHeaderUtil.getUserId();
		VideoChannelDto channel = VideoChannelServiceImple.ownChannelRow(dao, userId, request);
		Listed listed = listed(userId, channel.getId());
		if (listed.note() != null) {
			return read(userId, null, listed.note());
		}
		if (blank(channel.getBlogId())) {
			return chosen(userId, channel.getId(), listed.blogs());
		}
		VideoChannelsDto view = read(userId, null, null);
		view.setBlogs(listed.blogs());
		return view;
	}

	@Override
	public VideoChannelsDto posts(VideoChannelDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		String userId = RequestHeaderUtil.getUserId();
		VideoChannelsDto view = read(userId, null, null);
		view.setBlogPosts(posts.findForChannel(VideoChannelServiceImple.ownChannelRow(dao, userId, request).getId()));
		return view;
	}

	@Override
	public VideoChannelsDto check(VideoChannelDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		String userId = RequestHeaderUtil.getUserId();
		String id = VideoChannelServiceImple.ownChannelRow(dao, userId, request).getId();
		BlogSignin kept = dao.findBlogSignin(userId, id);
		if (kept == null) {
			return read(userId, null, NOTE_SIGNIN_NONE);
		}
		if (!cipher.isConfigured()) {
			return read(userId, null, VideoChannelServiceImple.NOTE_CONNECT_NO_KEY);
		}
		try {
			if (token(id, kept.stored()) == null) {
				return read(userId, null, NOTE_SIGNIN_ENDED);
			}
			dao.saveBlogSigninCheck(id, VideoChannelServiceImple.SIGNIN_OK);
			return read(userId, null, NOTE_SIGNIN_OK);
		} catch (ExternalApiException e) {
			LOGGER.warn("A channel's blog sign-in could not be checked (" + e.code() + ")");
			return read(userId, null, VideoChannelServiceImple.NOTE_SIGNIN_UNSURE);
		}
	}

	@Override
	public VideoChannelsDto forget(VideoChannelDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		String userId = RequestHeaderUtil.getUserId();
		return read(userId, null, dao.clearBlog(userId, VideoChannelServiceImple.ownChannelRow(dao, userId, request).getId()) ? NOTE_FORGOTTEN : NOTE_SIGNIN_NONE);
	}

	@Override
	public void checkDue(Instant now) {
		if (!cipher.isConfigured()) {
			return;
		}
		for (BlogSignin one : dao.findBlogSigninsDue(now.minus(VideoChannelServiceImple.SIGNIN_CHECK_EVERY))) {
			try {
				String token = token(one.channelId(), one.stored());
				if (token == null) {
					continue;
				}
				if (one.on() && one.blogId() != null) {
					counts.saveBlog(one.channelId(), LocalDate.now(clock), posts.countOnline(one.channelId()), blogger.pageViews(token, one.blogId()));
				}
				// Marked only after the count, so a count Blogger did not give is tried again at the next look.
				dao.saveBlogSigninCheck(one.channelId(), VideoChannelServiceImple.SIGNIN_OK);
			} catch (RuntimeException e) {
				LOGGER.warn("A channel's blog could not be looked at (" + e.getClass().getSimpleName() + ")");
			}
		}
	}

	@Override
	public Access access(String userId, String channelId) {
		BlogSignin kept = cipher.isConfigured() ? dao.findBlogSignin(userId, channelId) : null;
		String token = kept == null ? null : token(channelId, kept.stored());
		return token == null ? null : new Access(token, kept.blogId());
	}

	// A short-lived token from the kept blog sign-in; null when Google no longer accepts it (saved as ended). It is never logged or returned.
	private String token(String channelId, String stored) {
		JsonNode signin = VideoChannelServiceImple.signin(cipher.decrypt(stored));
		if (signin == null) {
			LOGGER.warn("A channel's blog sign-in cannot be read on this server");
			dao.saveBlogSigninCheck(channelId, VideoChannelServiceImple.SIGNIN_ENDED);
			return null;
		}
		try {
			return google.access(signin.path("clientId").asText(""), signin.path("clientSecret").asText(""), signin.path("refreshToken").asText("")).token();
		} catch (ExternalApiException e) {
			if (e.code() != Code.AUTH_REFUSED) {
				throw e;
			}
			dao.saveBlogSigninCheck(channelId, VideoChannelServiceImple.SIGNIN_ENDED);
			return null;
		}
	}

	// The blogs of the channel's connected account, or the reason they could not be read.
	private record Listed(List<ChannelBlogDto> blogs, String note) {
	}

	private Listed listed(String userId, String channelId) {
		BlogSignin kept = dao.findBlogSignin(userId, channelId);
		if (kept == null) {
			return new Listed(List.of(), NOTE_SIGNIN_NONE);
		}
		if (!cipher.isConfigured()) {
			return new Listed(List.of(), VideoChannelServiceImple.NOTE_CONNECT_NO_KEY);
		}
		try {
			String token = token(channelId, kept.stored());
			return token == null ? new Listed(List.of(), NOTE_SIGNIN_ENDED) : new Listed(usable(blogger.blogs(token)), null);
		} catch (ExternalApiException e) {
			LOGGER.warn("Blogger did not list a channel's blogs (" + e.code() + ")");
			return new Listed(List.of(), e.code() == Code.AUTH_REFUSED ? NOTE_SIGNIN_ENDED : bloggerNote(e));
		}
	}

	// No blog chosen yet: the only blog of the account is taken, several are offered, none is said.
	private VideoChannelsDto chosen(String userId, String channelId, List<ChannelBlogDto> blogs) {
		if (blogs.size() == 1 && dao.saveBlog(userId, channelId, blogs.get(0).getId(), blogs.get(0).getUrl(), blogs.get(0).getName())) {
			return read(userId, channelId, String.format(NOTE_CONNECTED, blogs.get(0).getName()));
		}
		VideoChannelsDto view = read(userId, channelId, blogs.isEmpty() ? NOTE_NO_BLOGS : NOTE_PICK);
		view.setBlogs(blogs);
		return view;
	}

	// Blogger's blogs as the app keeps them: https address with its closing slash, a one-line name. One whose address cannot be kept is left out.
	private static List<ChannelBlogDto> usable(List<BloggerClient.Blog> found) {
		List<ChannelBlogDto> blogs = new ArrayList<>();
		for (BloggerClient.Blog one : found) {
			String url = one.url().trim().toLowerCase(Locale.ROOT).replaceFirst("^http://", "https://");
			url = url.endsWith("/") ? url : url + "/";
			if (!BLOG_URL.matcher(url).matches()) {
				continue;
			}
			String name = VideoChannelServiceImple.named(one.name());
			ChannelBlogDto blog = new ChannelBlogDto();
			blog.setId(one.id());
			blog.setUrl(url);
			blog.setName(name.length() > NAME_MAX ? name.substring(0, NAME_MAX) : name);
			blogs.add(blog);
		}
		return blogs;
	}

	private static String bloggerNote(ExternalApiException e) {
		return e.code() == Code.CONFIG_ERROR ? NOTE_API_OFF : VideoChannelServiceImple.passing(e) ? NOTE_UNSURE : NOTE_BLOGGER;
	}

	private VideoChannelsDto read(String userId, String savedId, String note) {
		VideoChannelsDto view = new VideoChannelsDto();
		view.setChannels(dao.findCards(userId, LocalDate.now(clock)));
		view.setSavedId(savedId);
		view.setNote(note);
		return view;
	}

	private static boolean blank(String value) {
		return value == null || value.isBlank();
	}
}
