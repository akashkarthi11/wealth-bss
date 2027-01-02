package com.wealth.bss.serviceimplement;

import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthCharacterDao;
import com.wealth.bss.common.model.dao.IfWealthRenderDao;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao;
import com.wealth.bss.config.VoiceClient;
import com.wealth.bss.common.utils.security.LoginRateLimiter;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfCharacterService;
import com.wealth.bss.serviceinterface.IfRenderService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.model.dto.videoideas.AiKeyDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class RenderServiceImple implements IfRenderService {

	private static final KarthiLogger LOGGER = new KarthiLogger(RenderServiceImple.class);
	static final String KEY_PREFIX = "rk_";
	private static final Pattern KEY = Pattern.compile("^rk_[A-Za-z0-9_-]{43}$");
	private static final Pattern ID = Pattern.compile("^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$");
	private static final Pattern SHA = Pattern.compile("^[0-9a-f]{64}$");
	static final int LAPTOPS_MAX = 10;
	static final int NAME_MAX = 40;
	static final int TITLE_MAX = 80;
	static final int PARTS_MAX = 16;
	static final int SCENE_MAX = 200 * 1024;
	static final int CHUNK_MAX = 2 * 1024 * 1024;
	// One part, and the parts of one job together: the server's disk is shared with the app.
	static final long PART_MAX = 600L * 1024 * 1024;
	static final long JOB_MAX = 2048L * 1024 * 1024;
	static final long BAD_KEY_IP_LIMIT = 20;
	static final long KEY_HOUR_LIMIT = 6000;
	static final long WINDOW_SECONDS = 3600;
	private static final String SCENE = "scene.html";
	private static final String SOUND = "sound.wav";
	private static final String VIDEO = "video.mp4";
	private static final String JOINING = "joining.mp4";
	private static final String LIST = "parts.txt";
	static final long SOUND_MAX = 400L * 1024 * 1024;
	static final int JOIN_MINUTES = 20;
	static final int JOIN_TRIES = 3;

	static final String NOTE_NAME = "Give the laptop a name of 1 to 40 letters.";
	static final String NOTE_NAME_TAKEN = "You already have a laptop with this name.";
	static final String NOTE_TOO_MANY = "You can have at most 10 laptops. Cut one first.";
	static final String NOTE_CUT = "The key is cut. The laptop is refused from now on.";
	static final String NOTE_ALREADY_CUT = "This key was already cut.";
	static final String NOTE_REMOVED = "The laptop is removed for good.";
	static final String NOTE_GONE = "This laptop was already removed.";
	static final String NOTE_HANDED_BACK = " Its unfinished part goes to another laptop.";
	static final String NOTE_KEY_INVALID = "The key is not valid or was cut.";
	static final String NOTE_NOT_YOURS = "This laptop does not hold that part.";
	static final String NOTE_NO_JOB = "There is no open video.";
	static final String NOTE_JOB = "Send title, scene, parts (1 to 16), width (1920 or 3840) and blur (1 to 8).";
	static final String NOTE_RATE = "Pictures a second can be 2, 12, 24, 30 or 60.";
	static final List<Integer> RATES = List.of(2, 12, 24, 30, 60);
	static final String NOTE_CHUNK = "The piece could not be kept: wrong offset, size or data.";
	static final String NOTE_WHOLE = "The part did not arrive whole. Send it again.";
	static final String NOTE_FAILED = "The app could not do this just now. Try again in a while.";
	static final String NOTE_UNKNOWN = "There is no such call.";
	static final String NOTE_IDEA = "This planned video is not yours, or it is no longer waiting to be made.";
	static final String NOTE_NO_VIDEO = "The video is not joined yet.";
	static final String NOTE_JOINING = "The parts are being joined; the sound cannot change now.";
	static final String NOTE_JOIN_FAILED = "The parts could not be joined in the app. The maker laptop can join them.";
	static final String AI = "ai";
	static final String NOTE_AI_BUSY = "An AI video is being made. Stop it in the app first, or wait until it is joined.";
	static final String NOTE_AI_JOIN_FAILED = "The clips could not be joined. Make the shot again that a laptop sent broken, or press Join again.";
	static final String NOTE_NO_VOICE = "The voice could not be made, so this video has no sound: ";
	static final String NOTE_NOT_RENDER = "This laptop is not ticked to render videos.";
	static final String NOTE_NOTHING = "Nothing is waiting.";
	static final String NOTE_SHOT_GONE = "The shot's text is gone.";
	// A clip a laptop sends is small; the sizes an AI video is made in, for a wide and a tall video.
	static final int[] AI_WIDE = { 1280, 720 };
	static final int[] AI_TALL = { 720, 1280 };

	private static final SecureRandom RANDOM = new SecureRandom();
	private static final ObjectMapper JSON = new ObjectMapper();
	private static final TypeReference<LinkedHashMap<String, Object>> MAP = new TypeReference<>() {
	};

	private final IfWealthRenderDao dao;
	private final IfRequestContextService requestContextService;
	private final LoginRateLimiter rateLimiter;
	private final Path root;
	private final IfCharacterService characters;
	private final IfWealthCharacterDao characterDao;
	private final String ffmpeg;
	// Joining runs on its own thread, one video at a time, so no call waits for it.
	private final ExecutorService joiner = Executors.newSingleThreadExecutor(work -> {
		Thread thread = new Thread(work, "render-join");
		thread.setDaemon(true);
		return thread;
	});
	private final Set<String> joining = ConcurrentHashMap.newKeySet();
	private final Map<String, Integer> failed = new ConcurrentHashMap<>();
	// Runs the joining program in the job's folder; true when it ended well. Tests put their own here.
	Runner runner = RenderServiceImple::run;
	// The shots of AI videos and their voice; without them only cartoons are made.
	private IfWealthVideoShotDao shots;
	private VoiceClient voice;

	@Autowired(required = false)
	void setShots(IfWealthVideoShotDao shots, VoiceClient voice) {
		this.shots = shots;
		this.voice = voice;
	}

	interface Runner {
		boolean run(List<String> command, Path folder) throws IOException, InterruptedException;
	}

	public RenderServiceImple(IfWealthRenderDao dao, IfRequestContextService requestContextService, LoginRateLimiter rateLimiter, IfCharacterService characters, IfWealthCharacterDao characterDao,
			@Value("${WEALTH_RENDER_DIR:}") String dir, @Value("${WEALTH_FFMPEG:ffmpeg}") String ffmpeg) {
		this.ffmpeg = ffmpeg == null || ffmpeg.isBlank() ? "ffmpeg" : ffmpeg;
		this.characters = characters;
		this.characterDao = characterDao;
		this.dao = dao;
		this.requestContextService = requestContextService;
		this.rateLimiter = rateLimiter;
		this.root = Path.of(dir == null || dir.isBlank() ? System.getProperty("java.io.tmpdir") + "/wealth-render" : dir);
	}

	@Override
	public AiCallResultDto view() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		return read(RequestHeaderUtil.getUserId(), "");
	}

	@Override
	public AiCallResultDto create(AiKeyDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		if (request == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String userId = RequestHeaderUtil.getUserId();
		String name = request.getName() == null ? "" : request.getName().replaceAll("\\s+", " ").trim();
		if (name.isEmpty() || name.length() > NAME_MAX) {
			return read(userId, NOTE_NAME);
		}
		List<IfWealthRenderDao.Laptop> working = dao.findLaptops(userId).stream().filter(one -> one.revokedAt() == null).toList();
		if (working.stream().anyMatch(one -> name.equalsIgnoreCase(one.name()))) {
			return read(userId, NOTE_NAME_TAKEN);
		}
		if (working.size() >= LAPTOPS_MAX) {
			return read(userId, NOTE_TOO_MANY);
		}
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		String key = KEY_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		dao.insertLaptop(userId, name, SmsServiceImple.hashOf(key), key.substring(key.length() - 4));
		AiCallResultDto view = read(userId, "");
		// The one time the key leaves the server; only its hash was stored.
		view.getData().put("newKey", key);
		return view;
	}

	@Override
	public AiCallResultDto revoke(AiKeyDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		if (request == null || request.getId() == null || !ID.matcher(request.getId()).matches()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String userId = RequestHeaderUtil.getUserId();
		boolean cut = dao.revokeLaptop(userId, request.getId());
		int released = dao.releaseParts(userId, request.getId());
		characterDao.release(userId, request.getId());
		return read(userId, (cut ? NOTE_CUT : NOTE_ALREADY_CUT) + (released > 0 ? NOTE_HANDED_BACK : ""));
	}

	@Override
	public AiCallResultDto remove(AiKeyDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		if (request == null || request.getId() == null || !ID.matcher(request.getId()).matches()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String userId = RequestHeaderUtil.getUserId();
		// The key is cut first, so the laptop cannot take the part again before the row is gone.
		dao.revokeLaptop(userId, request.getId());
		int released = dao.releaseParts(userId, request.getId());
		characterDao.release(userId, request.getId());
		return read(userId, (dao.deleteLaptop(userId, request.getId()) ? NOTE_REMOVED : NOTE_GONE) + (released > 0 ? NOTE_HANDED_BACK : ""));
	}

	// What the screen shows: every laptop with its health and what it did, and the open video.
	private AiCallResultDto read(String userId, String note) {
		List<IfWealthRenderDao.Done> history = dao.findHistory(userId);
		List<Map<String, Object>> laptops = dao.findLaptops(userId).stream().map(one -> {
			Map<String, Object> map = new LinkedHashMap<>();
			map.put("id", one.id());
			map.put("name", one.name());
			map.put("hint", one.hint());
			map.put("createdAt", one.createdAt());
			map.put("lastUsedAt", one.lastUsedAt());
			map.put("revokedAt", one.revokedAt());
			map.put("cut", one.revokedAt() != null);
			map.put("online", one.online());
			map.put("health", health(one.health()));
			map.put("did", history.stream().filter(done -> one.id().equals(done.laptopId())).limit(10)
					.map(done -> Map.<String, Object>of("title", done.title(), "part", done.part(), "parts", done.parts(), "state", done.state(), "bytes", done.bytes(), "at", done.at())).toList());
			return map;
		}).toList();
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("laptops", laptops);
		data.put("job", job(userId, null));
		return result("view", "ok", note, data);
	}

	@Override
	public AiCallResultDto call(AiCallRequestDto request) {
		String call = request == null || request.getCall() == null ? "" : request.getCall().trim();
		String sentKey = request == null ? null : request.getKey();
		IfWealthRenderDao.Key key = sentKey != null && KEY.matcher(sentKey).matches() ? dao.findByHash(SmsServiceImple.hashOf(sentKey)) : null;
		if (key == null || key.cut() || !key.userActive()) {
			boolean allowed = rateLimiter.attempt("renderkeybad:" + (request == null ? "" : request.getIp()), BAD_KEY_IP_LIMIT, WINDOW_SECONDS);
			return result(call, allowed ? "key_invalid" : "too_many", allowed ? NOTE_KEY_INVALID : "Too many wrong keys from this address. Try again in an hour.", new LinkedHashMap<>());
		}
		if (!rateLimiter.attempt("renderkey:" + key.id(), KEY_HOUR_LIMIT, WINDOW_SECONDS)) {
			return result(call, "too_many", "This laptop made too many calls in the last hour.", new LinkedHashMap<>());
		}
		Map<String, Object> data = request.getData();
		try {
			dao.touch(key.id());
			if (call.startsWith("design-") || call.startsWith("character-")) {
				return characters.laptop(key.userId(), key.id(), call, data);
			}
			if (call.startsWith("shot-")) {
				return shot(key, call, data == null ? Map.of() : data);
			}
			switch (call) {
			case "health":
				return health(key, data);
			case "video-progress":
				return videoProgress(key, data);
			case "job-start":
				return start(key, data);
			case "job":
				return result(call, "ok", "", map("job", job(key.userId(), jobId(data))));
			case "claim":
				return claim(key, data);
			case "beat":
				return beat(key, data);
			case "chunk":
				return chunk(key, data);
			case "part-done":
				return partDone(key, data);
			case "fetch":
				return fetch(key, data);
			case "sound-chunk":
				return soundChunk(key, data);
			case "sound-done":
				return soundDone(key, data);
			case "fetch-video":
				return fetchVideo(key, data);
			case "job-done":
				close(key.userId(), "done");
				return result(call, "ok", "", new LinkedHashMap<>());
			default:
				return result(call, "unknown_call", NOTE_UNKNOWN, new LinkedHashMap<>());
			}
		} catch (IOException | RuntimeException e) {
			LOGGER.error("Render call failed: " + e.getClass().getSimpleName());
			return result(call, "refused", NOTE_FAILED, new LinkedHashMap<>());
		}
	}

	private AiCallResultDto health(IfWealthRenderDao.Key key, Map<String, Object> data) throws IOException {
		Map<String, Object> kept = new LinkedHashMap<>();
		for (String name : List.of("node", "chrome", "ffmpeg", "gpu", "freeGb", "os")) {
			Object value = data.get(name);
			if (value != null) {
				String text = String.valueOf(value);
				kept.put(name, text.length() > 120 ? text.substring(0, 120) : text);
			}
		}
		Object video = storedHealth(key).get("video");
		if (video != null) {
			kept.put("video", video);
		}
		dao.saveHealth(key.id(), JSON.writeValueAsString(kept));
		return result("health", "ok", "Hello " + key.name(), new LinkedHashMap<>());
	}

	// How far the video this laptop is making has come; kept beside its health, and an empty line takes it away.
	private AiCallResultDto videoProgress(IfWealthRenderDao.Key key, Map<String, Object> data) throws IOException {
		Map<String, Object> kept = new LinkedHashMap<>(storedHealth(key));
		String text = data != null && data.get("text") instanceof String s ? s.trim() : "";
		if (text.isEmpty()) {
			kept.remove("video");
		} else {
			kept.put("video", text.length() > 200 ? text.substring(0, 200) : text);
		}
		dao.saveHealth(key.id(), JSON.writeValueAsString(kept));
		return result("video-progress", "ok", "", new LinkedHashMap<>());
	}

	private Map<String, Object> storedHealth(IfWealthRenderDao.Key key) {
		return health(dao.findLaptops(key.userId()).stream().filter(one -> key.id().equals(one.id())).map(IfWealthRenderDao.Laptop::health).filter(Objects::nonNull).findFirst().orElse(null));
	}

	private AiCallResultDto start(IfWealthRenderDao.Key key, Map<String, Object> data) throws IOException {
		String title = String.valueOf(data.getOrDefault("title", "")).trim();
		String scene = String.valueOf(data.getOrDefault("scene", ""));
		int parts = number(data, "parts"), width = number(data, "width"), blur = number(data, "blur");
		if (title.isEmpty() || title.length() > TITLE_MAX || scene.isBlank() || scene.getBytes(StandardCharsets.UTF_8).length > SCENE_MAX || parts < 1 || parts > PARTS_MAX
				|| (width != 1920 && width != 3840) || blur < 1 || blur > 8) {
			return result("job-start", "refused", NOTE_JOB, new LinkedHashMap<>());
		}
		if (data.get("fps") != null && !(data.get("fps") instanceof Number rate && RATES.contains(rate.intValue()))) {
			return result("job-start", "refused", NOTE_RATE, new LinkedHashMap<>());
		}
		String ideaId = String.valueOf(data.getOrDefault("ideaId", "")).trim();
		if (!ideaId.isEmpty() && (!ID.matcher(ideaId).matches() || !dao.ownsIdea(key.userId(), ideaId))) {
			return result("job-start", "refused", NOTE_IDEA, new LinkedHashMap<>());
		}
		IfWealthRenderDao.Job open = dao.findOpenJob(key.userId());
		if (open != null && ai(open.id())) {
			return result("job-start", "refused", NOTE_AI_BUSY, new LinkedHashMap<>());
		}
		close(key.userId(), "cancelled");
		tidy(key.userId(), ideaId);
		String id = dao.insertJob(key.userId(), title, parts, width, blur, ideaId);
		// The rate the maker asks for wins over the planned video's own.
		if (data.get("fps") instanceof Number asked) {
			dao.saveJobFps(id, asked.intValue());
		}
		Files.createDirectories(root.resolve(id));
		Files.writeString(root.resolve(id).resolve(SCENE), scene, StandardCharsets.UTF_8);
		IfWealthRenderDao.Job made = dao.findJob(key.userId(), id);
		Map<String, Object> answer = map("jobId", id);
		answer.put("joinIn", made == null ? "maker" : made.joinIn());
		answer.put("fps", dao.jobFps(id));
		return result("job-start", "ok", "", answer);
	}

	private AiCallResultDto claim(IfWealthRenderDao.Key key, Map<String, Object> asked) throws IOException {
		if (characterDao.findJobs(key.userId()).stream().anyMatch(j -> j.laptopId().equals(key.id()) && !j.render())) {
			return result("claim", "ok", NOTE_NOT_RENDER, new LinkedHashMap<>());
		}
		int part = dao.claim(key.userId(), key.id(), asked != null && Boolean.TRUE.equals(asked.get("rates")));
		IfWealthRenderDao.Job job = part == 0 ? null : dao.findOpenJob(key.userId());
		if (job == null) {
			return result("claim", "ok", "Nothing is waiting.", new LinkedHashMap<>());
		}
		// A part taken again starts over, so an old half-sent file is dropped.
		Files.deleteIfExists(partFile(job.id(), part));
		Map<String, Object> data = map("jobId", job.id());
		data.put("part", part);
		data.put("parts", job.parts());
		data.put("width", job.width());
		data.put("blur", job.blur());
		data.put("fps", dao.jobFps(job.id()));
		data.put("title", job.title());
		data.put("scene", Files.readString(root.resolve(job.id()).resolve(SCENE), StandardCharsets.UTF_8));
		return result("claim", "ok", "", data);
	}

	// A laptop's side of an AI video: take a shot, say how far it is, or give it back as failed. The clip itself comes with chunk and part-done.
	private AiCallResultDto shot(IfWealthRenderDao.Key key, String call, Map<String, Object> data) throws IOException {
		if (shots == null || !List.of("shot-next", "shot-progress", "shot-fail").contains(call)) {
			return result(call, "unknown_call", NOTE_UNKNOWN, new LinkedHashMap<>());
		}
		if ("shot-next".equals(call)) {
			return shotNext(key);
		}
		String jobId = jobId(data);
		int part = number(data, "part");
		if (jobId == null || !dao.holds(jobId, part, key.id())) {
			return result(call, "refused", NOTE_NOT_YOURS, new LinkedHashMap<>());
		}
		String said = String.valueOf(data.getOrDefault("shot-fail".equals(call) ? "note" : "text", "")).replaceAll("\\s+", " ").trim();
		if ("shot-fail".equals(call)) {
			shots.fail(jobId, part, key.id(), said.length() > 300 ? said.substring(0, 300) : said);
			Files.deleteIfExists(partFile(jobId, part));
		} else {
			shots.progress(jobId, part, key.id(), said.length() > 200 ? said.substring(0, 200) : said);
		}
		return result(call, "ok", "", new LinkedHashMap<>());
	}

	private AiCallResultDto shotNext(IfWealthRenderDao.Key key) throws IOException {
		if (characterDao.findJobs(key.userId()).stream().anyMatch(j -> j.laptopId().equals(key.id()) && !j.render())) {
			return result("shot-next", "ok", NOTE_NOT_RENDER, new LinkedHashMap<>());
		}
		IfWealthVideoShotDao.Claimed taken = shots.claim(key.userId(), key.id());
		IfWealthRenderDao.Job job = taken == null ? null : dao.findJob(key.userId(), taken.jobId());
		IfWealthVideoShotDao.Idea idea = job == null || job.ideaId().isEmpty() ? null : shots.findIdea(key.userId(), job.ideaId());
		IfWealthVideoShotDao.Shot one = idea == null ? null : shots.findShots(idea.id()).stream().filter(each -> each.n() == taken.part()).findFirst().orElse(null);
		if (one == null) {
			if (taken != null) {
				shots.fail(taken.jobId(), taken.part(), key.id(), NOTE_SHOT_GONE);
			}
			return result("shot-next", "ok", NOTE_NOTHING, new LinkedHashMap<>());
		}
		// A shot taken again starts over, so an old half-sent clip is dropped.
		Files.deleteIfExists(partFile(job.id(), taken.part()));
		int[] size = "short".equals(idea.format()) ? AI_TALL : AI_WIDE;
		Map<String, Object> data = map("jobId", job.id());
		data.put("part", taken.part());
		data.put("parts", job.parts());
		data.put("title", job.title());
		data.put("fps", dao.jobFps(job.id()));
		data.put("seconds", one.seconds());
		data.put("width", size[0]);
		data.put("height", size[1]);
		data.put("action", one.action());
		data.put("say", one.say());
		data.put("form", one.form());
		data.put("quality", one.quality());
		data.put("characters", characters.aiBrief(key.userId(), one.who()));
		return result("shot-next", "ok", "", data);
	}

	private boolean ai(String jobId) {
		return shots != null && AI.equals(shots.jobKind(jobId));
	}

	private AiCallResultDto beat(IfWealthRenderDao.Key key, Map<String, Object> data) throws IOException {
		String jobId = jobId(data);
		int part = number(data, "part");
		if (jobId == null || !dao.holds(jobId, part, key.id())) {
			return result("beat", "refused", NOTE_NOT_YOURS, new LinkedHashMap<>());
		}
		Path file = partFile(jobId, part);
		dao.beat(jobId, part, key.id(), Files.exists(file) ? Files.size(file) : 0);
		return result("beat", "ok", "", new LinkedHashMap<>());
	}

	private AiCallResultDto chunk(IfWealthRenderDao.Key key, Map<String, Object> data) throws IOException {
		String jobId = jobId(data);
		int part = number(data, "part");
		if (jobId == null || !dao.holds(jobId, part, key.id())) {
			return result("chunk", "refused", NOTE_NOT_YOURS, new LinkedHashMap<>());
		}
		long offset = data.get("offset") instanceof Number n ? n.longValue() : -1;
		byte[] bytes;
		try {
			bytes = Base64.getDecoder().decode(String.valueOf(data.getOrDefault("bytes", "")));
		} catch (IllegalArgumentException e) {
			return result("chunk", "refused", NOTE_CHUNK, new LinkedHashMap<>());
		}
		Path file = partFile(jobId, part);
		long have = Files.exists(file) ? Files.size(file) : 0;
		if (bytes.length == 0 || bytes.length > CHUNK_MAX || offset < 0 || offset > have || offset + bytes.length > PART_MAX || used(jobId) - have + offset + bytes.length > JOB_MAX) {
			return result("chunk", "refused", NOTE_CHUNK, new LinkedHashMap<>());
		}
		// A piece sent twice lands on the same place.
		try (RandomAccessFile out = new RandomAccessFile(file.toFile(), "rw")) {
			out.setLength(offset);
			out.seek(offset);
			out.write(bytes);
		}
		dao.beat(jobId, part, key.id(), offset + bytes.length);
		return result("chunk", "ok", "", map("have", offset + bytes.length));
	}

	private AiCallResultDto partDone(IfWealthRenderDao.Key key, Map<String, Object> data) throws IOException {
		String jobId = jobId(data);
		int part = number(data, "part");
		String sha = String.valueOf(data.getOrDefault("sha256", ""));
		if (jobId == null || !dao.holds(jobId, part, key.id())) {
			return result("part-done", "refused", NOTE_NOT_YOURS, new LinkedHashMap<>());
		}
		Path file = partFile(jobId, part);
		if (!SHA.matcher(sha).matches() || !Files.exists(file) || !sha.equals(sha256(file))) {
			return result("part-done", "refused", NOTE_WHOLE, new LinkedHashMap<>());
		}
		dao.sent(jobId, part, key.id(), sha, Files.size(file));
		joinWhenReady(dao.findJob(key.userId(), jobId));
		return result("part-done", "ok", "", new LinkedHashMap<>());
	}

	private AiCallResultDto fetch(IfWealthRenderDao.Key key, Map<String, Object> data) throws IOException {
		IfWealthRenderDao.Job job = dao.findOpenJob(key.userId());
		int part = number(data, "part");
		long offset = data.get("offset") instanceof Number n ? n.longValue() : -1;
		if (job == null || !job.id().equals(jobId(data))) {
			return result("fetch", "refused", NOTE_NO_JOB, new LinkedHashMap<>());
		}
		boolean sent = dao.findParts(job.id()).stream().anyMatch(one -> one.part() == part && "sent".equals(one.state()));
		Path file = partFile(job.id(), part);
		if (!sent || !Files.exists(file) || offset < 0 || offset >= Files.size(file)) {
			return result("fetch", "refused", NOTE_CHUNK, new LinkedHashMap<>());
		}
		byte[] bytes = new byte[CHUNK_MAX];
		int read;
		try (RandomAccessFile in = new RandomAccessFile(file.toFile(), "r")) {
			in.seek(offset);
			read = in.read(bytes);
		}
		Map<String, Object> answer = map("bytes", Base64.getEncoder().encodeToString(Arrays.copyOf(bytes, Math.max(0, read))));
		answer.put("size", Files.size(file));
		return result("fetch", "ok", "", answer);
	}

	// The sound of a video that is joined in the app, sent in pieces by a laptop of the same user.
	private AiCallResultDto soundChunk(IfWealthRenderDao.Key key, Map<String, Object> data) throws IOException {
		String jobId = jobId(data);
		IfWealthRenderDao.Job job = jobId == null ? null : dao.findJob(key.userId(), jobId);
		if (job == null || !"open".equals(job.status())) {
			return result("sound-chunk", "refused", NOTE_NO_JOB, new LinkedHashMap<>());
		}
		if (joining.contains(jobId)) {
			return result("sound-chunk", "refused", NOTE_JOINING, new LinkedHashMap<>());
		}
		long offset = data.get("offset") instanceof Number n ? n.longValue() : -1;
		byte[] bytes;
		try {
			bytes = Base64.getDecoder().decode(String.valueOf(data.getOrDefault("bytes", "")));
		} catch (IllegalArgumentException e) {
			return result("sound-chunk", "refused", NOTE_CHUNK, new LinkedHashMap<>());
		}
		Path file = root.resolve(jobId).resolve(SOUND);
		long have = Files.exists(file) ? Files.size(file) : 0;
		if (bytes.length == 0 || bytes.length > CHUNK_MAX || offset < 0 || offset > have || offset + bytes.length > SOUND_MAX || used(jobId) - have + offset + bytes.length > JOB_MAX) {
			return result("sound-chunk", "refused", NOTE_CHUNK, new LinkedHashMap<>());
		}
		Files.createDirectories(root.resolve(jobId));
		try (RandomAccessFile out = new RandomAccessFile(file.toFile(), "rw")) {
			out.setLength(offset);
			out.seek(offset);
			out.write(bytes);
		}
		return result("sound-chunk", "ok", "", map("have", offset + bytes.length));
	}

	private AiCallResultDto soundDone(IfWealthRenderDao.Key key, Map<String, Object> data) throws IOException {
		String jobId = jobId(data);
		String sha = String.valueOf(data.getOrDefault("sha256", ""));
		IfWealthRenderDao.Job job = jobId == null ? null : dao.findJob(key.userId(), jobId);
		if (job == null || !"open".equals(job.status())) {
			return result("sound-done", "refused", NOTE_NO_JOB, new LinkedHashMap<>());
		}
		Path file = root.resolve(jobId).resolve(SOUND);
		if (!SHA.matcher(sha).matches() || !Files.exists(file) || !sha.equals(sha256(file))) {
			return result("sound-done", "refused", NOTE_WHOLE, new LinkedHashMap<>());
		}
		dao.saveSound(jobId, Files.size(file));
		joinWhenReady(dao.findJob(key.userId(), jobId));
		return result("sound-done", "ok", "", new LinkedHashMap<>());
	}

	private AiCallResultDto fetchVideo(IfWealthRenderDao.Key key, Map<String, Object> data) throws IOException {
		Map<String, Object> piece = videoPiece(key.userId(), String.valueOf(data.getOrDefault("jobId", "")), data.get("offset") instanceof Number n ? n.longValue() : -1);
		return piece == null ? result("fetch-video", "refused", NOTE_NO_VIDEO, new LinkedHashMap<>()) : result("fetch-video", "ok", "", piece);
	}

	@Override
	public Map<String, Object> videoPiece(String userId, String jobId, long offset) throws IOException {
		Path file = videoFile(userId, jobId);
		return file == null ? null : piece(file, offset);
	}

	@Override
	public Path videoFile(String userId, String jobId) {
		IfWealthRenderDao.Job job = jobId != null && ID.matcher(jobId).matches() ? dao.findJob(userId, jobId) : null;
		Path file = job == null ? null : root.resolve(job.id()).resolve(VIDEO);
		return job == null || !"joined".equals(job.status()) || !Files.exists(file) ? null : file;
	}

	@Override
	public Map<String, Object> clipPiece(String userId, String jobId, int part, long offset) throws IOException {
		IfWealthRenderDao.Job job = jobId != null && ID.matcher(jobId).matches() ? dao.findJob(userId, jobId) : null;
		if (job == null || !List.of("open", "joined").contains(job.status()) || !ai(job.id())
				|| dao.findParts(job.id()).stream().noneMatch(one -> one.part() == part && "sent".equals(one.state()))) {
			return null;
		}
		return piece(root.resolve(job.id()).resolve("part-" + part + ".mp4"), offset);
	}

	@Override
	public void dropFiles(String jobId) throws IOException {
		if (jobId != null && ID.matcher(jobId).matches()) {
			wipe(root.resolve(jobId), "");
		}
	}

	@Override
	public void dropClip(String jobId, int part) throws IOException {
		if (jobId != null && ID.matcher(jobId).matches() && part >= 1) {
			Files.deleteIfExists(root.resolve(jobId).resolve("part-" + part + ".mp4"));
			Files.deleteIfExists(root.resolve(jobId).resolve(VIDEO));
			failed.remove(jobId);
		}
	}

	@Override
	public void joinIfReady(String userId, String jobId) {
		if (jobId != null && ID.matcher(jobId).matches()) {
			failed.remove(jobId);
			joinWhenReady(dao.findJob(userId, jobId));
		}
	}

	// Up to 2 MB of a file from this place on, as base64, and the file's size; null when the place is outside it.
	private static Map<String, Object> piece(Path file, long offset) throws IOException {
		if (!Files.exists(file) || offset < 0 || offset >= Files.size(file)) {
			return null;
		}
		byte[] bytes = new byte[CHUNK_MAX];
		int read;
		try (RandomAccessFile in = new RandomAccessFile(file.toFile(), "r")) {
			in.seek(offset);
			read = in.read(bytes);
		}
		Map<String, Object> answer = map("bytes", Base64.getEncoder().encodeToString(Arrays.copyOf(bytes, Math.max(0, read))));
		answer.put("size", Files.size(file));
		return answer;
	}

	// Joins on its own thread once the video is to be joined in the app and every part and the sound are here. An AI video is always joined here, and needs no sound.
	private void joinWhenReady(IfWealthRenderDao.Job job) {
		if (job == null || !"open".equals(job.status()) || (!ai(job.id()) && (!"app".equals(job.joinIn()) || job.soundBytes() <= 0)) || failed.getOrDefault(job.id(), 0) >= JOIN_TRIES
				|| !dao.findParts(job.id()).stream().allMatch(one -> "sent".equals(one.state())) || !joining.add(job.id())) {
			return;
		}
		joiner.execute(() -> {
			try {
				if (!join(job)) {
					joinFailed(job.id());
				}
			} catch (IOException | RuntimeException e) {
				LOGGER.error("Render join failed: " + e.getClass().getSimpleName());
				joinFailed(job.id());
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			} finally {
				joining.remove(job.id());
			}
		});
	}

	// After the last try the job says so, and the maker laptop joins the parts itself.
	private void joinFailed(String jobId) {
		if (failed.merge(jobId, 1, Integer::sum) >= JOIN_TRIES) {
			dao.saveJoinNote(jobId, ai(jobId) ? NOTE_AI_JOIN_FAILED : NOTE_JOIN_FAILED);
		}
	}

	// Puts the parts in a row and adds the sound, without filming the picture again; the parts and the sound go when the video is kept.
	private boolean join(IfWealthRenderDao.Job job) throws IOException, InterruptedException {
		Path folder = root.resolve(job.id());
		StringBuilder list = new StringBuilder();
		for (int part = 1; part <= job.parts(); part++) {
			list.append("file 'part-").append(part).append(".mp4'\n");
		}
		Files.writeString(folder.resolve(LIST), list, StandardCharsets.UTF_8);
		Files.deleteIfExists(folder.resolve(JOINING));
		boolean ai = ai(job.id());
		String voiceNote = ai ? speak(job.id(), folder) : "";
		// An AI video without a voice is joined silent.
		boolean good = runner.run(!ai || Files.exists(folder.resolve(SOUND))
				? List.of(ffmpeg, "-y", "-loglevel", "error", "-protocol_whitelist", "file", "-f", "concat", "-i", LIST, "-i", SOUND, "-c:v", "copy", "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart",
						JOINING)
				: List.of(ffmpeg, "-y", "-loglevel", "error", "-protocol_whitelist", "file", "-f", "concat", "-i", LIST, "-c:v", "copy", "-an", "-movflags", "+faststart", JOINING), folder);
		Path made = folder.resolve(JOINING);
		if (!good || !Files.exists(made) || Files.size(made) == 0) {
			Files.deleteIfExists(made);
			return false;
		}
		long size = Files.size(made);
		Files.move(made, folder.resolve(VIDEO), StandardCopyOption.REPLACE_EXISTING);
		if (!dao.saveJoined(job.id(), size)) {
			// The video was replaced while it was being joined.
			wipe(folder, "");
			return true;
		}
		if (ai) {
			// The clips stay, so one shot can be made again without the others.
			Files.deleteIfExists(folder.resolve(LIST));
			Files.deleteIfExists(folder.resolve(SOUND));
			if (!voiceNote.isEmpty()) {
				dao.saveJoinNote(job.id(), voiceNote);
			}
			return true;
		}
		wipe(folder, VIDEO);
		return true;
	}

	// Writes the voice of an AI video as its sound file; the answer is empty, or why the video stays silent.
	private String speak(String jobId, Path folder) throws IOException {
		Files.deleteIfExists(folder.resolve(SOUND));
		List<IfWealthVideoShotDao.Line> all = shots.findLines(jobId);
		List<IfWealthVideoShotDao.Line> said = all.stream().filter(one -> one.voice() && !one.say().isBlank()).toList();
		if (said.isEmpty() || voice == null) {
			return "";
		}
		try {
			List<String> lines = said.stream().map(IfWealthVideoShotDao.Line::say).toList();
			VoiceClient.Spoken spoken = voice.speak(lines, said.get(0).language());
			List<Integer> starts = said.stream().map(one -> all.stream().filter(each -> each.n() < one.n()).mapToInt(IfWealthVideoShotDao.Line::seconds).sum()).toList();
			Files.write(folder.resolve(SOUND), VoiceClient.track(spoken, VoiceClient.split(spoken.samples(), spoken.rate(), lines), starts, all.stream().mapToInt(IfWealthVideoShotDao.Line::seconds).sum()));
			return "";
		} catch (VoiceClient.VoiceException e) {
			String note = NOTE_NO_VOICE + e.getMessage();
			return note.length() > 200 ? note.substring(0, 200) : note;
		}
	}

	private static boolean run(List<String> command, Path folder) throws IOException, InterruptedException {
		Process process = new ProcessBuilder(command).directory(folder.toFile()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
		if (!process.waitFor(JOIN_MINUTES, TimeUnit.MINUTES)) {
			process.destroyForcibly();
			return false;
		}
		return process.exitValue() == 0;
	}

	// The open job, or the job named; a job joined in the app says so, and asking starts a join that is due.
	private Map<String, Object> job(String userId, String jobId) {
		IfWealthRenderDao.Job job = jobId == null ? dao.findOpenJob(userId) : dao.findJob(userId, jobId);
		if (job == null) {
			return null;
		}
		joinWhenReady(job);
		Map<String, Object> data = map("id", job.id());
		data.put("title", job.title());
		data.put("parts", job.parts());
		data.put("width", job.width());
		data.put("blur", job.blur());
		data.put("fps", dao.jobFps(job.id()));
		data.put("status", job.status());
		data.put("joinIn", job.joinIn());
		data.put("sound", job.soundBytes() > 0);
		data.put("videoBytes", job.videoBytes());
		data.put("joinNote", job.joinNote());
		data.put("list", dao.findParts(job.id()).stream()
				.map(one -> Map.<String, Object>of("part", one.part(), "laptop", one.laptop(), "state", one.state(), "bytes", one.bytes(), "sha256", one.sha256())).toList());
		return data;
	}

	// Closes the open job and removes its files.
	private void close(String userId, String status) throws IOException {
		for (String id : dao.closeOpenJobs(userId, status)) {
			wipe(root.resolve(id), "");
		}
	}

	@Override
	public void tidy(String userId, String ideaId) throws IOException {
		for (String id : dao.closeJoined(userId, ideaId == null ? "" : ideaId)) {
			wipe(root.resolve(id), "");
		}
	}

	// Removes a job's files but the one named; the folder goes too when nothing is kept.
	private static void wipe(Path folder, String keep) throws IOException {
		if (!Files.isDirectory(folder)) {
			return;
		}
		try (Stream<Path> files = Files.list(folder)) {
			for (Path file : files.toList()) {
				if (!file.getFileName().toString().equals(keep)) {
					Files.deleteIfExists(file);
				}
			}
		}
		if (keep.isEmpty()) {
			Files.deleteIfExists(folder);
		}
	}

	private long used(String jobId) throws IOException {
		Path folder = root.resolve(jobId);
		if (!Files.isDirectory(folder)) {
			return 0;
		}
		try (Stream<Path> files = Files.list(folder)) {
			long total = 0;
			for (Path file : files.toList()) {
				total += Files.size(file);
			}
			return total;
		}
	}

	private Path partFile(String jobId, int part) throws IOException {
		Files.createDirectories(root.resolve(jobId));
		return root.resolve(jobId).resolve("part-" + part + ".mp4");
	}

	private static String sha256(Path file) throws IOException {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			try (InputStream in = new DigestInputStream(Files.newInputStream(file), digest)) {
				in.transferTo(java.io.OutputStream.nullOutputStream());
			}
			return HexFormat.of().formatHex(digest.digest());
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	private static String jobId(Map<String, Object> data) {
		String id = String.valueOf(data.getOrDefault("jobId", ""));
		return ID.matcher(id).matches() ? id : null;
	}

	private static int number(Map<String, Object> data, String name) {
		return data.get(name) instanceof Number n ? n.intValue() : 0;
	}

	private static Map<String, Object> health(String json) {
		try {
			return json == null || json.isBlank() ? Map.of() : JSON.readValue(json, MAP);
		} catch (IOException e) {
			return Map.of();
		}
	}

	private static Map<String, Object> map(String name, Object value) {
		Map<String, Object> data = new LinkedHashMap<>();
		data.put(name, value);
		return data;
	}

	private static AiCallResultDto result(String call, String code, String note, Map<String, Object> data) {
		AiCallResultDto result = new AiCallResultDto();
		result.setCall(call);
		result.setOk("ok".equals(code));
		result.setCode(code);
		result.setNote(note);
		result.setData(data);
		return result;
	}
}
