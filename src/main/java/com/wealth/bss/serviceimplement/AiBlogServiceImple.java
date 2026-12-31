package com.wealth.bss.serviceimplement;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthAiKeyDao;
import com.wealth.bss.common.model.dao.IfWealthBlogPostDao;
import com.wealth.bss.common.model.dao.IfWealthBlogPostDao.Listed;
import com.wealth.bss.common.model.dao.IfWealthBlogPostDao.Post;
import com.wealth.bss.common.model.dao.IfWealthBlogPostDao.Saved;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfAiUploadService;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;

// The blog calls of an AI key: list the posts the app has, save one, take one out. The app keeps one blog, the one of its oldest channel.
// A post's text is kept as it was sent; the Blog screen shows it in a closed frame, so nothing in it reaches the app.
@Service
@Order(20)
public class AiBlogServiceImple implements IfAiUploadService {

	private static final KarthiLogger LOGGER = new KarthiLogger(AiBlogServiceImple.class);

	static final String CALL_POSTS = "blog-posts";
	static final String CALL_SAVE = "blog-save";
	static final String CALL_REMOVE = "blog-remove";
	private static final Set<String> CALLS = Set.of(CALL_POSTS, CALL_SAVE, CALL_REMOVE);

	// The same shapes the table checks (migration 0152), with a size on every field.
	private static final Pattern SLUG = Pattern.compile("^[a-z0-9-]{1,100}$");
	private static final Pattern URL = Pattern.compile("^https://rupeekanakku-in[.]blogspot[.]com/[A-Za-z0-9/._~%-]{1,260}$");
	private static final Pattern VIDEO_ID = Pattern.compile("^[A-Za-z0-9_-]{11}$");
	private static final Pattern CONTROL = Pattern.compile("\\p{Cntrl}");
	static final int TITLE_MAX = 200;
	static final int LABELS_MAX = 20;
	static final int LABEL_MAX = 60;
	static final int HTML_BYTES_MAX = 80_000;
	static final int REMOVES_A_DAY = 5;
	private static final Instant EARLIEST = Instant.parse("2020-01-01T00:00:00Z");
	private static final Duration AHEAD_MAX = Duration.ofDays(730);

	static final String NOTE_NO_CHANNEL = "Send channelId. The start call lists the channels.";
	static final String NOTE_NO_BLOG = "The app keeps the blog of one channel only, and it is not this one.";
	static final String NOTE_SLUG = "Send data.slug: 1 to 100 small letters, digits or hyphens.";
	static final String NOTE_NO_POST = "The app has no post with this slug.";
	static final String NOTE_TITLE = "Send data.title: 1 to 200 letters on one line.";
	static final String NOTE_LABELS = "data.labels is a list of at most 20 topics of 1 to 60 letters each.";
	static final String NOTE_URL = "data.url is the post's address on the blog: https://rupeekanakku-in.blogspot.com/… without spaces.";
	static final String NOTE_VIDEO = "data.videoId is the 11 letters of a YouTube video id, or left out.";
	static final String NOTE_TALL = "data.videoTall is true or false.";
	static final String NOTE_ONLINE_AT = "Send data.onlineAt: the time the post is or goes online, with its offset, like 2026-12-27T17:00:00+05:30.";
	static final String NOTE_HTML = "Send data.html: the post's text, not empty.";
	static final String NOTE_HTML_BIG = "data.html is too large: 80,000 bytes at most.";
	static final String NOTE_LAST = "The last post is not taken out. A blog page without posts is a fault of the sender.";
	static final String NOTE_REMOVE_CAP = "This key has taken out 5 posts today. Take out more tomorrow.";
	static final String NOTE_NOT_NOW = "The app could not do this just now. Try again in a while.";

	private final IfWealthBlogPostDao posts;
	private final IfWealthAiKeyDao keys;
	private final Clock clock;

	@Autowired
	public AiBlogServiceImple(IfWealthBlogPostDao posts, IfWealthAiKeyDao keys) {
		this(posts, keys, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)));
	}

	AiBlogServiceImple(IfWealthBlogPostDao posts, IfWealthAiKeyDao keys, Clock clock) {
		this.posts = posts;
		this.keys = keys;
		this.clock = clock;
	}

	// A refusal with its reason in plain words.
	private static final class Refusal extends RuntimeException {

		private static final long serialVersionUID = 1L;

		Refusal(String note) {
			super(note);
		}
	}

	@Override
	public boolean handles(String call) {
		return call != null && CALLS.contains(call);
	}

	@Override
	public List<Map<String, String>> help() {
		List<Map<String, String>> help = new ArrayList<>();
		help.add(entry(CALL_POSTS, "The blog posts the app has for the channel, newest first, without their text but with its size and SHA-256, so you see which differ from yours. "
				+ "With a slug: that one post with its text.", "channelId; data: slug (optional)",
				"posts: slug, title, labels, url, videoId, videoTall, online, onlineAt, htmlBytes, htmlSha256; with a slug also html"));
		help.add(entry(CALL_SAVE, "Saves one blog post under its slug, new or changed, exactly as it is on the blog. Send a post only once it is online or scheduled there. The text is kept as sent.",
				"channelId; data: slug, title, labels (list), url (the post's address on the blog), videoId (optional), videoTall (true for a Short), onlineAt (time with offset), html (at most 80,000 bytes)",
				"slug, saved (new, changed or unchanged), online, onlineAt"));
		help.add(entry(CALL_REMOVE, "Takes out a post that is no longer online or scheduled on the blog. At most 5 a day, and never the last post.", "channelId; data: slug", "slug, removed"));
		return help;
	}

	private static Map<String, String> entry(String call, String does, String send, String returns) {
		Map<String, String> entry = new LinkedHashMap<>();
		entry.put("call", call);
		entry.put("does", does);
		entry.put("send", send);
		entry.put("returns", returns);
		return entry;
	}

	@Override
	public AiCallResultDto handle(Caller caller, AiCallRequestDto request) {
		String call = request == null || request.getCall() == null ? "" : request.getCall();
		try {
			if (caller == null || caller.channel() == null || caller.channel().getId() == null) {
				return refused(call, NOTE_NO_CHANNEL);
			}
			// The blog has no channel of its own in the table: it is the oldest channel's.
			String blogChannel = posts.firstChannelId();
			if (blogChannel == null || !blogChannel.equalsIgnoreCase(caller.channel().getId())) {
				return refused(call, NOTE_NO_BLOG);
			}
			Map<String, Object> data = request.getData() == null ? Map.of() : request.getData();
			return switch (call) {
				case CALL_POSTS -> list(caller, data);
				case CALL_SAVE -> save(caller, data);
				case CALL_REMOVE -> remove(caller, data);
				default -> refused(call, "This call is not one of the blog calls.");
			};
		} catch (Refusal e) {
			return refused(call, e.getMessage());
		} catch (RuntimeException e) {
			LOGGER.warn("A blog call could not be done (" + call + ", " + e.getClass().getSimpleName() + ")");
			return refused(call, NOTE_NOT_NOW);
		}
	}

	private AiCallResultDto list(Caller caller, Map<String, Object> data) {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("channelId", caller.channel().getId());
		List<Map<String, Object>> list = new ArrayList<>();
		if (data.get("slug") != null) {
			String slug = slug(data);
			Post post = posts.findOne(slug).orElseThrow(() -> new Refusal(NOTE_NO_POST));
			Map<String, Object> one = fields(post);
			one.put("html", post.html());
			list.add(one);
			out.put("posts", list);
			return ok(CALL_POSTS, "Read the blog post " + slug, out);
		}
		for (Listed listed : posts.findListed()) {
			Map<String, Object> one = fields(listed.post());
			one.put("htmlBytes", listed.htmlBytes());
			one.put("htmlSha256", listed.htmlSha256());
			list.add(one);
		}
		out.put("posts", list);
		return ok(CALL_POSTS, list.size() + " blog posts", out);
	}

	private AiCallResultDto save(Caller caller, Map<String, Object> data) {
		String slug = slug(data);
		Post post = new Post(slug, title(data.get("title")), labels(data.get("labels")), url(data.get("url")), videoId(data.get("videoId")), tall(data.get("videoTall")),
				onlineAt(data.get("onlineAt")), html(data.get("html")));
		Saved saved = posts.save(post);
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("slug", slug);
		out.put("saved", saved.name().toLowerCase(Locale.ROOT));
		out.put("online", !post.onlineAt().isAfter(Instant.now(clock)));
		out.put("onlineAt", offset(post.onlineAt()));
		return ok(CALL_SAVE, switch (saved) {
			case NEW -> "New blog post saved: " + slug;
			case CHANGED -> "Blog post changed: " + slug;
			case UNCHANGED -> "Blog post already the same: " + slug;
		}, out);
	}

	private AiCallResultDto remove(Caller caller, Map<String, Object> data) {
		String slug = slug(data);
		if (posts.findOne(slug).isEmpty()) {
			throw new Refusal(NOTE_NO_POST);
		}
		if (posts.count() <= 1) {
			throw new Refusal(NOTE_LAST);
		}
		Instant todayStart = LocalDate.now(clock).atStartOfDay(clock.getZone()).toInstant();
		if (keys.countCalls(caller.keyId(), CALL_REMOVE, todayStart) >= REMOVES_A_DAY) {
			throw new Refusal(NOTE_REMOVE_CAP);
		}
		// Two removals at once: the statement itself never takes the last post.
		if (!posts.remove(slug)) {
			throw new Refusal(posts.findOne(slug).isEmpty() ? NOTE_NO_POST : NOTE_LAST);
		}
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("slug", slug);
		out.put("removed", true);
		return ok(CALL_REMOVE, "Blog post taken out: " + slug, out);
	}

	private Map<String, Object> fields(Post post) {
		Map<String, Object> one = new LinkedHashMap<>();
		one.put("slug", post.slug());
		one.put("title", post.title());
		one.put("labels", post.labels());
		one.put("url", post.url());
		one.put("videoId", post.videoId());
		one.put("videoTall", post.videoTall());
		one.put("online", !post.onlineAt().isAfter(Instant.now(clock)));
		one.put("onlineAt", offset(post.onlineAt()));
		return one;
	}

	// India time with its offset, as the Blog screen gets it.
	private String offset(Instant at) {
		return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(at.atZone(clock.getZone()));
	}

	private static String slug(Map<String, Object> data) {
		if (!(data.get("slug") instanceof String slug) || !SLUG.matcher(slug).matches()) {
			throw new Refusal(NOTE_SLUG);
		}
		return slug;
	}

	private static String title(Object value) {
		String title = value instanceof String text ? text.strip() : "";
		if (title.isEmpty() || title.length() > TITLE_MAX || CONTROL.matcher(title).find()) {
			throw new Refusal(NOTE_TITLE);
		}
		return title;
	}

	// No list sent = no topics. A topic sent twice is kept once.
	private static List<String> labels(Object value) {
		if (value == null) {
			return List.of();
		}
		if (!(value instanceof List<?> items) || items.size() > LABELS_MAX) {
			throw new Refusal(NOTE_LABELS);
		}
		Set<String> labels = new LinkedHashSet<>();
		for (Object item : items) {
			String label = item instanceof String text ? text.strip() : "";
			if (label.isEmpty() || label.length() > LABEL_MAX || CONTROL.matcher(label).find()) {
				throw new Refusal(NOTE_LABELS);
			}
			labels.add(label);
		}
		return new ArrayList<>(labels);
	}

	private static String url(Object value) {
		if (!(value instanceof String url) || !URL.matcher(url).matches()) {
			throw new Refusal(NOTE_URL);
		}
		return url;
	}

	private static String videoId(Object value) {
		if (value == null || value instanceof String text && text.isEmpty()) {
			return null;
		}
		if (!(value instanceof String id) || !VIDEO_ID.matcher(id).matches()) {
			throw new Refusal(NOTE_VIDEO);
		}
		return id;
	}

	private static boolean tall(Object value) {
		if (value == null) {
			return false;
		}
		if (value instanceof Boolean tall) {
			return tall;
		}
		throw new Refusal(NOTE_TALL);
	}

	private Instant onlineAt(Object value) {
		try {
			Instant at = value instanceof String text ? OffsetDateTime.parse(text.strip()).toInstant() : null;
			if (at == null || at.isBefore(EARLIEST) || at.isAfter(Instant.now(clock).plus(AHEAD_MAX))) {
				throw new Refusal(NOTE_ONLINE_AT);
			}
			return at;
		} catch (DateTimeParseException e) {
			throw new Refusal(NOTE_ONLINE_AT);
		}
	}

	// Kept as sent. The database cannot hold a zero character, so a text with one is not a post.
	private static String html(Object value) {
		if (!(value instanceof String html) || html.isBlank() || html.indexOf('\u0000') >= 0) {
			throw new Refusal(NOTE_HTML);
		}
		if (html.getBytes(StandardCharsets.UTF_8).length > HTML_BYTES_MAX) {
			throw new Refusal(NOTE_HTML_BIG);
		}
		return html;
	}

	private static AiCallResultDto ok(String call, String note, Map<String, Object> data) {
		AiCallResultDto result = new AiCallResultDto();
		result.setCall(call);
		result.setOk(true);
		result.setCode("ok");
		result.setNote(note);
		result.setData(new LinkedHashMap<>(data));
		return result;
	}

	private static AiCallResultDto refused(String call, String note) {
		AiCallResultDto result = new AiCallResultDto();
		result.setCall(call);
		result.setOk(false);
		result.setCode("refused");
		result.setNote(note);
		return result;
	}
}
