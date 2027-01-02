package com.wealth.bss.serviceimplement;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthCharacterDao;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao.Cast;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao.Idea;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao.Job;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao.Shot;
import com.wealth.bss.serviceinterface.IfRenderCloudService;
import com.wealth.bss.serviceinterface.IfRenderService;
import com.wealth.bss.serviceinterface.IfVideoShotService;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;

// The shots of an AI video: the app's AI writes them from the story, the owner changes them, and laptops make each one as a clip.
@Service
public class VideoShotServiceImple implements IfVideoShotService {

	private static final KarthiLogger LOGGER = new KarthiLogger(VideoShotServiceImple.class);
	private static final Pattern ID = Pattern.compile("^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$");
	private static final ObjectMapper JSON = new ObjectMapper();
	static final int SHOTS_MAX = 120;
	static final int SECONDS_MIN = 2;
	static final int SECONDS_MAX = 10;
	static final int SECONDS_USUAL = 5;
	static final int WHO_MAX = 2;
	static final int FORMS = 3;
	static final int ACTION_MAX = 600;
	static final int SAY_MAX = 300;
	// A shot marked high is made with the better model where a machine can hold it.
	static final String LOW = "low";
	static final String HIGH = "high";
	static final int STORY_MAX = 12000;
	// The length the AI writes for when the video has none of its own.
	static final int LENGTH_USUAL = 60;
	static final int TITLE_MAX = 80;
	static final Map<String, String> LANGUAGES = Map.of("ta", "Tamil", "en", "English", "hi", "Hindi", "te", "Telugu", "ml", "Malayalam", "kn", "Kannada");

	static final String NOTE_GONE = "This video is no longer planned. Nothing was changed.";
	static final String NOTE_NOT_AI = "This video is not set to be made as an AI video. Choose AI video for it first.";
	static final String NOTE_NO_AI = "The app's AI is not set up, so it cannot write the shots. You can write them yourself.";
	static final String NOTE_AI_FAILED = "The app's AI did not give usable shots. Try again in a while, or write them yourself.";
	static final String NOTE_WRITTEN = " shots written. Read them, change what is wrong, then start the video.";
	static final String NOTE_USUAL = " They fill one minute: set Video length for a longer video.";
	static final String NOTE_SAVED = "Saved.";
	static final String NOTE_SHOTS = "A video has 1 to 120 shots. Each is 2 to 10 seconds, says what is seen in 1 to 600 letters, and the voice says at most 300 letters.";
	static final String NOTE_WHO = "A shot shows at most two characters, and only characters of this channel.";
	static final String NOTE_COUNT = "While the video is being made the number of shots cannot change. Stop the video first.";
	static final String NOTE_BUSY = "The video is being made. Stop it first.";
	static final String NOTE_NO_SHOTS = "Write the shots first.";
	static final String NOTE_NO_REFS = " has no reference image ticked for AI video. Tick one on the Characters tab.";
	static final String NOTE_OTHER_JOB = "Another video is being made just now. Wait until it is done, or stop it.";
	static final String NOTE_STARTED = "Started. A laptop that runs the shot maker takes the shots one by one.";
	static final String NOTE_STOPPED = "Stopped. The clips made so far are removed.";
	static final String NOTE_NO_JOB = "This video is not being made.";
	static final String NOTE_RETRY = "The failed shots go out again.";
	static final String NOTE_REMAKE = "The shot is made again; the video is joined again when it is here.";
	static final String NOTE_REJOIN = "The clips are being joined again.";
	static final String NOTE_UPLOADING = "This video is on its way to YouTube. It cannot change now.";
	static final String NOTE_NO_CLIP = "This clip is not here yet.";
	static final String NOTE_UNKNOWN = "There is no such call.";
	static final String NOTE_AUTO_ON = "On. The app now writes the shots, has the clips made, joins them and uploads the video as Private. It goes public at the time the app sets, without asking you again.";
	static final String NOTE_AUTO_OFF = "Off. Nothing more happens by itself.";

	private static final String SYSTEM = "You plan the shots of a short video that an AI video model makes clip by clip. Answer with one JSON object only, no other text.";

	private final IfWealthVideoShotDao dao;
	private final IfWealthVideoMakeDao makeDao;
	private final IfWealthCharacterDao characterDao;
	private final IfRenderService render;
	private final ChatClient chat;
	// Modal makes the shots when no laptop does; null in tests that do not need it.
	private IfRenderCloudService cloud;

	@Autowired
	public VideoShotServiceImple(IfWealthVideoShotDao dao, IfWealthVideoMakeDao makeDao, IfWealthCharacterDao characterDao, IfRenderService render, ObjectProvider<ChatClient.Builder> chat) {
		this(dao, makeDao, characterDao, render, built(chat));
	}

	@Autowired(required = false)
	void setCloud(IfRenderCloudService cloud) {
		this.cloud = cloud;
	}

	VideoShotServiceImple(IfWealthVideoShotDao dao, IfWealthVideoMakeDao makeDao, IfWealthCharacterDao characterDao, IfRenderService render, ChatClient chat) {
		this.dao = dao;
		this.makeDao = makeDao;
		this.characterDao = characterDao;
		this.render = render;
		this.chat = chat;
	}

	private static ChatClient built(ObjectProvider<ChatClient.Builder> chat) {
		ChatClient.Builder builder = chat == null ? null : chat.getIfAvailable();
		return builder == null ? null : builder.build();
	}

	@Override
	public boolean handles(String call) {
		return call != null && call.startsWith("shots-");
	}

	@Override
	public Map<String, IfWealthVideoShotDao.Brief> briefs(String userId) {
		Map<String, IfWealthVideoShotDao.Brief> all = new LinkedHashMap<>();
		dao.findBriefs(userId).forEach(one -> all.put(one.ideaId(), one));
		return all;
	}

	@Override
	public AiCallResultDto owner(String userId, String call, Map<String, Object> data) {
		String ideaId = data.get("ideaId") instanceof String text ? text.trim().toLowerCase(Locale.ROOT) : "";
		Idea idea = ID.matcher(ideaId).matches() ? dao.findIdea(userId, ideaId) : null;
		if (idea == null) {
			return result(false, NOTE_GONE, new LinkedHashMap<>());
		}
		try {
			switch (call) {
			case "shots-view":
				return view(userId, idea, true, "");
			case "shots-write":
				return write(userId, idea);
			case "shots-save":
				return save(userId, idea, data);
			case "shots-voice":
				dao.saveVoice(userId, ideaId, Boolean.TRUE.equals(data.get("voice")));
				return view(userId, dao.findIdea(userId, ideaId), true, NOTE_SAVED);
			case "shots-auto":
				return auto(userId, idea, Boolean.TRUE.equals(data.get("auto")));
			case "shots-start":
				return start(userId, idea);
			case "shots-stop":
				return stop(userId, idea);
			case "shots-retry":
				return retry(userId, idea);
			case "shots-remake":
				return remake(userId, idea, data.get("n") instanceof Number n ? n.intValue() : 0);
			case "shots-rejoin":
				return rejoin(userId, idea);
			case "shots-clip":
				return clip(userId, idea, data);
			default:
				return result(false, NOTE_UNKNOWN, new LinkedHashMap<>());
			}
		} catch (IOException e) {
			LOGGER.error("Shots call failed: " + e.getClass().getSimpleName());
			return view(userId, idea, false, "The app could not do this just now. Try again in a while.");
		}
	}

	// The channel's characters with their forms, for the writer and for the screen.
	private List<Map<String, Object>> cast(String userId, Idea idea) {
		List<IfWealthCharacterDao.Character> known = characterDao.findCharacters(userId);
		List<Map<String, Object>> cast = new ArrayList<>();
		for (Cast one : makeDao.findCast(userId)) {
			if (!one.channelId().equals(idea.channelId())) {
				continue;
			}
			List<String> forms = new ArrayList<>(List.of("Normal"));
			String details = known.stream().filter(each -> each.id().equals(one.id())).map(IfWealthCharacterDao.Character::details).findFirst().orElse("");
			try {
				for (JsonNode form : details == null || details.isBlank() ? JSON.createArrayNode() : JSON.readTree(details).path("forms")) {
					if (forms.size() < FORMS && !form.path("name").asText("").isEmpty()) {
						forms.add(form.path("name").asText());
					}
				}
			} catch (IOException e) {
				// A character whose details cannot be read has only its normal form.
			}
			int inText = VideoMakeServiceImple.count(one.name(), idea.title()) + VideoMakeServiceImple.count(one.name(), idea.story());
			Map<String, Object> map = new LinkedHashMap<>();
			map.put("id", one.id());
			map.put("name", one.name());
			map.put("aiRefs", one.aiRefs());
			map.put("forms", forms);
			map.put("on", idea.charactersSet() ? idea.characters().contains(one.id()) : inText > 0);
			cast.add(map);
		}
		return cast;
	}

	private AiCallResultDto view(String userId, Idea idea, boolean ok, String note) {
		List<Shot> shots = dao.findShots(idea.id());
		Job job = dao.findJob(userId, idea.id());
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("ideaId", idea.id());
		data.put("title", idea.title());
		data.put("format", idea.format());
		data.put("aiVideo", aiVideo(userId, idea));
		data.put("fps", VideoMakeServiceImple.rate(VideoMakeServiceImple.AI_VIDEO, idea.fps()));
		data.put("lengthSeconds", idea.lengthSeconds());
		data.put("voice", idea.voice());
		data.put("canWrite", chat != null);
		IfWealthVideoShotDao.Auto auto = dao.findAuto(userId, idea.id());
		data.put("auto", auto != null && auto.on());
		data.put("autoNote", auto == null || auto.note() == null ? "" : auto.note());
		data.put("seconds", shots.stream().mapToInt(Shot::seconds).sum());
		data.put("shots", shots.stream().map(one -> {
			Map<String, Object> map = new LinkedHashMap<>();
			map.put("n", one.n());
			map.put("seconds", one.seconds());
			map.put("who", one.who());
			map.put("form", one.form());
			map.put("action", one.action());
			map.put("say", one.say());
			map.put("quality", one.quality());
			return map;
		}).toList());
		data.put("cast", cast(userId, idea));
		Map<String, Object> limits = new LinkedHashMap<>();
		limits.put("shots", SHOTS_MAX);
		limits.put("secondsMin", SECONDS_MIN);
		limits.put("secondsMax", SECONDS_MAX);
		limits.put("action", ACTION_MAX);
		limits.put("say", SAY_MAX);
		limits.put("who", WHO_MAX);
		data.put("limits", limits);
		IfRenderCloudService.ShotMaker maker = cloud == null ? null : cloud.shotMaker(userId);
		if (maker != null) {
			data.put("modal", Map.of("state", maker.state(), "starts", maker.starts(), "note", maker.note(), "leftCents", Math.max(0, maker.maxCents() - maker.usedCents()),
					"costCents", costCents(shots), "minutes", minutes(shots)));
		}
		if (job != null) {
			Map<String, Object> made = new LinkedHashMap<>();
			made.put("id", job.id());
			made.put("status", job.status());
			made.put("parts", job.parts());
			made.put("videoBytes", job.videoBytes());
			made.put("note", job.joinNote());
			made.put("list", dao.findParts(job.id()).stream().map(one -> {
				Map<String, Object> map = new LinkedHashMap<>();
				map.put("n", one.part());
				map.put("state", "waiting".equals(one.state()) && one.tries() >= 3 ? "failed" : one.state());
				map.put("laptop", one.laptop());
				map.put("bytes", one.bytes());
				map.put("tries", one.tries());
				map.put("note", one.note());
				return map;
			}).toList());
			data.put("job", made);
		}
		return result(ok, note, data);
	}

	// The small model makes a piece of five seconds in about ten minutes for 25 cents, after a start of five minutes.
	// One hard shot puts the whole session on the larger card: the figures for it are a first guess until a real run.
	static int minutes(List<Shot> shots) {
		boolean big = shots.stream().anyMatch(VideoShotServiceImple::hard);
		return shots.isEmpty() ? 0 : 5 + shots.stream().mapToInt(one -> pieces(one) * (hard(one) ? 20 : big ? 7 : 10)).sum();
	}

	static int costCents(List<Shot> shots) {
		boolean big = shots.stream().anyMatch(VideoShotServiceImple::hard);
		return shots.isEmpty() ? 0 : (big ? 25 : 12) + shots.stream().mapToInt(one -> pieces(one) * (hard(one) ? 100 : big ? 35 : 25)).sum();
	}

	private static int pieces(Shot one) {
		return one.seconds() > 5 ? 2 : 1;
	}

	private static boolean hard(Shot one) {
		return HIGH.equals(one.quality());
	}

	private boolean aiVideo(String userId, Idea idea) {
		return makeDao.findChannels(userId).stream().filter(one -> one.id().equals(idea.channelId()))
				.anyMatch(one -> VideoMakeServiceImple.AI_VIDEO.equals(VideoMakeServiceImple.way(one, idea.makeAs())));
	}

	private AiCallResultDto write(String userId, Idea idea) {
		if (!aiVideo(userId, idea)) {
			return view(userId, idea, false, NOTE_NOT_AI);
		}
		if (dao.findJob(userId, idea.id()) != null) {
			return view(userId, idea, false, NOTE_BUSY);
		}
		if (chat == null) {
			return view(userId, idea, false, NOTE_NO_AI);
		}
		List<Map<String, Object>> cast = cast(userId, idea);
		int length = idea.lengthSeconds() > 0 ? idea.lengthSeconds() : LENGTH_USUAL;
		int count = Math.max(2, Math.min(SHOTS_MAX, Math.round(length / (float) SECONDS_USUAL)));
		List<Shot> shots;
		try {
			shots = read(chat.prompt().system(SYSTEM).user(prompt(idea, cast, count)).call().content(), cast, count);
		} catch (RuntimeException e) {
			LOGGER.error("Shot writing failed: " + e.getClass().getSimpleName());
			shots = List.of();
		}
		if (shots.isEmpty()) {
			return view(userId, idea, false, NOTE_AI_FAILED);
		}
		dao.saveShots(idea.id(), shots);
		return view(userId, idea, true, shots.size() + NOTE_WRITTEN + (idea.lengthSeconds() > 0 ? "" : NOTE_USUAL));
	}

	// What the writer is asked: the story, the characters that may be shown, and the shape of the answer.
	static String prompt(Idea idea, List<Map<String, Object>> cast, int count) {
		StringBuilder text = new StringBuilder();
		text.append("Video title: ").append(idea.title()).append('\n');
		text.append("Channel: ").append(idea.channel()).append(idea.topic().isBlank() ? "" : " (" + cut(idea.topic(), 300) + ")").append('\n');
		text.append("Picture: ").append("short".equals(idea.format()) ? "tall, 9:16" : "wide, 16:9").append('\n');
		text.append("Story:\n").append(idea.story().isBlank() ? "(no story was written; tell the title's subject simply)" : cut(idea.story(), STORY_MAX)).append("\n\n");
		text.append("Characters that may be shown (use these exact names, nobody else by name):\n");
		List<Map<String, Object>> shown = cast.stream().filter(one -> Boolean.TRUE.equals(one.get("on"))).toList();
		if (shown.isEmpty()) {
			text.append("(none: show places, things and people without a name)\n");
		}
		for (Map<String, Object> one : shown) {
			text.append("- ").append(one.get("name")).append("; forms: ").append(String.join(", ", strings(one.get("forms")))).append('\n');
		}
		String language = LANGUAGES.getOrDefault(idea.language(), "English");
		text.append("\nWrite exactly ").append(count).append(" shots of ").append(SECONDS_USUAL).append(" seconds that tell the story from start to end.\n");
		text.append("Rules: one simple action and one camera view in each shot; at most two characters in a shot; no text or writing in the picture; ");
		text.append("\"action\" is in English, at most 300 letters, and says what is seen: place, light, who does what, how the camera moves; ");
		text.append("\"say\" is what the story teller says during the shot, in ").append(language).append(", at most 12 words, and together the lines tell the whole story; ");
		text.append("\"who\" lists the names of the characters seen (may be empty); \"form\" is the form of the first character, or \"Normal\"; ");
		text.append("\"quality\" is \"high\" only for a shot that is hard for a small video model (a face close to the camera, two characters together, fast movement, ");
		text.append("fire, water, a crowd, a change of form) and \"low\" for every other shot; most shots are \"low\".\n");
		text.append("Answer: {\"shots\":[{\"seconds\":5,\"who\":[\"Name\"],\"form\":\"Normal\",\"quality\":\"low\",\"action\":\"...\",\"say\":\"...\"}]}");
		return text.toString();
	}

	// The writer's answer as shots; what does not fit is repaired or left out, and names become the characters' ids.
	static List<Shot> read(String answer, List<Map<String, Object>> cast, int count) {
		int from = answer == null ? -1 : answer.indexOf('{'), to = answer == null ? -1 : answer.lastIndexOf('}');
		if (from < 0 || to <= from) {
			return List.of();
		}
		List<Shot> shots = new ArrayList<>();
		try {
			for (JsonNode one : JSON.readTree(answer.substring(from, to + 1)).path("shots")) {
				String action = cut(one.path("action").asText("").replaceAll("\\s+", " ").trim(), ACTION_MAX);
				if (action.isEmpty() || shots.size() >= Math.min(count, SHOTS_MAX)) {
					continue;
				}
				List<String> who = new ArrayList<>();
				int form = 1;
				for (JsonNode name : one.path("who")) {
					Map<String, Object> found = cast.stream().filter(each -> String.valueOf(each.get("name")).equalsIgnoreCase(name.asText("").trim())).findFirst().orElse(null);
					if (found != null && who.size() < WHO_MAX && !who.contains(String.valueOf(found.get("id")))) {
						if (who.isEmpty()) {
							int named = strings(found.get("forms")).stream().map(each -> each.toLowerCase(Locale.ROOT)).toList().indexOf(one.path("form").asText("").trim().toLowerCase(Locale.ROOT));
							form = named < 0 ? 1 : named + 1;
						}
						who.add(String.valueOf(found.get("id")));
					}
				}
				int seconds = one.path("seconds").asInt(SECONDS_USUAL);
				shots.add(new Shot(shots.size() + 1, Math.max(SECONDS_MIN, Math.min(SECONDS_MAX, seconds)), who, form, action, cut(one.path("say").asText("").replaceAll("\\s+", " ").trim(), SAY_MAX),
						HIGH.equalsIgnoreCase(one.path("quality").asText("").trim()) ? HIGH : LOW));
			}
		} catch (IOException e) {
			return List.of();
		}
		return shots;
	}

	// Everything is checked before anything is written.
	private AiCallResultDto save(String userId, Idea idea, Map<String, Object> data) {
		List<String> known = cast(userId, idea).stream().map(one -> String.valueOf(one.get("id"))).toList();
		List<Shot> shots = new ArrayList<>();
		if (!(data.get("shots") instanceof List<?> sent) || sent.isEmpty() || sent.size() > SHOTS_MAX) {
			return view(userId, idea, false, NOTE_SHOTS);
		}
		for (Object each : sent) {
			if (!(each instanceof Map<?, ?> one)) {
				return view(userId, idea, false, NOTE_SHOTS);
			}
			int seconds = one.get("seconds") instanceof Number n ? n.intValue() : 0;
			int form = one.get("form") instanceof Number n ? n.intValue() : 1;
			String action = one.get("action") instanceof String text ? text.replaceAll("\\s+", " ").trim() : "";
			String say = one.get("say") instanceof String text ? text.replaceAll("\\s+", " ").trim() : "";
			if (seconds < SECONDS_MIN || seconds > SECONDS_MAX || form < 1 || form > FORMS || action.isEmpty() || action.length() > ACTION_MAX || say.length() > SAY_MAX) {
				return view(userId, idea, false, NOTE_SHOTS);
			}
			List<String> who = new ArrayList<>();
			for (Object id : one.get("who") instanceof List<?> list ? list : List.of()) {
				String character = String.valueOf(id).toLowerCase(Locale.ROOT);
				if (!known.contains(character) || who.contains(character)) {
					return view(userId, idea, false, NOTE_WHO);
				}
				who.add(character);
			}
			if (who.size() > WHO_MAX) {
				return view(userId, idea, false, NOTE_WHO);
			}
			shots.add(new Shot(shots.size() + 1, seconds, who, form, action, say, HIGH.equals(one.get("quality")) ? HIGH : LOW));
		}
		Job job = dao.findJob(userId, idea.id());
		if (job != null && job.parts() != shots.size()) {
			return view(userId, idea, false, NOTE_COUNT);
		}
		dao.saveShots(idea.id(), shots);
		if (data.get("voice") instanceof Boolean voice) {
			dao.saveVoice(userId, idea.id(), voice);
		}
		return view(userId, dao.findIdea(userId, idea.id()), true, NOTE_SAVED);
	}

	// Switched on only for a video that is set to be made as an AI video: the owner's yes to every step up to the upload.
	private AiCallResultDto auto(String userId, Idea idea, boolean on) {
		if (on && !aiVideo(userId, idea)) {
			return view(userId, idea, false, NOTE_NOT_AI);
		}
		dao.saveAuto(userId, idea.id(), on);
		return view(userId, idea, true, on ? NOTE_AUTO_ON : NOTE_AUTO_OFF);
	}

	private AiCallResultDto start(String userId, Idea idea) throws IOException {
		if (!aiVideo(userId, idea)) {
			return view(userId, idea, false, NOTE_NOT_AI);
		}
		List<Shot> shots = dao.findShots(idea.id());
		if (shots.isEmpty()) {
			return view(userId, idea, false, NOTE_NO_SHOTS);
		}
		Job job = dao.findJob(userId, idea.id());
		if (job != null && "open".equals(job.status())) {
			return view(userId, idea, false, NOTE_BUSY);
		}
		if (uploading(idea)) {
			return view(userId, idea, false, NOTE_UPLOADING);
		}
		for (Map<String, Object> one : cast(userId, idea)) {
			if (one.get("aiRefs") instanceof Integer refs && refs == 0 && shots.stream().anyMatch(shot -> shot.who().contains(String.valueOf(one.get("id"))))) {
				return view(userId, idea, false, one.get("name") + NOTE_NO_REFS);
			}
		}
		// An older joined video of this planned video goes, as it does for a cartoon.
		render.tidy(userId, idea.id());
		String id = dao.insertJob(userId, idea.id(), cut(idea.title(), TITLE_MAX), shots.size(), VideoMakeServiceImple.rate(VideoMakeServiceImple.AI_VIDEO, idea.fps()));
		return view(userId, idea, id != null, id == null ? NOTE_OTHER_JOB : NOTE_STARTED);
	}

	private AiCallResultDto stop(String userId, Idea idea) throws IOException {
		Job job = dao.findJob(userId, idea.id());
		if (job == null) {
			return view(userId, idea, false, NOTE_NO_JOB);
		}
		if (uploading(idea)) {
			return view(userId, idea, false, NOTE_UPLOADING);
		}
		if (dao.closeJob(userId, job.id())) {
			render.dropFiles(job.id());
		}
		return view(userId, idea, true, NOTE_STOPPED);
	}

	private AiCallResultDto retry(String userId, Idea idea) {
		Job job = dao.findJob(userId, idea.id());
		if (job == null || !"open".equals(job.status())) {
			return view(userId, idea, false, NOTE_NO_JOB);
		}
		dao.retry(job.id());
		return view(userId, idea, true, NOTE_RETRY);
	}

	private AiCallResultDto remake(String userId, Idea idea, int n) throws IOException {
		Job job = dao.findJob(userId, idea.id());
		if (job == null || n < 1 || n > job.parts()) {
			return view(userId, idea, false, NOTE_NO_JOB);
		}
		if (uploading(idea)) {
			return view(userId, idea, false, NOTE_UPLOADING);
		}
		if ("joined".equals(job.status()) && !dao.reopenJob(userId, job.id())) {
			return view(userId, idea, false, NOTE_OTHER_JOB);
		}
		dao.remake(job.id(), n);
		render.dropClip(job.id(), n);
		return view(userId, idea, true, NOTE_REMAKE);
	}

	private AiCallResultDto rejoin(String userId, Idea idea) {
		Job job = dao.findJob(userId, idea.id());
		if (job == null) {
			return view(userId, idea, false, NOTE_NO_JOB);
		}
		if (uploading(idea)) {
			return view(userId, idea, false, NOTE_UPLOADING);
		}
		if ("joined".equals(job.status()) && !dao.reopenJob(userId, job.id())) {
			return view(userId, idea, false, NOTE_OTHER_JOB);
		}
		render.joinIfReady(userId, job.id());
		return view(userId, idea, true, NOTE_REJOIN);
	}

	private AiCallResultDto clip(String userId, Idea idea, Map<String, Object> data) throws IOException {
		Job job = dao.findJob(userId, idea.id());
		long offset = data.get("offset") instanceof Number n ? n.longValue() : -1;
		Map<String, Object> piece = job == null ? null : render.clipPiece(userId, job.id(), data.get("n") instanceof Number n ? n.intValue() : 0, offset);
		return piece == null ? result(false, NOTE_NO_CLIP, new LinkedHashMap<>()) : result(true, "", piece);
	}

	// The file is on its way to YouTube or already there.
	private boolean uploading(Idea idea) {
		IfWealthVideoShotDao.Upload upload = dao.findUpload(idea.id());
		return upload != null && List.of("open", "uploaded", "done").contains(upload.state());
	}

	private static List<String> strings(Object list) {
		return list instanceof List<?> all ? all.stream().map(String::valueOf).toList() : List.of();
	}

	private static String cut(String text, int max) {
		return text == null ? "" : text.length() > max ? text.substring(0, max) : text;
	}

	private static AiCallResultDto result(boolean ok, String note, Map<String, Object> data) {
		AiCallResultDto result = new AiCallResultDto();
		result.setCall("shots");
		result.setOk(ok);
		result.setCode(ok ? "ok" : "refused");
		result.setNote(note);
		result.setData(data);
		return result;
	}
}
