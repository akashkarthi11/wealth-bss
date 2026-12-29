package com.wealth.bss.serviceimplement;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.common.model.dao.IfWealthVideoGuideDao;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.bss.serviceinterface.IfVideoGuideService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoGuideDto;
import com.wealth.common.model.dto.videoideas.VideoGuidesDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class VideoGuideServiceImple implements IfVideoGuideService {

	static final String RESTRICTIONS = "restrictions";
	static final String CARTOON = "cartoon";
	static final String CREATOR = "creator";
	static final String SEO = "seo";
	static final String VIEWER_TEST = "viewer_test";
	static final String LESSONS = "lessons";
	// The order of the cards on the screen and of the guides an AI gets.
	static final List<String> KINDS = List.of(CREATOR, SEO, VIEWER_TEST, LESSONS, RESTRICTIONS, CARTOON);
	static final int BODY_MAX = 60000;
	static final int LESSON_MAX = 600;
	static final String NOTE_NO_CHANNEL = "Add a channel first.";
	static final String NOTE_EMPTY = "A guide cannot be empty.";
	static final String NOTE_TOO_LONG = "A guide can have at most 60,000 letters.";
	static final String NOTE_UNCHANGED = "Nothing changed, so no new version was saved.";
	static final String NOTE_VERSION_GONE = "This version is not there.";
	static final String NOTE_ALREADY_IN_USE = "This version is the one in use.";
	static final String NOTE_LESSON_TEXT = "Send the lesson as text of 1 to 600 letters.";
	static final String NOTE_LESSONS_FULL = "The lessons guide is full. The owner has to shorten it first.";
	static final String BY_APP = "Wealth app";
	static final String BY_OWNER = "the owner";
	private static final int ID_LENGTH = 36;
	private static final int SAVED_BY_MAX = 80;

	// What a channel starts with when the user has no guides to copy. Plain words, so that any AI can follow them.
	static final Map<String, String> STARTERS = Map.of(
			CARTOON, """
					# Cartoon guide

					For a channel with Cartoon switched on: every video is an animation. Restrictions and the other guides still apply.

					## Where to work
					- Work on your own machine or the owner's computer. Never install or render on the Wealth servers.
					- About 4 processors and 8 GB of memory are comfortable.

					## What must be there
					Check first, and install only what is missing, from the maker's own site or the npm registry. Ask the owner before installing.
					- Node.js 22 or newer
					- Google Chrome, or Chromium
					- FFmpeg with the libx264 and aac encoders
					- three.js: comes with the kit below
					- Fonts for the channel's languages (Tamil: Noto Sans Tamil)
					If the network refuses a download, stop and tell the owner. Do not get it another way.

					## Order of work
					1. Story on one page: who, the problem, what happens, the one thing learned.
					2. Script, scene by scene, with every spoken line.
					3. Characters and places: a fixed look and name for each. At most 4 main characters in one video.
					4. Storyboard: one still for each shot, about one shot for each 4 to 6 seconds.
					5. Voices, then lengths of shots from the voices.
					6. Animate and film frame by frame: a function seek(seconds) draws one moment, headless Chrome takes the picture, FFmpeg joins pictures and sound.
					7. Check stills and then the whole film, run the viewer test, then upload as usual.
					For a film longer than 5 minutes, show the owner the first 2 minutes before making the rest.

					## The ten effects
					Every cartoon video is made with all ten. A video that leaves one out is not finished.
					- Procedural modelling: characters and places built by code.
					- Procedural textures: cloth, walls, floor and sky painted by code.
					- Emissive materials: lamps, windows and magic things give off light.
					- Baked lighting: shade painted into the shapes and soft shadows on the ground.
					- Exponential fog: far things fade into the air.
					- Planar reflection: a floor, water or glass that mirrors what stands on it.
					- GPU instancing: crowds of small things (grass, pebbles, confetti, windows).
					- Bloom: a soft glow around bright things.
					- Motion blur: each picture is the mean of several moments.
					- Colour grade: one look for the whole film.
					Take the time the render needs.
					## The kit: download it from this site
					All ten are ready made. Use the kit; do not write your own.
					1. Download https://wealthapp-pro.vercel.app/cartoon-kit/get.mjs and run: node get.mjs
					2. It puts the kit and three.js in the folder cartoon-kit. Read cartoon-kit/cartoon/README.md and follow it.
					3. three.js comes from this site. Node.js and Chrome come from their makers.
					4. FFmpeg: take it from its maker or npm. Only if the computer has no way to do that (Windows 64-bit): node get.mjs --ffmpeg takes our copy from this site. Never use it to get around a network or security block.

					## Smooth movement
					- Movements flow through poses on curves; they stop only where a hold is meant.
					- Wind up before a big move and settle after it. Body parts do not all start together.
					- Hair and loose clothes move on their own; a standing character still breathes and blinks.
					- Feet do not slide on the floor.
					- 60 pictures a second.
					- Words on screen never cover a face.

					## Honesty
					Use only characters, music and models you have the right to use. Do not copy a character from a film or another channel.
					""",
			RESTRICTIONS, """
					# Restrictions

					What to do and what not to do for this channel. Read it before every video and keep to it.

					## Do
					- Give each video a different format and opening.
					- Check facts on official pages and give the date.
					- Watch the whole video before upload.

					## Don't
					- Upload many similar videos fast.
					- Show a passed deadline as current.
					- Promise returns or give buy or sell tips.
					- Invent experiences or comments.
					- Use clips or music without rights.
					- Buy views or subscribers, or swap subscriptions.
					- Use a title the video does not answer.
					""",
			CREATOR, """
					# Creator guide

					How a video for this channel is made. Follow it step by step.

					1. Take one approved idea. Make the video about that idea only.
					2. Write the script in the first language of the channel, in short spoken sentences. Explain every money word the first time it is used.
					3. Start with the question the viewer has, and answer it in the first 30 seconds. Then explain, with one worked example in rupees.
					4. Say only what a source supports. Give numbers with their date. Never promise a return and never tell the viewer what to buy or sell.
					5. End with a short recap of at most three points.
					6. A long video is 4 to 10 minutes. A short video is under 60 seconds and makes one point.
					7. Put the channel's description line in every description, word for word.
					""",
			SEO, """
					# SEO guide

					How the title, description and tags are written, so that people who search find the video.

					1. Title: the words people type into the YouTube search, at the start. At most 70 letters. No capital-letter shouting and no promise the video does not keep.
					2. Description: the first two lines say what the viewer learns. Then the main points, then the sources, then the channel's description line.
					3. Tags: 8 to 15, the search words first, then close variations. Only words that fit the video.
					4. Chapters: for a long video, a list of times and headings in the description, the first at 0:00.
					5. Thumbnail: at most four large words, readable on a phone.
					6. Write all of it in the language of the video.
					""",
			VIEWER_TEST, """
					# Viewer test guide

					Test the draft script before the video is made.

					1. Read the script as five different viewers of this channel: a beginner, a busy salaried person, a retired person, a student and a doubtful viewer.
					2. For each viewer note: the second they would stop watching and why, one thing they did not understand, and one thing they would search for next.
					3. Change the script where two or more viewers stop or do not understand.
					4. Test again. Go on only when four of the five would watch to the end.
					""",
			LESSONS, """
					# Lessons

					What was learned from earlier videos of this channel. Read it before making a video. New lessons are added at the end, one line each, with the date.
					""");

	private final IfWealthVideoGuideDao dao;
	private final IfWealthVideoChannelDao channelDao;
	private final IfRequestContextService requestContextService;
	private final Clock clock;

	@Autowired
	public VideoGuideServiceImple(IfWealthVideoGuideDao dao, IfWealthVideoChannelDao channelDao, IfRequestContextService requestContextService) {
		this(dao, channelDao, requestContextService, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)));
	}

	VideoGuideServiceImple(IfWealthVideoGuideDao dao, IfWealthVideoChannelDao channelDao, IfRequestContextService requestContextService, Clock clock) {
		this.dao = dao;
		this.channelDao = channelDao;
		this.requestContextService = requestContextService;
		this.clock = clock;
	}

	@Override
	public VideoGuidesDto view(VideoGuideDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		String userId = RequestHeaderUtil.getUserId();
		String channelId = channel(userId, request, false);
		if (channelId == null) {
			VideoGuidesDto none = new VideoGuidesDto();
			none.setNote(NOTE_NO_CHANNEL);
			return none;
		}
		return read(userId, channelId, kind(request, false), null);
	}

	@Override
	public VideoGuidesDto save(VideoGuideDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		String userId = RequestHeaderUtil.getUserId();
		String channelId = channel(userId, request, true);
		String kind = kind(request, true);
		String body = text(request.getBody());
		if (body.isBlank()) {
			return read(userId, channelId, kind, NOTE_EMPTY);
		}
		if (body.length() > BODY_MAX) {
			return read(userId, channelId, kind, NOTE_TOO_LONG);
		}
		if (body.equals(inUse(userId, channelId, kind))) {
			return read(userId, channelId, kind, NOTE_UNCHANGED);
		}
		dao.insertNext(channelId, kind, body, by(dao.findUserName(userId)));
		// Done: no note. A note always means it was not done.
		return read(userId, channelId, kind, null);
	}

	@Override
	public VideoGuidesDto restore(VideoGuideDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		String userId = RequestHeaderUtil.getUserId();
		String channelId = channel(userId, request, true);
		String kind = kind(request, true);
		if (request.getVersion() == null || request.getVersion() < 1) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		VideoGuideDto older = dao.findVersion(channelId, kind, request.getVersion());
		if (older == null) {
			return read(userId, channelId, kind, NOTE_VERSION_GONE);
		}
		if (older.getBody().equals(inUse(userId, channelId, kind))) {
			return read(userId, channelId, kind, NOTE_ALREADY_IN_USE);
		}
		dao.insertNext(channelId, kind, older.getBody(), by(dao.findUserName(userId)));
		return read(userId, channelId, kind, null);
	}

	@Override
	public List<VideoGuideDto> current(String userId, String channelId) {
		List<VideoGuideDto> guides = dao.findCurrent(channelId);
		Set<String> have = guides.stream().map(VideoGuideDto::getKind).collect(Collectors.toSet());
		if (!have.containsAll(KINDS)) {
			start(userId, channelId, have);
			guides = dao.findCurrent(channelId);
		}
		List<VideoGuideDto> ordered = new ArrayList<>(guides);
		ordered.removeIf(guide -> !KINDS.contains(guide.getKind()));
		ordered.sort(Comparator.comparingInt(guide -> KINDS.indexOf(guide.getKind())));
		return ordered;
	}

	@Override
	public Lesson addLesson(String userId, String channelId, String keyName, String text) {
		String line = text == null ? "" : text.replaceAll("\\p{Cntrl}", " ").replaceAll("\\s+", " ").trim();
		if (line.isEmpty() || line.length() > LESSON_MAX) {
			return new Lesson(null, NOTE_LESSON_TEXT);
		}
		String before = inUse(userId, channelId, LESSONS);
		String body = (before == null ? "" : before.stripTrailing() + "\n") + "- " + LocalDate.now(clock) + " (" + keyName + "): " + line + "\n";
		if (body.length() > BODY_MAX) {
			return new Lesson(null, NOTE_LESSONS_FULL);
		}
		return new Lesson(dao.insertNext(channelId, LESSONS, body, by(keyName)), null);
	}

	// Gives the channel the kinds it lacks. A channel with no guide at all copies the user's oldest channel that has some, except its lessons; what is still missing is the app's starter text.
	private void start(String userId, String channelId, Set<String> have) {
		String source = have.isEmpty() ? dao.findSourceChannel(userId, channelId) : null;
		List<VideoGuideDto> copied = source == null ? List.of() : dao.findCurrent(source);
		for (String kind : KINDS) {
			if (have.contains(kind)) {
				continue;
			}
			// Lessons are a channel's own: a new channel starts them empty.
			VideoGuideDto from = LESSONS.equals(kind) ? null : copied.stream().filter(guide -> kind.equals(guide.getKind())).findFirst().orElse(null);
			dao.insertFirst(channelId, kind, from == null ? STARTERS.get(kind) : from.getBody(), BY_APP);
		}
	}

	// The text in use of one kind; null when the channel has none.
	private String inUse(String userId, String channelId, String kind) {
		return current(userId, channelId).stream().filter(guide -> kind.equals(guide.getKind())).map(VideoGuideDto::getBody).findFirst().orElse(null);
	}

	private VideoGuidesDto read(String userId, String channelId, String kind, String note) {
		VideoGuidesDto view = new VideoGuidesDto();
		view.setChannelId(channelId);
		view.setGuides(current(userId, channelId));
		view.setVersions(kind == null ? new ArrayList<>() : dao.findVersions(channelId, kind));
		view.setNote(note);
		return view;
	}

	// The channel asked for when it is one of the user's own; none asked for = the first (null when the user has none), unless one is needed.
	private String channel(String userId, VideoGuideDto request, boolean needed) {
		if (request == null && needed) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String asked = request == null || request.getChannelId() == null ? "" : request.getChannelId().trim();
		List<VideoChannelDto> mine = channelDao.findByUser(userId);
		if (asked.isEmpty() && !needed) {
			return mine.isEmpty() ? null : mine.get(0).getId();
		}
		if (asked.length() != ID_LENGTH || mine.stream().noneMatch(one -> one.getId().equals(asked))) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return asked;
	}

	private static String kind(VideoGuideDto request, boolean needed) {
		String kind = request == null || request.getKind() == null ? "" : request.getKind().trim();
		if (kind.isEmpty() && !needed) {
			return null;
		}
		if (!KINDS.contains(kind)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return kind;
	}

	// The text as written, with one kind of line end and without characters the database cannot keep.
	private static String text(String body) {
		return body == null ? "" : body.replace("\r\n", "\n").replace('\r', '\n').replace("\u0000", "");
	}

	private static String by(String name) {
		String by = name == null ? "" : name.replaceAll("\\p{Cntrl}", " ").trim();
		return by.isEmpty() ? BY_OWNER : by.length() > SAVED_BY_MAX ? by.substring(0, SAVED_BY_MAX) : by;
	}
}
