package com.wealth.bss.serviceimplement;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.common.model.dao.IfWealthVideoIdeaDao;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao;
import com.wealth.bss.common.model.dao.IfWealthVideoUploadDao;
import com.wealth.bss.common.model.dao.IfWealthVideoUploadDao.Upload;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.YoutubeClient;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfAiUploadService;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaDto;

// An AI key puts one approved idea on YouTube: claim, seo-check, open-upload, finish, after-public, release. A refusal is an answer (ok false), never an exception.
// The AI never gets the channel's sign-in: the app opens every upload itself, always Private with a public time, and hands out only the upload address.
@Service
@Order(10)
public class AiUploadServiceImple implements IfAiUploadService {

	private static final KarthiLogger LOGGER = new KarthiLogger(AiUploadServiceImple.class);
	static final String CALL_CLAIM = "claim";
	static final String CALL_CHECK = "seo-check";
	static final String CALL_OPEN = "open-upload";
	static final String CALL_FINISH = "finish";
	static final String CALL_AFTER = "after-public";
	static final String CALL_RELEASE = "release";
	private static final Set<String> CALLS = Set.of(CALL_CLAIM, CALL_CHECK, CALL_OPEN, CALL_FINISH, CALL_AFTER, CALL_RELEASE);

	// A claim nobody touches for this long frees itself.
	static final Duration STALE_AFTER = Duration.ofHours(48);
	// A public time is chosen at least this far ahead (the laptop's rule), and an upload is opened only while it is still this far ahead.
	static final Duration LEAD = Duration.ofHours(12);
	static final Duration OPEN_AHEAD = Duration.ofMinutes(30);
	static final int UNFINISHED_MAX = 2;
	static final int SESSIONS_MAX = 3;
	private static final int SLOT_SEARCH_DAYS = 90;

	static final String NOTE_NO_CHANNEL = "Name the channel (channelId).";
	static final String NOTE_NO_IDEA = "Name the idea (ideaId).";
	static final String NOTE_NOT_THIS_CHANNEL = "That idea is not one of this channel's.";
	static final String NOTE_NO_SIGNIN = "The app keeps no working YouTube sign-in with the upload right for this channel. The owner has to connect YouTube first.";
	static final String NOTE_SIGNIN_ENDED = "Google no longer accepts the channel's sign-in. The owner has to connect YouTube again.";
	static final String NOTE_OTHER_KEY = "Another key holds this idea.";
	static final String NOTE_TOO_MANY = "This channel already has " + UNFINISHED_MAX + " videos in the making. Finish or release one first.";
	static final String NOTE_JUST_TAKEN = "The idea was claimed or changed a moment ago. Read the ideas again.";
	static final String NOTE_NO_DAY = "No free day was found on the channel's upload days.";
	static final String NOTE_NO_CLAIM = "This idea has no claim. Call claim first.";
	static final String NOTE_ON_YOUTUBE = "This idea's video is already on YouTube.";
	static final String NOTE_TEXTS_SENT = "The upload is already open, so YouTube has the texts. Release the claim to start again.";
	static final String NOTE_CHECK_FIRST = "Pass the SEO check first (seo-check).";
	static final String NOTE_CHANGED = "The claim changed a moment ago. Call claim to see where it stands.";
	static final String NOTE_SAME_ADDRESS = "The upload is already open. Send the file to the same address.";
	static final String NOTE_FILE_THERE = "YouTube already has the file. Call finish.";
	static final String NOTE_SESSIONS = "The upload was opened " + SESSIONS_MAX + " times without a video. Release the claim and start again.";
	static final String NOTE_FILE_TYPE = "Send an MP4, MOV, WebM or MKV file (fileType such as video/mp4).";
	static final String NOTE_NOT_OPEN = "No upload is open for this idea. Call open-upload first.";
	static final String NOTE_NOT_RECEIVED = "YouTube has not received the whole file yet. Send it to the upload address, then call finish.";
	static final String NOTE_ADDRESS_GONE = "The upload address is no longer there and no usable videoId was sent. Call open-upload again.";
	static final String NOTE_NO_VIDEO = "YouTube shows no such video to this channel.";
	static final String NOTE_OTHER_CHANNEL = "That video is not on this channel.";
	static final String NOTE_OTHER_TITLE = "That video does not carry the title the app sent.";
	static final String NOTE_NOT_PRIVATE = "The video is not Private with the public time the app set, so nothing was recorded. The owner should look at it in YouTube Studio.";
	static final String NOTE_VIDEO_USED = "That video already belongs to another idea, or the claim changed.";
	static final String NOTE_RECORDED = "This video is already recorded. Send again: true for new thumbnail and captions addresses.";
	static final String NOTE_NOT_UPLOADED = "No video of this idea is on YouTube yet.";
	static final String NOTE_COMMENTED = "The first comment is already posted.";
	static final String NOTE_COMMENT = "The first comment is one question to the viewer: 1 to 1,000 characters, with a question mark, without < or >.";
	static final String NOTE_NO_MANAGE = "The channel's sign-in does not carry the right to comment or to change playlists.";
	static final String NOTE_NOT_PUBLIC = "The video is not public yet. Its public time is %s India time.";
	static final String NOTE_HAS_VIDEO = "The video is already on YouTube; a claim with a video cannot be given up.";
	static final String NOTE_NOT_NOW = "The app could not do this just now. Try again in a while.";
	static final String NOTE_QUOTA = "YouTube's free daily limit is used up. It starts again at 1:30 PM India time.";
	static final String NOTE_UNREACHABLE = "YouTube could not be reached just now. Try again in a while.";

	private static final String STATE_CLAIMED = "claimed";
	private static final String STATE_CHECKED = "checked";
	private static final String STATE_OPEN = "open";
	private static final String STATE_UPLOADED = "uploaded";
	private static final String STATE_DONE = "done";
	private static final Set<String> MAKEABLE = Set.of("approved", "built");
	private static final String SIGNIN_OK = "ok";
	private static final String SIGNIN_ENDED = "ended";
	private static final String RIGHT_UPLOAD = "upload";
	private static final String RIGHT_MANAGE = "manage";
	private static final String PRIVATE = "private";
	private static final String PUBLIC = "public";

	// The fixed SEO rules, from the channel's guide (youtube-guide.md section 5) and YouTube's own limits.
	static final int TITLE_MAX = 100;
	static final int TITLE_GOOD = 70;
	static final int TITLE_BEST = 65;
	static final int DESCRIPTION_BYTES = 5000;
	static final int HASHTAGS_MIN = 3;
	static final int HASHTAGS_MAX = 4;
	static final int TAGS_MIN = 8;
	static final int TAGS_MAX = 13;
	static final int TAG_MAX = 60;
	static final int TAGS_TOTAL = 500;
	static final int THUMB_WORDS_MIN = 3;
	static final int THUMB_WORDS_MAX = 5;
	private static final int THUMB_TEXT_MAX = 200;
	private static final int COMMENT_MAX = 1000;
	private static final int PLAYLIST_MAX = 150;
	private static final int ID_LENGTH = 36;
	private static final int COMMENT_ID_MAX = 80;
	private static final int CAPS_LETTERS = 12;
	private static final Pattern UUID = Pattern.compile("^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$");
	private static final Pattern VIDEO_ID = Pattern.compile("^[A-Za-z0-9_-]{11}$");
	private static final Pattern HASHTAG = Pattern.compile("(^|\\s)#[^\\s#]+");
	private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{M}\\p{N}]{2,}");
	private static final Pattern TAG_LIST = Pattern.compile("(?im)^\\s*tags\\s*:");
	// Promises and advice the channel never gives (CLAUDE.md of the video maker: no promised returns, no buy or sell views).
	private static final List<String> PROMISES = List.of("guaranteed return", "guaranteed profit", "assured return", "double your money", "i recommend", "we recommend", "buy now", "sell now", "sure shot");
	private static final Map<String, String> LANGUAGE_NAMES = Map.of("ta", "Tamil", "en", "English");
	private static final DateTimeFormatter INDIA = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
	private static final ObjectMapper JSON = new ObjectMapper();

	private final IfWealthVideoUploadDao uploads;
	private final IfWealthVideoIdeaDao ideas;
	private final IfWealthVideoChannelDao channels;
	private final SettingsCipher cipher;
	private final YoutubeClient youtube;
	private final Clock clock;
	// Set by Spring; absent in tests that do not need it.
	private IfWealthVideoMakeDao making;

	@Autowired(required = false)
	void setMaking(IfWealthVideoMakeDao making) {
		this.making = making;
	}

	@Autowired
	public AiUploadServiceImple(IfWealthVideoUploadDao uploads, IfWealthVideoIdeaDao ideas, IfWealthVideoChannelDao channels, SettingsCipher cipher, YoutubeClient youtube) {
		this(uploads, ideas, channels, cipher, youtube, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)));
	}

	AiUploadServiceImple(IfWealthVideoUploadDao uploads, IfWealthVideoIdeaDao ideas, IfWealthVideoChannelDao channels, SettingsCipher cipher, YoutubeClient youtube, Clock clock) {
		this.uploads = uploads;
		this.ideas = ideas;
		this.channels = channels;
		this.cipher = cipher;
		this.youtube = youtube;
		this.clock = clock;
	}

	// A rule said no; the note is the answer's reason.
	private static final class Refusal extends RuntimeException {

		private static final long serialVersionUID = 1L;

		Refusal(String note) {
			super(note, null, false, false);
		}
	}

	// The texts of a video after the SEO check: what was found, and the description as it goes to YouTube.
	record Seo(List<String> failed, List<String> advice, String title, String description, List<String> tags, Map<String, YoutubeClient.Text> texts, String thumbnailText, boolean lineAdded) {

		boolean passed() {
			return failed.isEmpty();
		}
	}

	@Override
	public boolean handles(String call) {
		return call != null && CALLS.contains(call);
	}

	@Override
	public List<Map<String, String>> help() {
		List<Map<String, String>> help = new ArrayList<>();
		help.add(entry(CALL_CLAIM, "Takes one approved idea of the channel for you, so no other key makes it. Tells the public time the app will set. A claim nobody touches for 48 hours frees itself.",
				"channelId, ideaId", "uploadId, state, title, angle, whyNow, format, language, languages, publicAt, publicAtIndia, descriptionLine"));
		help.add(entry(CALL_CHECK, "Checks the video's texts against the channel's fixed SEO rules and keeps them for the upload. The channel's description line is added when it is missing.",
				"channelId, ideaId, data: title and description (in the channel's first language, the language that claim returns), tags (list), thumbnailText (the words on the thumbnail), "
						+ "texts (title and description for each other language of the channel, by language code, such as {\"en\": {\"title\": \"...\", \"description\": \"...\"}})",
				"pass, failed (the broken rules in words), advice, title, description (as it will be sent), texts, descriptionLineAdded"));
		help.add(entry(CALL_OPEN, "Opens the upload on YouTube after a passed check: always Private, with the public time. Returns an address; send the file there with PUT and no Authorization header.",
				"channelId, ideaId, data: bytes (size of the file, optional), fileType (optional, video/mp4)", "uploadAddress, fileType, publicAt, publicAtIndia, publicTimeMoved"));
		help.add(entry(CALL_FINISH, "After the file is sent: the app itself asks YouTube whether the video is there, Private, with the public time, and moves the idea to History. "
				+ "Returns addresses for the thumbnail and the captions files, and puts the video in a playlist when one is named.",
				"channelId, ideaId, data: videoId (optional), thumbnailType (image/png, image/jpeg or none), captions (list of language codes; default: the channel's), playlist (its title, optional), "
						+ "playlistDescription (optional), again (true = new addresses for a video already recorded)",
				"videoId, link, publicAt, publicAtIndia, thumbnailAddress, captionAddresses (by language), playlistId, notDone"));
		help.add(entry(CALL_AFTER, "Once the video is public: posts the first comment as the channel (one question to the viewer) and closes the work.",
				"channelId, ideaId, data: comment", "commentId, link"));
		help.add(entry(CALL_RELEASE, "Gives a claim up before its video is on YouTube; the idea is free again.", "channelId, ideaId", "state"));
		return help;
	}

	static Map<String, String> entry(String call, String does, String send, String returns) {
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
			Map<String, Object> data = request.getData() == null ? Map.of() : request.getData();
			String ideaId = request.getIdeaId() == null ? "" : request.getIdeaId().trim().toLowerCase(Locale.ROOT);
			if (ideaId.length() != ID_LENGTH || !UUID.matcher(ideaId).matches()) {
				return refused(call, NOTE_NO_IDEA);
			}
			return switch (call) {
				case CALL_CLAIM -> claim(caller, ideaId);
				case CALL_CHECK -> check(caller, ideaId, data);
				case CALL_OPEN -> open(caller, ideaId, data);
				case CALL_FINISH -> finish(caller, ideaId, data);
				case CALL_AFTER -> afterPublic(caller, ideaId, data);
				case CALL_RELEASE -> release(caller, ideaId);
				default -> refused(call, "This call is not one of the upload calls.");
			};
		} catch (Refusal e) {
			return refused(call, e.getMessage());
		} catch (ExternalApiException e) {
			return refused(call, youtubeNote(e));
		} catch (RuntimeException e) {
			LOGGER.warn("An upload call could not be done (" + call + ", " + e.getClass().getSimpleName() + ")");
			return refused(call, NOTE_NOT_NOW);
		}
	}

	private AiCallResultDto claim(Caller caller, String ideaId) {
		VideoChannelDto channel = caller.channel();
		requireUploadRight(channel);
		freeStale(caller);
		VideoIdeaDto idea = ideas.findIdea(ideaId);
		if (idea == null || !channel.getId().equals(idea.getChannelId())) {
			throw new Refusal(NOTE_NOT_THIS_CHANNEL);
		}
		Upload live = uploads.findLive(ideaId);
		if (live != null) {
			if (!Objects.equals(live.keyId(), caller.keyId())) {
				throw new Refusal(NOTE_OTHER_KEY);
			}
			uploads.touch(live.id());
			return ok(CALL_CLAIM, held(live) ? NOTE_ON_YOUTUBE : "You already hold this idea.", claimData(live, idea, channel));
		}
		if (!MAKEABLE.contains(idea.getStatus())) {
			throw new Refusal("Only an approved idea can be made; this one is " + idea.getStatus() + ".");
		}
		if (uploads.countUnfinished(channel.getId()) >= UNFINISHED_MAX) {
			throw new Refusal(NOTE_TOO_MANY);
		}
		Instant publishAt = publicTime(channel, idea.getFormat(), idea.getPlannedOn(), ideaId);
		if (uploads.claim(channel.getId(), ideaId, caller.keyId(), cut(caller.keyName(), 40), soundLanguage(channel), publishAt) == null) {
			throw new Refusal(NOTE_JUST_TAKEN);
		}
		Upload made = uploads.findLive(ideaId);
		if (made == null) {
			throw new Refusal(NOTE_JUST_TAKEN);
		}
		return ok(CALL_CLAIM, "The idea is yours to make. Next: seo-check.", claimData(made, idea, channel));
	}

	private Map<String, Object> claimData(Upload upload, VideoIdeaDto idea, VideoChannelDto channel) {
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("uploadId", upload.id());
		data.put("state", upload.state());
		data.put("ideaId", upload.ideaId());
		data.put("title", idea.getTitle());
		data.put("angle", idea.getAngle());
		data.put("whyNow", idea.getWhyNow());
		data.put("format", upload.format());
		data.put("language", upload.language());
		data.put("languages", channel.getLanguages());
		putTime(data, upload.publishAt());
		data.put("descriptionLine", channel.getDescriptionLine());
		data.put("freesItselfAfterHours", STALE_AFTER.toHours());
		if (upload.videoId() != null) {
			data.put("videoId", upload.videoId());
		}
		return data;
	}

	private AiCallResultDto check(Caller caller, String ideaId, Map<String, Object> data) {
		Upload upload = mine(caller, ideaId);
		if (held(upload)) {
			throw new Refusal(NOTE_ON_YOUTUBE);
		}
		if (STATE_OPEN.equals(upload.state())) {
			throw new Refusal(NOTE_TEXTS_SENT);
		}
		VideoChannelDto channel = caller.channel();
		Seo seo = seo(channel, upload.language(), line(data.get("title")), block(data.get("description")), list(data.get("tags")), line(data.get("thumbnailText")), texts(data.get("texts")));
		IfWealthVideoUploadDao.Check stored = seo.passed()
				? new IfWealthVideoUploadDao.Check(seo.title(), seo.description(), json(seo.tags()), textsJson(seo.texts()), seo.thumbnailText(), true, "[]")
				: new IfWealthVideoUploadDao.Check(null, null, "[]", "{}", "", false, json(seo.failed()));
		if (!uploads.saveCheck(upload.id(), stored)) {
			throw new Refusal(NOTE_CHANGED);
		}
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("pass", seo.passed());
		out.put("failed", seo.failed());
		out.put("advice", seo.advice());
		out.put("title", seo.title());
		out.put("description", seo.description());
		Map<String, Object> others = new LinkedHashMap<>();
		seo.texts().forEach((code, text) -> others.put(code, Map.of("title", text.title(), "description", text.description())));
		out.put("texts", others);
		out.put("descriptionLineAdded", seo.lineAdded());
		return ok(CALL_CHECK, seo.passed() ? "The SEO check passed. Next: open-upload." : "The SEO check found " + seo.failed().size() + " point(s) to repair. Nothing can be uploaded until it passes.", out);
	}

	private AiCallResultDto open(Caller caller, String ideaId, Map<String, Object> data) {
		Upload upload = mine(caller, ideaId);
		if (held(upload)) {
			throw new Refusal(NOTE_ON_YOUTUBE);
		}
		if (STATE_CLAIMED.equals(upload.state()) || !Boolean.TRUE.equals(upload.seoPassed())) {
			throw new Refusal(NOTE_CHECK_FIRST);
		}
		String fileType = line(data.get("fileType")).isEmpty() ? "video/mp4" : line(data.get("fileType")).toLowerCase(Locale.ROOT);
		if (!YoutubeClient.VIDEO_TYPES.contains(fileType)) {
			throw new Refusal(NOTE_FILE_TYPE);
		}
		VideoChannelDto channel = caller.channel();
		String token = token(caller);
		String address = upload.session() == null ? null : cipher.decrypt(upload.session());
		if (STATE_OPEN.equals(upload.state()) && address != null) {
			YoutubeClient.Session session = youtube.session(address);
			if (session.state() == YoutubeClient.Session.State.DONE) {
				throw new Refusal(NOTE_FILE_THERE);
			}
			if (session.state() == YoutubeClient.Session.State.WAITING) {
				uploads.touch(upload.id());
				return ok(CALL_OPEN, NOTE_SAME_ADDRESS, openData(address, fileType, upload.publishAt(), false));
			}
		}
		if (upload.sessions() >= SESSIONS_MAX) {
			throw new Refusal(NOTE_SESSIONS);
		}
		Instant publishAt = upload.publishAt();
		boolean moved = publishAt.isBefore(Instant.now(clock).plus(OPEN_AHEAD));
		if (moved) {
			VideoIdeaDto idea = ideas.findIdea(ideaId);
			publishAt = publicTime(channel, upload.format(), idea == null ? null : idea.getPlannedOn(), ideaId);
		}
		YoutubeClient.NewVideo video = new YoutubeClient.NewVideo(upload.title(), upload.description(), words(upload.tags()), upload.language(), publishAt, storedTexts(upload.texts()),
				number(data.get("bytes")), fileType);
		boolean marked = making != null && making.aiMark(ideaId);
		String markNote = "";
		String opened;
		try {
			opened = marked ? youtube.openVideo(token, video, true) : youtube.openVideo(token, video);
		} catch (ExternalApiException e) {
			if (!marked) {
				throw e;
			}
			// YouTube refused the upload with the AI mark: open it without, and say the mark is to be set by hand.
			opened = youtube.openVideo(token, video);
			marked = false;
			markNote = " The AI mark could not be set from here: in YouTube Studio, set Altered content to Yes for this video.";
		}
		if (!uploads.saveSession(upload.id(), cipher.encrypt(opened), publishAt)) {
			throw new Refusal(NOTE_CHANGED);
		}
		Map<String, Object> out = openData(opened, fileType, publishAt, moved);
		out.put("aiMark", marked);
		return ok(CALL_OPEN, "The upload is open. Send the file, then call finish." + markNote, out);
	}

	private Map<String, Object> openData(String address, String fileType, Instant publishAt, boolean moved) {
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("uploadAddress", address);
		data.put("fileType", fileType);
		data.put("how", "PUT the whole file to uploadAddress with the header Content-Type: " + fileType + ". Send no Authorization header: the address is the permission, so keep it to yourself. Then call finish.");
		putTime(data, publishAt);
		data.put("publicTimeMoved", moved);
		return data;
	}

	private AiCallResultDto finish(Caller caller, String ideaId, Map<String, Object> data) {
		Upload upload = mine(caller, ideaId);
		if (STATE_CLAIMED.equals(upload.state()) || STATE_CHECKED.equals(upload.state())) {
			throw new Refusal(NOTE_NOT_OPEN);
		}
		VideoChannelDto channel = caller.channel();
		Map<String, Object> out = new LinkedHashMap<>();
		String videoId = upload.videoId();
		boolean recorded = held(upload);
		if (recorded && !Boolean.TRUE.equals(data.get("again")) && !"true".equals(line(data.get("again")))) {
			out.put("videoId", videoId);
			out.put("link", link(videoId));
			putTime(out, upload.publishAt());
			return ok(CALL_FINISH, NOTE_RECORDED, out);
		}
		String token = token(caller);
		if (!recorded) {
			videoId = confirm(channel, upload, token, line(data.get("videoId")));
		}
		out.put("videoId", videoId);
		out.put("link", link(videoId));
		putTime(out, upload.publishAt());
		List<String> notDone = new ArrayList<>();
		String thumbnailType = line(data.get("thumbnailType")).isEmpty() ? "image/png" : line(data.get("thumbnailType")).toLowerCase(Locale.ROOT);
		if (!"none".equals(thumbnailType)) {
			try {
				out.put("thumbnailAddress", youtube.openThumbnail(token, videoId, thumbnailType));
			} catch (ExternalApiException e) {
				notDone.add("Thumbnail: " + youtubeNote(e));
			}
		}
		Map<String, Object> captions = new LinkedHashMap<>();
		for (String language : data.containsKey("captions") ? new LinkedHashSet<>(list(data.get("captions"))) : new LinkedHashSet<>(channel.getLanguages())) {
			if (!channel.getLanguages().contains(language)) {
				notDone.add("Captions " + language + ": not a language of this channel.");
				continue;
			}
			try {
				captions.put(language, youtube.openCaptions(token, videoId, language));
			} catch (ExternalApiException e) {
				notDone.add("Captions " + language + ": " + youtubeNote(e));
			}
		}
		out.put("captionAddresses", captions);
		String playlist = line(data.get("playlist"));
		if (!playlist.isEmpty()) {
			try {
				if (playlist.length() > PLAYLIST_MAX || playlist.matches(".*[<>].*") || !channel.getYoutubeRights().contains(RIGHT_MANAGE)) {
					notDone.add("Playlist: " + (channel.getYoutubeRights().contains(RIGHT_MANAGE) ? "its title is not usable." : NOTE_NO_MANAGE));
				} else {
					String playlistId = youtube.playlist(token, playlist, cut(block(data.get("playlistDescription")), DESCRIPTION_BYTES / 4));
					youtube.addToPlaylist(token, playlistId, videoId);
					out.put("playlistId", playlistId);
				}
			} catch (ExternalApiException e) {
				notDone.add("Playlist: " + youtubeNote(e));
			}
		}
		out.put("notDone", notDone);
		out.put("how", "PUT the picture to thumbnailAddress (Content-Type: " + thumbnailType + ") and each SRT file to its address in captionAddresses (Content-Type: application/octet-stream), "
				+ "with no Authorization header. When the video is public, call after-public with the first comment.");
		uploads.touch(upload.id());
		return ok(CALL_FINISH, recorded ? "New addresses for the recorded video." : "The video is on YouTube, Private until its public time, and the idea is in History.", out);
	}

	// The app's own look at YouTube: the video is there, on this channel, Private, with the public time. Then the claim holds it and the idea moves to uploaded.
	private String confirm(VideoChannelDto channel, Upload upload, String token, String said) {
		String address = upload.session() == null ? null : cipher.decrypt(upload.session());
		YoutubeClient.Session session = address == null ? new YoutubeClient.Session(YoutubeClient.Session.State.GONE, null) : youtube.session(address);
		boolean fromSession = session.state() == YoutubeClient.Session.State.DONE;
		String videoId = fromSession ? session.videoId() : VIDEO_ID.matcher(said).matches() ? said : null;
		if (videoId == null) {
			throw new Refusal(session.state() == YoutubeClient.Session.State.WAITING ? NOTE_NOT_RECEIVED : NOTE_ADDRESS_GONE);
		}
		YoutubeClient.OwnVideo video = youtube.video(token, videoId);
		if (video == null) {
			throw new Refusal(NOTE_NO_VIDEO);
		}
		String own = channel.getYoutubeChannelId();
		if (own == null || own.isBlank() || !own.equals(video.channelId())) {
			throw new Refusal(NOTE_OTHER_CHANNEL);
		}
		if (!fromSession && !Objects.equals(upload.title(), video.title() == null ? null : video.title().trim())) {
			throw new Refusal(NOTE_OTHER_TITLE);
		}
		if (!PRIVATE.equals(video.privacy()) || video.publishAt() == null
				|| !video.publishAt().truncatedTo(ChronoUnit.SECONDS).equals(upload.publishAt().truncatedTo(ChronoUnit.SECONDS))) {
			throw new Refusal(NOTE_NOT_PRIVATE);
		}
		if (!uploads.markUploaded(upload.id(), videoId)) {
			throw new Refusal(NOTE_VIDEO_USED);
		}
		return videoId;
	}

	private AiCallResultDto afterPublic(Caller caller, String ideaId, Map<String, Object> data) {
		Upload upload = mine(caller, ideaId);
		if (STATE_DONE.equals(upload.state())) {
			throw new Refusal(NOTE_COMMENTED);
		}
		if (!STATE_UPLOADED.equals(upload.state())) {
			throw new Refusal(NOTE_NOT_UPLOADED);
		}
		String comment = block(data.get("comment"));
		if (comment.isEmpty() || comment.length() > COMMENT_MAX || !comment.contains("?") || comment.contains("<") || comment.contains(">")) {
			throw new Refusal(NOTE_COMMENT);
		}
		if (!caller.channel().getYoutubeRights().contains(RIGHT_MANAGE)) {
			throw new Refusal(NOTE_NO_MANAGE);
		}
		String token = token(caller);
		YoutubeClient.OwnVideo video = youtube.video(token, upload.videoId());
		if (video == null) {
			throw new Refusal(NOTE_NO_VIDEO);
		}
		if (!PUBLIC.equals(video.privacy())) {
			throw new Refusal(String.format(NOTE_NOT_PUBLIC, india(upload.publishAt())));
		}
		String commentId = youtube.comment(token, upload.videoId(), comment);
		if (!uploads.markDone(upload.id(), cut(commentId, COMMENT_ID_MAX))) {
			throw new Refusal(NOTE_CHANGED);
		}
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("commentId", commentId);
		out.put("link", link(upload.videoId()));
		return ok(CALL_AFTER, "The first comment is posted. This video is done.", out);
	}

	private AiCallResultDto release(Caller caller, String ideaId) {
		Upload upload = mine(caller, ideaId);
		if (held(upload)) {
			throw new Refusal(NOTE_HAS_VIDEO);
		}
		String address = upload.session() == null ? null : cipher.decrypt(upload.session());
		if (STATE_OPEN.equals(upload.state()) && address != null && youtube.session(address).state() == YoutubeClient.Session.State.DONE) {
			throw new Refusal(NOTE_FILE_THERE);
		}
		if (!uploads.release(upload.id())) {
			throw new Refusal(NOTE_CHANGED);
		}
		return ok(CALL_RELEASE, "The idea is free again.", Map.of("state", "released"));
	}

	// The idea's claim, when this key holds it for this channel.
	private Upload mine(Caller caller, String ideaId) {
		Upload upload = uploads.findLive(ideaId);
		if (upload == null || !caller.channel().getId().equals(upload.channelId())) {
			throw new Refusal(NOTE_NO_CLAIM);
		}
		if (!Objects.equals(upload.keyId(), caller.keyId())) {
			throw new Refusal(NOTE_OTHER_KEY);
		}
		return upload;
	}

	private static boolean held(Upload upload) {
		return STATE_UPLOADED.equals(upload.state()) || STATE_DONE.equals(upload.state());
	}

	// Claims nobody touched for two days: given up, unless YouTube already has the file (then the claim is settled as an upload).
	private void freeStale(Caller caller) {
		for (Upload stale : uploads.findStale(caller.channel().getId(), Instant.now(clock).minus(STALE_AFTER))) {
			try {
				String address = STATE_OPEN.equals(stale.state()) && stale.session() != null ? cipher.decrypt(stale.session()) : null;
				if (address != null && youtube.session(address).state() == YoutubeClient.Session.State.DONE) {
					confirm(caller.channel(), stale, token(caller), "");
					continue;
				}
				uploads.release(stale.id());
			} catch (Refusal | ExternalApiException e) {
				// YouTube could not be asked or did not confirm: the claim stays until the next look.
				LOGGER.warn("An old video claim could not be settled (" + e.getClass().getSimpleName() + ")");
			}
		}
	}

	private static void requireUploadRight(VideoChannelDto channel) {
		if (!SIGNIN_OK.equals(channel.getYoutubeSignin()) || !channel.getYoutubeRights().contains(RIGHT_UPLOAD)) {
			throw new Refusal(NOTE_NO_SIGNIN);
		}
	}

	// A short-lived token from the channel's kept sign-in; it stays in this class and is never logged or returned.
	String token(Caller caller) {
		VideoChannelDto channel = caller.channel();
		requireUploadRight(channel);
		String stored = channels.findSignin(caller.userId(), channel.getId());
		JsonNode signin = signin(stored == null ? null : cipher.decrypt(stored));
		if (signin == null) {
			throw new Refusal(NOTE_NO_SIGNIN);
		}
		try {
			return youtube.access(signin.path("clientId").asText(""), signin.path("clientSecret").asText(""), signin.path("refreshToken").asText("")).token();
		} catch (ExternalApiException e) {
			if (e.code() == Code.AUTH_REFUSED) {
				channels.saveSigninCheck(channel.getId(), SIGNIN_ENDED, null);
				throw new Refusal(NOTE_SIGNIN_ENDED);
			}
			throw e;
		}
	}

	// The kept sign-in: clientId, clientSecret and refreshToken as JSON; null when it is not that.
	private static JsonNode signin(String plain) {
		try {
			JsonNode node = plain == null ? null : JSON.readTree(plain);
			return node != null && !node.path("clientId").asText("").isBlank() && !node.path("clientSecret").asText("").isBlank() && !node.path("refreshToken").asText("").isBlank() ? node : null;
		} catch (JsonProcessingException e) {
			return null;
		}
	}

	// The idea's own day at the channel's time for its kind when that is free and far enough ahead; else the next free upload day of the channel.
	// One video a day per channel: a day that holds another video, uploaded or being uploaded, is taken. Plans of ideas not made yet hold no day,
	// so an idea whose own day is gone takes the next upload day and keeps its place in the order.
	private Instant publicTime(VideoChannelDto channel, String format, String plannedOn, String ideaId) {
		ZoneId zone = clock.getZone();
		LocalDate today = LocalDate.now(clock);
		Instant earliest = Instant.now(clock).plus(LEAD);
		LocalTime time = time("short".equals(format) ? channel.getShortTime() : channel.getLongTime());
		Set<LocalDate> taken = new HashSet<>(uploads.findTakenDays(channel.getId(), ideaId, today));
		LocalDate own = day(plannedOn);
		if (own != null && !taken.contains(own) && !own.atTime(time).atZone(zone).toInstant().isBefore(earliest)) {
			return own.atTime(time).atZone(zone).toInstant();
		}
		Set<DayOfWeek> days = VideoIdeaServiceImple.slotDays(channel, format);
		for (int i = 0; i <= SLOT_SEARCH_DAYS; i++) {
			LocalDate day = today.plusDays(i);
			Instant at = day.atTime(time).atZone(zone).toInstant();
			if (days.contains(day.getDayOfWeek()) && !taken.contains(day) && !at.isBefore(earliest)) {
				return at;
			}
		}
		throw new Refusal(NOTE_NO_DAY);
	}

	// The SEO rules. The channel's description line is added by the app itself, as the laptop's uploader did.
	static Seo seo(VideoChannelDto channel, String language, String title, String description, List<String> tags, String thumbnailText, Map<String, YoutubeClient.Text> texts) {
		List<String> failed = new ArrayList<>();
		List<String> advice = new ArrayList<>();
		String line = channel.getDescriptionLine() == null ? "" : channel.getDescriptionLine().trim();
		String sent = withLine(description, line);
		textRules("", title, sent, failed, advice);
		if (tags.size() < TAGS_MIN || tags.size() > TAGS_MAX) {
			failed.add("Give " + TAGS_MIN + " to " + TAGS_MAX + " tags; there are " + tags.size() + ".");
		}
		if (tags.stream().anyMatch(tag -> tag.length() < 2 || tag.length() > TAG_MAX || tag.matches(".*[<>,].*"))) {
			failed.add("Each tag is 2 to " + TAG_MAX + " characters, without commas, < or >.");
		}
		// YouTube counts a tag with a space with two more characters, and one between tags.
		if (tags.stream().mapToInt(tag -> tag.length() + (tag.contains(" ") ? 2 : 0) + 1).sum() > TAGS_TOTAL) {
			failed.add("The tags together are longer than " + TAGS_TOTAL + " characters, YouTube's limit.");
		}
		if (new HashSet<>(tags.stream().map(tag -> tag.toLowerCase(Locale.ROOT)).toList()).size() != tags.size()) {
			failed.add("A tag is there twice.");
		}
		int thumbWords = thumbnailText.isEmpty() ? 0 : thumbnailText.split("\\s+").length;
		if (thumbWords < THUMB_WORDS_MIN || thumbWords > THUMB_WORDS_MAX) {
			failed.add("The thumbnail carries " + THUMB_WORDS_MIN + " to " + THUMB_WORDS_MAX + " large words (thumbnailText); it has " + thumbWords + ".");
		} else if (thumbnailText.equalsIgnoreCase(title)) {
			failed.add("The thumbnail text only repeats the title; it should add to it.");
		}
		Map<String, YoutubeClient.Text> others = new LinkedHashMap<>();
		for (String code : channel.getLanguages()) {
			if (code.equals(language)) {
				continue;
			}
			YoutubeClient.Text text = texts.get(code);
			String name = LANGUAGE_NAMES.getOrDefault(code, code);
			if (text == null || text.title().isEmpty() || text.description().isEmpty()) {
				failed.add("The title and description in " + name + " are missing (texts." + code + ").");
				continue;
			}
			String otherSent = withLine(text.description(), line);
			textRules(name + ": ", text.title(), otherSent, failed, advice);
			others.put(code, new YoutubeClient.Text(text.title(), otherSent));
		}
		for (String code : texts.keySet()) {
			if (code.equals(language) || !channel.getLanguages().contains(code)) {
				failed.add("texts holds \"" + cut(code, 10) + "\", which is not another language of this channel.");
			}
		}
		return new Seo(failed, advice, title, sent, tags, others, cut(thumbnailText, THUMB_TEXT_MAX), !line.isEmpty() && !description.isEmpty() && !description.contains(line));
	}

	// The rules every title and description meets, in the sound's language and in each other one.
	private static void textRules(String prefix, String title, String description, List<String> failed, List<String> advice) {
		int titleLength = title.codePointCount(0, title.length());
		if (title.isEmpty()) {
			failed.add(prefix + "The title is empty.");
		} else if (titleLength > TITLE_MAX) {
			failed.add(prefix + "The title is longer than " + TITLE_MAX + " characters, YouTube's limit.");
		} else if (titleLength > TITLE_GOOD) {
			failed.add(prefix + "The title has " + titleLength + " characters; put the main search words first and stay near " + TITLE_BEST + ".");
		} else if (titleLength > TITLE_BEST) {
			advice.add(prefix + "The title has " + titleLength + " characters; " + TITLE_BEST + " or fewer show in full.");
		}
		if (title.contains("<") || title.contains(">") || description.contains("<") || description.contains(">")) {
			failed.add(prefix + "The title or description holds < or >, which YouTube refuses.");
		}
		shoutRules(prefix, title, failed);
		if (description.isEmpty()) {
			failed.add(prefix + "The description is empty.");
			return;
		}
		if (description.getBytes(StandardCharsets.UTF_8).length > DESCRIPTION_BYTES) {
			failed.add(prefix + "The description is longer than 5,000 bytes, YouTube's limit (the channel's line is counted).");
		}
		Set<String> titleWords = wordsOf(title);
		titleWords.retainAll(wordsOf(description.split("\n", 2)[0]));
		if (titleWords.size() < 2) {
			failed.add(prefix + "The first line of the description does not carry the title's main search words (at least two words of the title).");
		}
		int hashtags = 0;
		Matcher matcher = HASHTAG.matcher(description);
		while (matcher.find()) {
			hashtags++;
		}
		if (hashtags < HASHTAGS_MIN || hashtags > HASHTAGS_MAX) {
			failed.add(prefix + "The description carries " + HASHTAGS_MIN + " or " + HASHTAGS_MAX + " hashtags; it has " + hashtags + ".");
		}
		if (TAG_LIST.matcher(description).find()) {
			failed.add(prefix + "The description lists tags; that breaks YouTube's spam rules. Tags go in the tags field only.");
		}
		String all = (title + "\n" + description).toLowerCase(Locale.ROOT);
		for (String promise : PROMISES) {
			if (all.contains(promise)) {
				failed.add(prefix + "The text says \"" + promise + "\"; the channel teaches only, with no promised result and no advice to buy or sell.");
				break;
			}
		}
	}

	// A title must not shout: not in capitals, no !! or ??. The blog posts follow the same rule.
	static void shoutRules(String prefix, String title, List<String> failed) {
		long letters = title.chars().filter(c -> c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z').count();
		long capitals = title.chars().filter(c -> c >= 'A' && c <= 'Z').count();
		if (letters >= CAPS_LETTERS && capitals * 10 > letters * 7) {
			failed.add(prefix + "The title is written in capitals.");
		}
		if (title.contains("!!") || title.contains("??")) {
			failed.add(prefix + "The title has !! or ??, which reads as clickbait.");
		}
	}

	static Set<String> wordsOf(String text) {
		Set<String> words = new HashSet<>();
		Matcher matcher = WORD.matcher(text.toLowerCase(Locale.ROOT));
		while (matcher.find()) {
			words.add(matcher.group());
		}
		return words;
	}

	// The description with the channel's line: above the hashtags when it has a hashtag line, else at the end. Text that has it stays as it is.
	static String withLine(String description, String line) {
		if (line.isEmpty() || description.isEmpty() || description.contains(line)) {
			return description;
		}
		List<String> rows = new ArrayList<>(List.of(description.split("\n", -1)));
		for (int i = 0; i < rows.size(); i++) {
			if (rows.get(i).matches("^#\\S.*")) {
				rows.add(i, "");
				rows.add(i, line);
				return String.join("\n", rows);
			}
		}
		return description + "\n\n" + line;
	}

	// Why YouTube did not do it, in words for the AI; never an answer body or a secret.
	private static String youtubeNote(ExternalApiException e) {
		return switch (e.code()) {
			case SLOW_DOWN -> NOTE_QUOTA;
			case TIMEOUT, UNREACHABLE -> NOTE_UNREACHABLE;
			case AUTH_REFUSED -> "YouTube did not accept the channel's sign-in for this step.";
			default -> e.getMessage() == null ? NOTE_NOT_NOW : cut(e.getMessage(), 200) + ".";
		};
	}

	private static String soundLanguage(VideoChannelDto channel) {
		return channel.getLanguages().isEmpty() ? "en" : channel.getLanguages().get(0);
	}

	private void putTime(Map<String, Object> data, Instant publishAt) {
		data.put("publicAt", publishAt.truncatedTo(ChronoUnit.SECONDS).toString());
		data.put("publicAtIndia", india(publishAt));
	}

	private String india(Instant at) {
		return INDIA.format(at.atZone(clock.getZone()));
	}

	private static String link(String videoId) {
		return "https://youtu.be/" + videoId;
	}

	private static LocalTime time(String value) {
		try {
			return LocalTime.parse(value);
		} catch (DateTimeParseException | NullPointerException e) {
			return LocalTime.of(17, 0);
		}
	}

	private static LocalDate day(String value) {
		try {
			return value == null || value.isBlank() ? null : LocalDate.parse(value);
		} catch (DateTimeParseException e) {
			return null;
		}
	}

	static AiCallResultDto ok(String call, String note, Map<String, Object> data) {
		AiCallResultDto result = new AiCallResultDto();
		result.setCall(call);
		result.setOk(true);
		result.setCode("ok");
		result.setNote(note);
		result.setData(new LinkedHashMap<>(data));
		return result;
	}

	static AiCallResultDto refused(String call, String note) {
		AiCallResultDto result = new AiCallResultDto();
		result.setCall(call);
		result.setOk(false);
		result.setCode("refused");
		result.setNote(note);
		return result;
	}

	// One line of text from what the AI sent: no control characters, single spaces.
	private static String line(Object value) {
		return value instanceof String || value instanceof Number || value instanceof Boolean ? String.valueOf(value).replaceAll("\\p{Cntrl}", " ").replaceAll("\\s+", " ").trim() : "";
	}

	// Text of several lines: line ends kept, other control characters taken out.
	private static String block(Object value) {
		return value instanceof String text ? text.replace("\r\n", "\n").replace('\r', '\n').replaceAll("[\\p{Cntrl}&&[^\n]]", " ").replaceAll("[ \t]+\n", "\n").strip() : "";
	}

	private static List<String> list(Object value) {
		List<String> list = new ArrayList<>();
		if (value instanceof List<?> items) {
			for (Object item : items) {
				String one = line(item);
				if (!one.isEmpty()) {
					list.add(one);
				}
			}
		}
		return list;
	}

	// texts as the AI sends them: language code -> title and description.
	private static Map<String, YoutubeClient.Text> texts(Object value) {
		Map<String, YoutubeClient.Text> texts = new LinkedHashMap<>();
		if (value instanceof Map<?, ?> map) {
			map.forEach((code, text) -> {
				if (text instanceof Map<?, ?> one) {
					texts.put(line(code).toLowerCase(Locale.ROOT), new YoutubeClient.Text(line(one.get("title")), block(one.get("description"))));
				}
			});
		}
		return texts;
	}

	private static long number(Object value) {
		try {
			return value instanceof Number number ? Math.max(0L, number.longValue()) : Math.max(0L, Long.parseLong(line(value)));
		} catch (NumberFormatException e) {
			return 0L;
		}
	}

	private static String cut(String value, int max) {
		return value == null ? "" : value.length() <= max ? value : value.substring(0, max);
	}

	private static String json(List<String> words) {
		return JSON.valueToTree(words).toString();
	}

	private static String textsJson(Map<String, YoutubeClient.Text> texts) {
		ObjectNode node = JSON.createObjectNode();
		texts.forEach((code, text) -> node.putObject(code).put("title", text.title()).put("description", text.description()));
		return node.toString();
	}

	private static List<String> words(String json) {
		List<String> words = new ArrayList<>();
		try {
			JsonNode node = json == null ? null : JSON.readTree(json);
			if (node != null && node.isArray()) {
				node.forEach(one -> words.add(one.asText("")));
			}
		} catch (JsonProcessingException e) {
			// Stored by this class; an unreadable list counts as empty.
		}
		return words;
	}

	private static Map<String, YoutubeClient.Text> storedTexts(String json) {
		Map<String, YoutubeClient.Text> texts = new LinkedHashMap<>();
		try {
			JsonNode node = json == null ? null : JSON.readTree(json);
			if (node != null && node.isObject()) {
				node.fields().forEachRemaining(one -> texts.put(one.getKey(), new YoutubeClient.Text(one.getValue().path("title").asText(""), one.getValue().path("description").asText(""))));
			}
		} catch (JsonProcessingException e) {
			// Stored by this class; unreadable texts count as none.
		}
		return texts;
	}
}
