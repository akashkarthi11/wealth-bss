package com.wealth.bss.serviceimplement;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthVideoBlogPostDao;
import com.wealth.bss.common.model.dao.IfWealthVideoBlogPostDao.Row;
import com.wealth.bss.common.model.dao.IfWealthVideoUploadDao;
import com.wealth.bss.common.model.dao.IfWealthVideoUploadDao.Upload;
import com.wealth.bss.config.BloggerClient;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.YoutubeClient;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfAiUploadService;
import com.wealth.bss.serviceinterface.IfChannelBlogService;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;

// The blog calls for a channel whose own blog is on: check a video's post against the fixed rules, then the app itself puts it on Blogger.
// The AI never gets the blog's sign-in. The oldest channel's blog is written by the laptop and keeps its own calls (AiBlogServiceImple).
@Service
@Order(15)
public class AiChannelBlogServiceImple implements IfAiUploadService {

	private static final KarthiLogger LOGGER = new KarthiLogger(AiChannelBlogServiceImple.class);
	static final String CALL_CHECK = "blog-check";
	static final String CALL_PUBLISH = "blog-publish";
	private static final Set<String> CALLS = Set.of(CALL_CHECK, CALL_PUBLISH);

	// A post goes online this long after its video.
	static final Duration AFTER_VIDEO = Duration.ofMinutes(15);
	static final int TITLE_MAX = 70;
	static final int LABELS_MAX = 3;
	static final int LABEL_MAX = 60;
	static final int HEADINGS_MIN = 3;
	static final int HTML_BYTES_MAX = 80_000;
	private static final int ID_LENGTH = 36;
	private static final int SLUG_MAX = 100;
	static final String LINK_LABEL = "Written guide: ";

	static final String NOTE_NO_IDEA = "Name the idea (ideaId).";
	static final String NOTE_LAPTOP = "The owner's laptop writes this channel's blog posts (blog-save). These calls are for a channel whose own blog is on.";
	static final String NOTE_OFF = "The owner has not switched on a blog post for each video for this channel.";
	static final String NOTE_NOT_CONNECTED = "The app keeps no working blog sign-in with a chosen blog for this channel. The owner has to connect the blog first.";
	static final String NOTE_NO_VIDEO = "This idea has no video on YouTube yet. Its blog post comes after finish.";
	static final String NOTE_CHECK_FIRST = "Pass the post check first (blog-check).";
	static final String NOTE_NO_ADDRESS = "Blogger gave no address for the post. Call blog-publish again in a while.";
	static final String NOTE_NOT_NOW = "The app could not do this just now. Try again in a while.";
	static final String NOTE_LIMIT = "Blogger's limit is used up for now. Try again in a while.";
	static final String NOTE_UNREACHABLE = "Blogger could not be reached just now. Try again in a while.";
	static final String NOT_DONE_NO_RIGHT = "The post's link was not added to the video's description: the channel's YouTube sign-in does not carry the right to change a video.";
	static final String NOT_DONE_FULL = "The post's link was not added to the video's description: it would pass YouTube's 5,000 bytes.";
	static final String NOT_DONE_LATER = "The post's link could not be added to the video's description just now. Call blog-publish again later.";

	private static final String STATE_UPLOADED = "uploaded";
	private static final String STATE_DONE = "done";
	private static final String RIGHT_MANAGE = "manage";
	private static final Pattern UUID = Pattern.compile("^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$");
	private static final Pattern CONTROL = Pattern.compile("\\p{Cntrl}");
	// Parts that run code or load something from outside the post; none of them belongs in a post.
	private static final Pattern RUNS = Pattern.compile("(?is)<\\s*(script|object|embed|form|link|meta|base)\\b|javascript\\s*:|<[^>]*\\son[a-z]+\\s*=");
	private static final Pattern FRAME = Pattern.compile("(?is)<\\s*iframe\\b[^>]*>");
	private static final Pattern FRAME_SOURCE = Pattern.compile("(?is)\\ssrc\\s*=\\s*[\"']([^\"']*)[\"']");
	private static final Pattern HEADING = Pattern.compile("(?i)<\\s*h2\\b");
	private static final Pattern PARAGRAPH = Pattern.compile("(?is)<\\s*p\\b[^>]*>(.*?)<\\s*/\\s*p\\s*>");
	private static final Pattern TAG = Pattern.compile("(?s)<[^>]*>");
	private static final Pattern SLUG = Pattern.compile("^[a-z0-9-]{1,100}$");
	private static final DateTimeFormatter INDIA = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
	private static final ObjectMapper JSON = new ObjectMapper();

	private final IfChannelBlogService blog;
	private final IfWealthVideoBlogPostDao posts;
	private final IfWealthVideoUploadDao uploads;
	private final BloggerClient blogger;
	private final YoutubeClient youtube;
	// The YouTube token of the channel, as the upload calls get it.
	private final Function<Caller, String> youtubeToken;
	private final Clock clock;

	@Autowired
	public AiChannelBlogServiceImple(IfChannelBlogService blog, IfWealthVideoBlogPostDao posts, IfWealthVideoUploadDao uploads, BloggerClient blogger, YoutubeClient youtube, AiUploadServiceImple uploadCalls) {
		this(blog, posts, uploads, blogger, youtube, uploadCalls::token, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)));
	}

	AiChannelBlogServiceImple(IfChannelBlogService blog, IfWealthVideoBlogPostDao posts, IfWealthVideoUploadDao uploads, BloggerClient blogger, YoutubeClient youtube, Function<Caller, String> youtubeToken,
			Clock clock) {
		this.blog = blog;
		this.posts = posts;
		this.uploads = uploads;
		this.blogger = blogger;
		this.youtube = youtube;
		this.youtubeToken = youtubeToken;
		this.clock = clock;
	}

	// A rule said no; the note is the answer's reason.
	private static final class Refusal extends RuntimeException {

		private static final long serialVersionUID = 1L;

		Refusal(String note) {
			super(note, null, false, false);
		}
	}

	// The app posts to this channel's blog: the switch is on, Google accepts the sign-in and a blog is chosen.
	static boolean ready(VideoChannelDto channel) {
		return channel.isBlogOn() && !channel.isBlogLaptop() && VideoChannelServiceImple.SIGNIN_OK.equals(channel.getBlogSignin()) && channel.getBlogId() != null && !channel.getBlogId().isBlank();
	}

	@Override
	public boolean handles(String call) {
		return call != null && CALLS.contains(call);
	}

	@Override
	public List<Map<String, String>> help() {
		List<Map<String, String>> help = new ArrayList<>();
		help.add(AiUploadServiceImple.entry(CALL_CHECK, "For a channel whose blog is on (blog: on): checks the blog post of a video that is on YouTube against the fixed post rules and keeps it for blog-publish. "
				+ "The channel's line is added at the end when it is missing.",
				"channelId, ideaId, data: title, html (the post's text, with this video embedded once in an iframe to https://www.youtube.com/embed/<videoId>), labels (1 to 3 topics; from the channel's blogTopics when it has any)",
				"pass, failed (the broken rules in words), title, labels, htmlBytes, channelLineAdded, onBlog"));
		help.add(AiUploadServiceImple.entry(CALL_PUBLISH, "After a passed blog-check: the app itself puts the post on the channel's blog, timed 15 minutes after the video's public time (at once when that has passed), "
				+ "and adds the post's link to the video's description. Called again for a post that is on the blog, it puts the newly checked text there.",
				"channelId, ideaId", "url, onlineAt, onlineAtIndia, linkAdded, notDone"));
		return help;
	}

	@Override
	public AiCallResultDto handle(Caller caller, AiCallRequestDto request) {
		String call = request == null || request.getCall() == null ? "" : request.getCall();
		try {
			if (caller == null || caller.channel() == null || caller.channel().getId() == null) {
				return AiUploadServiceImple.refused(call, AiBlogServiceImple.NOTE_NO_CHANNEL);
			}
			VideoChannelDto channel = caller.channel();
			if (!ready(channel)) {
				return AiUploadServiceImple.refused(call, channel.isBlogLaptop() ? NOTE_LAPTOP : channel.isBlogOn() ? NOTE_NOT_CONNECTED : NOTE_OFF);
			}
			String ideaId = request.getIdeaId() == null ? "" : request.getIdeaId().trim().toLowerCase(Locale.ROOT);
			if (ideaId.length() != ID_LENGTH || !UUID.matcher(ideaId).matches()) {
				return AiUploadServiceImple.refused(call, NOTE_NO_IDEA);
			}
			Upload upload = uploads.findLive(ideaId);
			boolean onYoutube = upload != null && (STATE_UPLOADED.equals(upload.state()) || STATE_DONE.equals(upload.state())) && upload.videoId() != null;
			if (!onYoutube || !channel.getId().equals(upload.channelId())) {
				return AiUploadServiceImple.refused(call, NOTE_NO_VIDEO);
			}
			Map<String, Object> data = request.getData() == null ? Map.of() : request.getData();
			return switch (call) {
				case CALL_CHECK -> check(channel, upload, data);
				case CALL_PUBLISH -> publish(caller, upload);
				default -> AiUploadServiceImple.refused(call, "This call is not one of the blog calls.");
			};
		} catch (Refusal e) {
			return AiUploadServiceImple.refused(call, e.getMessage());
		} catch (ExternalApiException e) {
			return AiUploadServiceImple.refused(call, bloggerNote(e));
		} catch (RuntimeException e) {
			LOGGER.warn("A channel blog call could not be done (" + call + ", " + e.getClass().getSimpleName() + ")");
			return AiUploadServiceImple.refused(call, NOTE_NOT_NOW);
		}
	}

	private AiCallResultDto check(VideoChannelDto channel, Upload upload, Map<String, Object> data) {
		String title = data.get("title") instanceof String text ? text.strip() : "";
		String sent = data.get("html") instanceof String text ? text.strip() : "";
		List<String> labels = labels(data.get("labels"));
		// The channel's fixed line closes every post; the app adds it when the text does not carry it.
		String line = escape(channel.getDescriptionLine() == null ? "" : channel.getDescriptionLine().trim());
		boolean lineAdded = !line.isEmpty() && !sent.isEmpty() && !sent.contains(line);
		String html = lineAdded ? sent + "\n<p>" + line + "</p>" : sent;
		List<String> failed = new ArrayList<>();
		titleRules(title, failed);
		textRules(title, html, upload.videoId(), failed);
		if (labels == null) {
			failed.add("labels is a list of 1 to " + LABELS_MAX + " topics of 1 to " + LABEL_MAX + " letters each.");
		} else if (!channel.getBlogTopics().isEmpty() && !channel.getBlogTopics().containsAll(labels)) {
			failed.add("Every label is one of this channel's fixed topics: " + String.join(", ", channel.getBlogTopics()) + ".");
		}
		Row row = posts.findByUpload(upload.id());
		boolean onBlog = row != null && IfWealthVideoBlogPostDao.STATE_SENT.equals(row.state());
		if (!failed.isEmpty()) {
			// A post that is on the blog keeps its row; only a post not sent yet shows the points to repair.
			if (!onBlog) {
				posts.saveCheck(channel.getId(), upload.id(), IfWealthVideoBlogPostDao.STATE_FAILED, null, "[]", null, json(failed));
			}
		} else if (onBlog) {
			posts.saveText(upload.id(), title, json(labels), html);
		} else {
			posts.saveCheck(channel.getId(), upload.id(), IfWealthVideoBlogPostDao.STATE_CHECKED, title, json(labels), html, "[]");
		}
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("pass", failed.isEmpty());
		out.put("failed", failed);
		out.put("title", title);
		out.put("labels", labels == null ? List.of() : labels);
		out.put("htmlBytes", html.getBytes(StandardCharsets.UTF_8).length);
		out.put("channelLineAdded", lineAdded);
		out.put("onBlog", onBlog);
		return AiUploadServiceImple.ok(CALL_CHECK, failed.isEmpty() ? "The post passed. Call blog-publish." : failed.size() + (failed.size() == 1 ? " rule is broken." : " rules are broken."), out);
	}

	private AiCallResultDto publish(Caller caller, Upload upload) {
		Row row = posts.findByUpload(upload.id());
		if (row == null || IfWealthVideoBlogPostDao.STATE_FAILED.equals(row.state()) || row.title() == null || row.html() == null) {
			throw new Refusal(NOTE_CHECK_FIRST);
		}
		IfChannelBlogService.Access access = blog.access(caller.userId(), caller.channel().getId());
		if (access == null || access.blogId() == null) {
			throw new Refusal(NOTE_NOT_CONNECTED);
		}
		String url = row.url();
		Instant onlineAt = row.onlineAt();
		if (IfWealthVideoBlogPostDao.STATE_SENT.equals(row.state())) {
			// Already on the blog: its time and address stay, the text is the one checked last.
			blogger.change(access.token(), access.blogId(), row.postId(), row.title(), row.html(), row.labels());
		} else {
			String postId = row.postId();
			if (postId == null) {
				postId = blogger.draft(access.token(), access.blogId(), row.title(), row.html(), row.labels()).id();
				posts.saveDraft(row.id(), postId);
			} else {
				// A try before made the draft and did not finish.
				blogger.change(access.token(), access.blogId(), postId, row.title(), row.html(), row.labels());
			}
			Instant now = Instant.now(clock);
			Instant at = upload.publishAt() == null || upload.publishAt().plus(AFTER_VIDEO).isBefore(now) ? now : upload.publishAt().plus(AFTER_VIDEO);
			BloggerClient.Post post = blogger.schedule(access.token(), access.blogId(), postId, at);
			if (post.url() == null) {
				throw new Refusal(NOTE_NO_ADDRESS);
			}
			url = post.url().replaceFirst("^http://", "https://");
			onlineAt = post.onlineAt() == null ? at : post.onlineAt();
			posts.saveSent(row.id(), postId, url, slug(url, postId), onlineAt);
		}
		String notDone = row.linkAdded() ? null : link(caller, upload, row.id(), url);
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("url", url);
		out.put("onlineAt", onlineAt.toString());
		out.put("onlineAtIndia", INDIA.format(onlineAt.atZone(clock.getZone())));
		out.put("linkAdded", notDone == null);
		out.put("notDone", notDone == null ? List.of() : List.of(notDone));
		return AiUploadServiceImple.ok(CALL_PUBLISH, onlineAt.isAfter(Instant.now(clock)) ? "The post is on the blog and goes online at its time." : "The post is online on the blog.", out);
	}

	// Adds the post's link to the video's description; null when it is there, else why not. The post stays on the blog either way.
	private String link(Caller caller, Upload upload, String rowId, String url) {
		if (!caller.channel().getYoutubeRights().contains(RIGHT_MANAGE)) {
			return NOT_DONE_NO_RIGHT;
		}
		try {
			if (youtube.addToDescription(youtubeToken.apply(caller), upload.videoId(), LINK_LABEL + url, url) == YoutubeClient.Added.TOO_LONG) {
				return NOT_DONE_FULL;
			}
			posts.saveLinkAdded(rowId);
			return null;
		} catch (RuntimeException e) {
			LOGGER.warn("A post's link was not added to its video (" + e.getClass().getSimpleName() + ")");
			return NOT_DONE_LATER;
		}
	}

	private static void titleRules(String title, List<String> failed) {
		int length = title.codePointCount(0, title.length());
		if (title.isEmpty()) {
			failed.add("The title is empty.");
		} else if (length > TITLE_MAX) {
			failed.add("The title is longer than " + TITLE_MAX + " letters.");
		}
		if (CONTROL.matcher(title).find() || title.contains("<") || title.contains(">")) {
			failed.add("The title is one line without < or >.");
		}
		AiUploadServiceImple.shoutRules("", title, failed);
	}

	private static void textRules(String title, String html, String videoId, List<String> failed) {
		if (html.isEmpty() || html.indexOf('\u0000') >= 0) {
			failed.add("html is the post's text, not empty.");
			return;
		}
		if (html.getBytes(StandardCharsets.UTF_8).length > HTML_BYTES_MAX) {
			failed.add("The text is larger than 80,000 bytes (the channel's line is counted).");
		}
		if (RUNS.matcher(html).find()) {
			failed.add("The text holds a part that runs code or loads from outside: no script, object, embed, form, link, meta or base, no on… attribute and no javascript: link.");
		}
		List<String> frames = new ArrayList<>();
		Matcher frame = FRAME.matcher(html);
		while (frame.find()) {
			frames.add(frame.group());
		}
		if (frames.size() != 1 || !ownVideo(frames.get(0), videoId)) {
			failed.add("The post embeds this video once, in an iframe to https://www.youtube.com/embed/" + videoId + ", and holds no other frame.");
		}
		Matcher heading = HEADING.matcher(html);
		int headings = 0;
		int firstHeading = html.length();
		while (heading.find()) {
			firstHeading = headings == 0 ? heading.start() : firstHeading;
			headings++;
		}
		if (headings < HEADINGS_MIN) {
			failed.add("The post has at least " + HEADINGS_MIN + " headings (h2); it has " + headings + ".");
		}
		Matcher paragraph = PARAGRAPH.matcher(html.substring(0, firstHeading));
		String answer = paragraph.find() ? TAG.matcher(paragraph.group(1)).replaceAll(" ").trim() : "";
		if (answer.isEmpty()) {
			failed.add("The answer comes first: a paragraph before the first heading.");
			return;
		}
		Set<String> shared = AiUploadServiceImple.wordsOf(title);
		shared.retainAll(AiUploadServiceImple.wordsOf(answer));
		if (shared.size() < 2) {
			failed.add("The first paragraph does not carry the title's main search words (at least two words of the title).");
		}
	}

	private static boolean ownVideo(String frame, String videoId) {
		Matcher source = FRAME_SOURCE.matcher(frame);
		return source.find() && source.group(1).matches("^https://www[.]youtube(-nocookie)?[.]com/embed/" + Pattern.quote(videoId) + "([?][^\\s<>]*)?$");
	}

	// 1 to 3 topics, each once; null when what was sent is not that.
	private static List<String> labels(Object value) {
		if (!(value instanceof List<?> items) || items.isEmpty()) {
			return null;
		}
		Set<String> labels = new LinkedHashSet<>();
		for (Object item : items) {
			String label = item instanceof String text ? text.strip() : "";
			if (label.isEmpty() || label.length() > LABEL_MAX || CONTROL.matcher(label).find()) {
				return null;
			}
			labels.add(label);
		}
		return labels.size() > LABELS_MAX ? null : new ArrayList<>(labels);
	}

	// The last part of the post's address without .html; Blogger makes it from the title.
	static String slug(String url, String postId) {
		String last = url.substring(url.lastIndexOf('/') + 1).replaceFirst("[.]html$", "").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]", "-");
		last = last.length() > SLUG_MAX ? last.substring(0, SLUG_MAX) : last;
		return SLUG.matcher(last).matches() ? last : "post-" + postId;
	}

	private static String escape(String text) {
		return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	// Why Blogger did not do it, in words for the AI; never an answer body or a secret.
	private static String bloggerNote(ExternalApiException e) {
		return switch (e.code()) {
			case SLOW_DOWN -> NOTE_LIMIT;
			case TIMEOUT, UNREACHABLE -> NOTE_UNREACHABLE;
			case AUTH_REFUSED -> "Blogger did not accept the channel's blog sign-in for this step.";
			default -> e.getMessage() == null ? NOTE_NOT_NOW : e.getMessage() + ".";
		};
	}

	private static String json(List<String> words) {
		return JSON.valueToTree(words).toString();
	}
}
