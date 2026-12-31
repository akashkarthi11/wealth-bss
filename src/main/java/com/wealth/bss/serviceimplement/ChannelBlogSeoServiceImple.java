package com.wealth.bss.serviceimplement;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao.BlogSeoDue;
import com.wealth.bss.config.BloggerClient;
import com.wealth.bss.config.BloggerClient.LivePost;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.config.SearchConsoleClient;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfChannelBlogSeoService;
import com.wealth.bss.serviceinterface.IfChannelBlogService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.videoideas.ChannelBlogFixDto;
import com.wealth.common.model.dto.videoideas.ChannelBlogSeoDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoChannelsDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// The rules are fixed here and the same for every blog. A run only ever replaces its own "Read next" block in a post; the rest of the text is never written.
@Service
public class ChannelBlogSeoServiceImple implements IfChannelBlogSeoService {

	private static final KarthiLogger LOGGER = new KarthiLogger(ChannelBlogSeoServiceImple.class);
	static final String NOTE_STARTED = "The SEO run has started. It takes a minute or two; the result shows here after that.";
	static final String NOTE_RUNNING = "An SEO run for this blog is already going on.";
	static final String NOTE_OFF = "The blog is switched off for this channel, so there is nothing to run.";
	static final String NOTE_NOT_CONNECTED = "The app keeps no working blog sign-in with a chosen blog for this channel, so there is nothing to run.";
	static final String NOTE_SIGNIN = "Google no longer accepts the blog sign-in. Connect the blog again.";
	static final String NOTE_BLOGGER_OFF = "The Blogger API is not switched on in the app's Google project.";
	static final String NOTE_BLOGGER = "Blogger could not be reached. Nothing was changed in this run.";
	static final String NOTE_NO_SEARCH = "The blog sign-in does not cover Google Search yet. Connect the blog again and allow it.";
	static final String NOTE_SEARCH_OFF = "The Search Console API is not switched on in the app's Google project.";
	static final String NOTE_SEARCH_REFUSED = "Google Search Console does not accept this blog for the signed-in account.";
	static final String NOTE_SEARCH_LATER = "Google Search could not be asked just now. It is asked again at the next run.";
	static final Duration EVERY = Duration.ofHours(20);
	static final int NEXT = 3;
	static final int UPDATES_MAX = 25;
	static final int ASK_MAX = 50;
	static final int FIX_MAX = 40;
	static final String TAMIL = "தமிழ்";
	private static final String NEXT_ENGLISH = "Read next";
	private static final String NEXT_TAMIL = "அடுத்து படிக்க";
	private static final String SOURCE_LINE = "<p><small>";
	private static final Pattern BLOCK = Pattern.compile("(?s)<div class=\"rb-next\".*?</div>\\s*");
	private static final Pattern HREF = Pattern.compile("href=\"([^\"]+)\"");
	private static final Pattern TAG = Pattern.compile("(?s)<[^>]+>");
	private static final Pattern HEADING = Pattern.compile("(?i)<\\s*h2\\b");
	private static final Pattern PARAGRAPH = Pattern.compile("(?is)<\\s*p\\b[^>]*>(.*?)<\\s*/\\s*p\\s*>");
	private static final Pattern VIDEO = Pattern.compile("(?is)<\\s*iframe\\b[^>]+youtube(-nocookie)?[.]com/embed/");
	private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");
	private static final ObjectMapper JSON = new ObjectMapper();

	private final IfWealthVideoChannelDao dao;
	private final IfChannelBlogService blog;
	private final BloggerClient blogger;
	private final SearchConsoleClient search;
	private final IfRequestContextService requestContextService;
	private final Clock clock;
	private final Executor worker;
	private final Set<String> running = ConcurrentHashMap.newKeySet();

	@Autowired
	public ChannelBlogSeoServiceImple(IfWealthVideoChannelDao dao, IfChannelBlogService blog, BloggerClient blogger, SearchConsoleClient search, IfRequestContextService requestContextService) {
		this(dao, blog, blogger, search, requestContextService, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)), Executors.newSingleThreadExecutor(runnable -> {
			Thread thread = new Thread(runnable, "blog-seo");
			thread.setDaemon(true);
			return thread;
		}));
	}

	ChannelBlogSeoServiceImple(IfWealthVideoChannelDao dao, IfChannelBlogService blog, BloggerClient blogger, SearchConsoleClient search, IfRequestContextService requestContextService, Clock clock,
			Executor worker) {
		this.dao = dao;
		this.blog = blog;
		this.blogger = blogger;
		this.search = search;
		this.requestContextService = requestContextService;
		this.clock = clock;
		this.worker = worker;
	}

	@Override
	public VideoChannelsDto run(VideoChannelDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		String userId = RequestHeaderUtil.getUserId();
		VideoChannelDto channel = VideoChannelServiceImple.ownChannelRow(dao, userId, request);
		String note;
		if (!VideoChannelServiceImple.SIGNIN_OK.equals(channel.getBlogSignin()) || channel.getBlogId() == null || channel.getBlogId().isBlank()) {
			note = NOTE_NOT_CONNECTED;
		} else if (!channel.isBlogOn() && !channel.isBlogLaptop()) {
			note = NOTE_OFF;
		} else if (!running.add(channel.getId())) {
			note = NOTE_RUNNING;
		} else {
			worker.execute(() -> guarded(userId, channel));
			note = NOTE_STARTED;
		}
		VideoChannelsDto view = new VideoChannelsDto();
		view.setChannels(dao.findCards(userId, LocalDate.now(clock)));
		view.setNote(note);
		return view;
	}

	@Override
	public void runDue(Instant now) {
		List<BlogSeoDue> all;
		try {
			all = dao.findBlogSeoDue(now.minus(EVERY));
		} catch (RuntimeException e) {
			LOGGER.warn("The blogs due for an SEO run could not be read (" + e.getClass().getSimpleName() + ")");
			return;
		}
		for (BlogSeoDue due : all) {
			VideoChannelDto channel = dao.findByUser(due.userId()).stream().filter(one -> one.getId().equals(due.channelId())).findFirst().orElse(null);
			if (channel != null && running.add(channel.getId())) {
				guarded(due.userId(), channel);
			}
		}
	}

	// One run that never throws; the channel is free for the next run when it ends.
	private void guarded(String userId, VideoChannelDto channel) {
		try {
			dao.saveBlogSeo(channel.getId(), json(runOne(userId, channel)));
		} catch (RuntimeException e) {
			LOGGER.warn("A blog's SEO run did not finish (" + e.getClass().getSimpleName() + ")");
		} finally {
			running.remove(channel.getId());
		}
	}

	// What the run found. When Blogger cannot be asked, the figures of the run before stay and the note says why.
	ChannelBlogSeoDto runOne(String userId, VideoChannelDto channel) {
		String at = STAMP.format(Instant.now(clock).atZone(clock.getZone()));
		IfChannelBlogService.Access access;
		List<LivePost> live;
		try {
			access = blog.access(userId, channel.getId());
			if (access == null || access.blogId() == null) {
				return failed(channel, at, NOTE_SIGNIN);
			}
			live = new ArrayList<>(blogger.livePosts(access.token(), access.blogId()));
		} catch (ExternalApiException e) {
			LOGGER.warn("A blog's online posts could not be read for its SEO run (" + e.code() + ")");
			return failed(channel, at, e.code() == Code.CONFIG_ERROR ? NOTE_BLOGGER_OFF : e.code() == Code.AUTH_REFUSED ? NOTE_SIGNIN : NOTE_BLOGGER);
		}
		ChannelBlogSeoDto seo = new ChannelBlogSeoDto();
		seo.setRanAt(at);
		seo.setOk(true);
		seo.setOnline(live.size());
		writeLinks(access, live);
		seo.setLinked((int) live.stream().filter(post -> BLOCK.matcher(post.content()).find()).count());
		boolean twoLanguages = live.stream().anyMatch(ChannelBlogSeoServiceImple::tamil) && live.stream().anyMatch(post -> !tamil(post));
		String site = site(channel.getBlogUrl());
		for (LivePost post : live) {
			for (String point : faults(post, live, channel.getBlogTopics(), site, twoLanguages)) {
				if (seo.getToFix().size() < FIX_MAX) {
					ChannelBlogFixDto fix = new ChannelBlogFixDto();
					fix.setTitle(post.title());
					fix.setUrl(post.url());
					fix.setPoint(point);
					seo.getToFix().add(fix);
				}
			}
		}
		askGoogle(access.token(), channel, site, live, at, seo);
		return seo;
	}

	// Writes the "Read next" block into the posts whose block is not the one wanted, at most UPDATES_MAX in a run. A post Blogger refuses is left as it is.
	private void writeLinks(IfChannelBlogService.Access access, List<LivePost> live) {
		int changed = 0;
		for (int i = 0; i < live.size() && changed < UPDATES_MAX; i++) {
			LivePost post = live.get(i);
			String wanted = withNext(post, live);
			if (same(wanted, post.content())) {
				continue;
			}
			changed++;
			try {
				String kept = blogger.content(access.token(), access.blogId(), post.id(), wanted);
				live.set(i, new LivePost(post.id(), post.url(), post.title(), kept.isBlank() ? wanted : kept, post.labels()));
			} catch (ExternalApiException e) {
				LOGGER.warn("A post's Read next links were not written (" + e.code() + ")");
			}
		}
	}

	// The sitemap, then what Google says about each online post. A post not asked about in this run keeps what the run before knew.
	private void askGoogle(String token, VideoChannelDto channel, String site, List<LivePost> live, String at, ChannelBlogSeoDto seo) {
		if (!channel.isBlogSearch() || site.isEmpty()) {
			seo.setGoogleNote(NOTE_NO_SEARCH);
			return;
		}
		List<String> before = channel.getBlogSeo() == null ? List.of() : channel.getBlogSeo().getListedUrls();
		try {
			search.sendSitemap(token, site, site + "sitemap.xml");
			seo.setSitemapAt(at);
			for (LivePost post : live.subList(0, Math.min(ASK_MAX, live.size()))) {
				boolean listed = listed(search.coverage(token, site, post.url()));
				seo.setAsked(seo.getAsked() + 1);
				if (listed) {
					seo.getListedUrls().add(post.url());
				}
			}
		} catch (ExternalApiException e) {
			LOGGER.warn("Google Search was not asked about a blog (" + e.code() + ")");
			seo.setGoogleNote(e.code() == Code.CONFIG_ERROR ? NOTE_SEARCH_OFF : e.code() == Code.REFUSED || e.code() == Code.AUTH_REFUSED ? NOTE_SEARCH_REFUSED : NOTE_SEARCH_LATER);
		}
		live.stream().skip(seo.getAsked()).map(LivePost::url).filter(before::contains).forEach(seo.getListedUrls()::add);
		seo.setListed(seo.getListedUrls().size());
	}

	// The blog's address as Google Search knows it: https, closed with a slash; empty when the channel has none.
	static String site(String blogUrl) {
		String site = blogUrl == null ? "" : blogUrl.strip().replaceFirst("^http://", "https://");
		return site.isEmpty() || site.endsWith("/") ? site : site + "/";
	}

	private static ChannelBlogSeoDto failed(VideoChannelDto channel, String at, String note) {
		ChannelBlogSeoDto seo = channel.getBlogSeo() == null ? new ChannelBlogSeoDto() : channel.getBlogSeo();
		seo.setRanAt(at);
		seo.setOk(false);
		seo.setNote(note);
		return seo;
	}

	private static String json(ChannelBlogSeoDto seo) {
		try {
			return JSON.writeValueAsString(seo);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("The SEO result could not be written", e);
		}
	}

	// Google lists a page when its words say indexed, and not "not indexed".
	static boolean listed(String state) {
		String words = state == null ? "" : state.toLowerCase(Locale.ROOT);
		return words.contains("indexed") && !words.contains("not indexed");
	}

	static boolean tamil(LivePost post) {
		return post.labels().contains(TAMIL);
	}

	// A post's main topic: its first topic that is not the language mark.
	static String topic(LivePost post) {
		return post.labels().stream().filter(label -> !TAMIL.equals(label)).findFirst().orElse(post.labels().isEmpty() ? "" : post.labels().get(0));
	}

	static List<String> links(String html) {
		List<String> links = new ArrayList<>();
		Matcher href = HREF.matcher(html);
		while (href.find()) {
			links.add(href.group(1).replaceFirst("^http:", "https:"));
		}
		return links;
	}

	private static String plain(String html) {
		return TAG.matcher(html).replaceAll(" ").replace("&amp;", "&").replaceAll("\\s+", " ").trim();
	}

	// The same words and the same links: Blogger may keep the spaces and tags of a text a little differently.
	static boolean same(String one, String other) {
		return plain(one).equals(plain(other)) && links(one).equals(links(other));
	}

	// Up to NEXT online posts in the same language. The one after this post in the ring always comes in, so every post is linked from another one.
	static List<LivePost> readNext(LivePost post, List<LivePost> live) {
		List<LivePost> ring = live.stream().filter(one -> tamil(one) == tamil(post)).sorted(Comparator.comparing((LivePost one) -> topic(one) + one.url())).toList();
		int at = ring.indexOf(post);
		List<LivePost> after = new ArrayList<>(ring.subList(at + 1, ring.size()));
		after.addAll(ring.subList(0, Math.max(at, 0)));
		List<String> linked = links(BLOCK.matcher(post.content()).replaceAll(""));
		List<LivePost> free = after.stream().filter(one -> !linked.contains(one.url())).toList();
		Set<LivePost> next = new LinkedHashSet<>();
		if (!free.isEmpty() && !after.isEmpty() && free.get(0) == after.get(0)) {
			next.add(free.get(0));
		}
		free.stream().filter(one -> topic(one).equals(topic(post))).forEach(next::add);
		next.addAll(free);
		return next.stream().limit(NEXT).toList();
	}

	// The post's text with the block wanted now: before its closing source line when it has one, else at the end.
	static String withNext(LivePost post, List<LivePost> live) {
		String base = BLOCK.matcher(post.content()).replaceAll("");
		List<LivePost> next = readNext(post, live);
		if (next.isEmpty()) {
			return base;
		}
		StringBuilder block = new StringBuilder("<div class=\"rb-next\"><h2>").append(tamil(post) ? NEXT_TAMIL : NEXT_ENGLISH).append("</h2><ul>");
		next.forEach(one -> block.append("<li><a href=\"").append(one.url()).append("\">").append(one.title().replace("&", "&amp;").replace("<", "&lt;")).append("</a></li>"));
		block.append("</ul></div>\n\n");
		int at = base.lastIndexOf(SOURCE_LINE);
		return at < 0 ? base.stripTrailing() + "\n\n" + block : base.substring(0, at) + block + base.substring(at);
	}

	// The points of one online post that need new text. Missing links between posts are not points: the run writes those itself.
	static List<String> faults(LivePost post, List<LivePost> live, List<String> topics, String site, boolean twoLanguages) {
		List<String> out = new ArrayList<>();
		String base = BLOCK.matcher(post.content()).replaceAll("");
		int letters = post.title().codePointCount(0, post.title().length());
		if (letters > AiChannelBlogServiceImple.TITLE_MAX) {
			out.add("The title has " + letters + " letters, more than " + AiChannelBlogServiceImple.TITLE_MAX + ": Google cuts it in the results.");
		}
		Matcher heading = HEADING.matcher(base);
		int headings = 0;
		int firstHeading = base.length();
		while (heading.find()) {
			firstHeading = headings == 0 ? heading.start() : firstHeading;
			headings++;
		}
		Matcher paragraph = PARAGRAPH.matcher(base.substring(0, firstHeading));
		if (!paragraph.find() || TAG.matcher(paragraph.group(1)).replaceAll(" ").isBlank()) {
			out.add("The answer is not in the first lines, before the first heading.");
		}
		if (headings < AiChannelBlogServiceImple.HEADINGS_MIN) {
			out.add("The post has " + headings + (headings == 1 ? " heading" : " headings") + ", fewer than " + AiChannelBlogServiceImple.HEADINGS_MIN + ".");
		}
		if (!VIDEO.matcher(base).find()) {
			out.add("No video in the post.");
		}
		List<String> linked = links(base);
		String posts = site.isEmpty() ? "" : site + "20";
		for (String link : linked) {
			if (!posts.isEmpty() && link.startsWith(posts) && live.stream().noneMatch(one -> one.url().equals(link))) {
				out.add("Links to a post that is not online: " + link.substring(site.length() - 1));
			}
		}
		if (!topics.isEmpty() && post.labels().isEmpty()) {
			out.add("The post has no topic.");
		}
		for (String label : post.labels()) {
			if (!topics.isEmpty() && !topics.contains(label)) {
				out.add("The topic \"" + label + "\" is not one of this channel's topics.");
			}
		}
		if (twoLanguages && live.stream().noneMatch(one -> tamil(one) != tamil(post) && linked.contains(one.url()))) {
			out.add(tamil(post) ? "No link to the English version of this post." : "No link to a Tamil version of this post.");
		}
		return out;
	}
}
