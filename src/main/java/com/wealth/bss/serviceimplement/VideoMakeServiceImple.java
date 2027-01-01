package com.wealth.bss.serviceimplement;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthRenderDao;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao.Cast;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao.Channel;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao.Share;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao.Video;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfRenderCloudService;
import com.wealth.bss.serviceinterface.IfRenderService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.bss.serviceinterface.IfVideoMakeService;
import com.wealth.bss.serviceinterface.IfVideoPublishService;
import com.wealth.bss.serviceinterface.IfVideoShotService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class VideoMakeServiceImple implements IfVideoMakeService {

	private static final KarthiLogger LOGGER = new KarthiLogger(VideoMakeServiceImple.class);
	private static final Pattern ID = Pattern.compile("^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$");
	private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");
	private static final ObjectMapper JSON = new ObjectMapper();
	static final String CARTOON = "cartoon";
	static final String AI_VIDEO = "ai_video";
	static final String EXPLAINER = "explainer";
	static final String JOIN_APP = "app";
	static final String JOIN_MAKER = "maker";
	static final int DEVICES_MAX = 10;
	static final int CAST_MAX = 12;
	static final int DAYS_AHEAD = 366;
	// Pictures a second: both ways of making allow the same rates; only the usual one differs.
	static final List<Integer> RATES_CARTOON = List.of(2, 12, 24, 30, 60);
	static final List<Integer> RATES_AI = List.of(2, 12, 24, 30, 60);
	static final int RATE_CARTOON = 60;
	static final int RATE_AI = 24;
	// A video's wanted total length in seconds: the shortest, and the longest for each way of making.
	static final int LENGTH_MIN = 10;
	static final int LENGTH_CARTOON = 3600;
	static final int LENGTH_AI = 600;
	// A larger video is not played or saved from the screen: it would fill a phone's memory.
	static final long WATCH_MAX = 200L * 1024 * 1024;

	static final String NOTE_SAVED = "Saved.";
	static final String NOTE_WHICH = "Say which planned video.";
	static final String NOTE_GONE = "This video is no longer planned. Nothing was changed.";
	static final String NOTE_WAY = "This channel does not make videos that way. Switch it on for the channel first.";
	static final String NOTE_DEVICE = "One of the devices is not among your render laptops or Kaggle accounts. Nothing was changed.";
	static final String NOTE_DEVICES = "Tick at most 10 devices.";
	static final String NOTE_TIME = "The start time is not a usable day and time.";
	static final String NOTE_JOIN = "Join the parts in the app or on the maker laptop.";
	static final String NOTE_RATE = "That number of pictures a second cannot be used for this way of making the video. Nothing was changed.";
	static final String NOTE_LENGTH = "A video can be from 10 seconds to 60 minutes long, and an AI video to 10 minutes. Nothing was changed.";
	static final String NOTE_CAST = "One of the characters is not used on this channel. Nothing was changed.";
	static final String NOTE_CAST_MAX = "Tick at most 12 characters.";
	static final String NOTE_CHANNEL = "This channel was not found.";
	static final String NOTE_AI_ON = "AI video is on for this channel.";
	static final String NOTE_AI_OFF = "AI video is off for this channel.";
	static final String NOTE_NO_VIDEO = "There is no joined video to show.";
	static final String NOTE_LARGE = "This video is too large to watch here. The maker laptop has it.";
	static final String NOTE_UNKNOWN = "There is no such call.";

	// A laptop or an online graphics account a planned video can be ticked for. starts: the app starts it when parts wait. card: the graphics card a laptop reported.
	record Device(String id, String name, boolean online, boolean cloud, boolean starts, String card) {
	}

	private final IfWealthVideoMakeDao dao;
	private final IfWealthRenderDao renderDao;
	private final IfRenderService renderService;
	private final IfRenderCloudService cloudService;
	private final IfRequestContextService requestContextService;
	private final Clock clock;
	// The shots of AI videos and the upload from the app; without them the list shows cartoons as before.
	private IfVideoShotService shots;
	private IfVideoPublishService publish;

	@Autowired(required = false)
	void setShots(IfVideoShotService shots) {
		this.shots = shots;
	}

	@Autowired(required = false)
	void setPublish(IfVideoPublishService publish) {
		this.publish = publish;
	}

	@Autowired
	public VideoMakeServiceImple(IfWealthVideoMakeDao dao, IfWealthRenderDao renderDao, IfRenderService renderService, IfRenderCloudService cloudService, IfRequestContextService requestContextService) {
		this(dao, renderDao, renderService, cloudService, requestContextService, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)));
	}

	VideoMakeServiceImple(IfWealthVideoMakeDao dao, IfWealthRenderDao renderDao, IfRenderService renderService, IfRenderCloudService cloudService, IfRequestContextService requestContextService,
			Clock clock) {
		this.dao = dao;
		this.renderDao = renderDao;
		this.renderService = renderService;
		this.cloudService = cloudService;
		this.requestContextService = requestContextService;
		this.clock = clock;
	}

	@Override
	public AiCallResultDto owner(AiCallRequestDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		if (request == null || request.getCall() == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String userId = RequestHeaderUtil.getUserId();
		Map<String, Object> data = request.getData() == null ? Map.of() : request.getData();
		if (shots != null && shots.handles(request.getCall())) {
			return shots.owner(userId, request.getCall(), data);
		}
		if (publish != null && publish.handles(request.getCall())) {
			return publish.owner(userId, request.getCall(), data);
		}
		switch (request.getCall()) {
		case "make-view":
			return view(userId, true, "");
		case "make-channel":
			return channel(userId, data);
		case "make-save":
			return save(userId, data);
		case "make-video":
			return video(userId, data);
		default:
			return result(false, NOTE_UNKNOWN, new LinkedHashMap<>());
		}
	}

	private AiCallResultDto channel(String userId, Map<String, Object> data) {
		String id = text(data, "channelId");
		boolean on = Boolean.TRUE.equals(data.get("aiVideo"));
		if (!ID.matcher(id).matches() || !dao.saveAiVideo(userId, id, on)) {
			return view(userId, false, NOTE_CHANNEL);
		}
		return view(userId, true, on ? NOTE_AI_ON : NOTE_AI_OFF);
	}

	// Everything is checked before anything is written. fps, the length and characters change only when they are sent, so an older screen leaves them alone.
	private AiCallResultDto save(String userId, Map<String, Object> data) {
		String ideaId = text(data, "ideaId");
		if (!ID.matcher(ideaId).matches()) {
			return view(userId, false, NOTE_WHICH);
		}
		Video video = dao.findVideo(userId, ideaId);
		Channel channel = video == null ? null : dao.findChannels(userId).stream().filter(one -> one.id().equals(video.channelId())).findFirst().orElse(null);
		if (channel == null) {
			return view(userId, false, NOTE_GONE);
		}
		String makeAs = text(data, "makeAs");
		if (!makeAs.isEmpty() && !ways(channel).contains(makeAs)) {
			return view(userId, false, NOTE_WAY);
		}
		List<Device> devices = devices(userId);
		List<Device> ticked = new ArrayList<>();
		if (data.get("filmOn") instanceof List<?> list) {
			for (Object one : list) {
				String id = String.valueOf(one).toLowerCase();
				Device device = devices.stream().filter(each -> each.id().equals(id)).findFirst().orElse(null);
				if (device == null) {
					return view(userId, false, NOTE_DEVICE);
				}
				if (!ticked.contains(device)) {
					ticked.add(device);
				}
			}
		}
		if (ticked.size() > DEVICES_MAX) {
			return view(userId, false, NOTE_DEVICES);
		}
		String filmAt = text(data, "filmAt");
		if (!filmAt.isEmpty() && !usable(filmAt)) {
			return view(userId, false, NOTE_TIME);
		}
		String joinIn = text(data, "joinIn");
		if (!JOIN_APP.equals(joinIn) && !JOIN_MAKER.equals(joinIn)) {
			return view(userId, false, NOTE_JOIN);
		}
		// 0 = the usual rate of the way the video is made.
		boolean rateSent = data.get("fps") instanceof Number;
		int fps = rateSent ? ((Number) data.get("fps")).intValue() : 0;
		if (fps != 0 && !rates(way(channel, makeAs)).contains(fps)) {
			return view(userId, false, NOTE_RATE);
		}
		// 0 = as long as the story needs.
		boolean lengthSent = data.get("lengthSeconds") instanceof Number;
		int length = lengthSent ? ((Number) data.get("lengthSeconds")).intValue() : 0;
		if (length != 0 && (length < LENGTH_MIN || length > longest(way(channel, makeAs)))) {
			return view(userId, false, NOTE_LENGTH);
		}
		List<String> cast = null;
		if (data.get("characters") instanceof List<?> list) {
			Set<String> known = new LinkedHashSet<>();
			dao.findCast(userId).stream().filter(one -> one.channelId().equals(channel.id())).forEach(one -> known.add(one.id()));
			Set<String> chosen = new LinkedHashSet<>();
			for (Object one : list) {
				String id = String.valueOf(one).toLowerCase();
				if (!known.contains(id)) {
					return view(userId, false, NOTE_CAST);
				}
				chosen.add(id);
			}
			if (chosen.size() > CAST_MAX) {
				return view(userId, false, NOTE_CAST_MAX);
			}
			cast = List.copyOf(chosen);
		}
		// An online graphics account gets its laptop row when it is first ticked.
		List<String> filmOn = new ArrayList<>();
		for (Device device : ticked) {
			String id = device.cloud() ? cloudService.deviceFor(userId, device.id()) : device.id();
			if (id == null) {
				return view(userId, false, NOTE_DEVICE);
			}
			filmOn.add(id);
		}
		boolean saved = dao.saveChoices(userId, ideaId, makeAs, filmOn, filmAt.isEmpty() ? null : filmAt, joinIn, Boolean.TRUE.equals(data.get("aiMark")));
		if (saved && rateSent) {
			dao.saveFps(userId, ideaId, fps);
		}
		if (saved && lengthSent) {
			dao.saveLength(userId, ideaId, length);
		}
		if (saved && Boolean.TRUE.equals(data.get("charactersByName"))) {
			dao.saveCast(userId, ideaId, List.of(), false);
		} else if (saved && cast != null) {
			dao.saveCast(userId, ideaId, cast, true);
		}
		return view(userId, saved, saved ? NOTE_SAVED : NOTE_GONE);
	}

	// A piece of a video joined in the app, for the owner to watch or save.
	private AiCallResultDto video(String userId, Map<String, Object> data) {
		long offset = data.get("offset") instanceof Number n ? n.longValue() : -1;
		try {
			Map<String, Object> piece = renderService.videoPiece(userId, text(data, "jobId"), offset);
			if (piece == null || !piece.containsKey("bytes")) {
				return result(false, NOTE_NO_VIDEO, new LinkedHashMap<>());
			}
			if (piece.get("size") instanceof Number size && size.longValue() > WATCH_MAX) {
				return result(false, NOTE_LARGE, new LinkedHashMap<>());
			}
			return result(true, "", piece);
		} catch (IOException e) {
			LOGGER.error("Joined video read failed: " + e.getClass().getSimpleName());
			return result(false, NOTE_NO_VIDEO, new LinkedHashMap<>());
		}
	}

	private AiCallResultDto view(String userId, boolean ok, String note) {
		try {
			renderService.tidy(userId, "");
		} catch (IOException | RuntimeException e) {
			LOGGER.error("Joined video tidy failed: " + e.getClass().getSimpleName());
		}
		List<Channel> channels = dao.findChannels(userId);
		List<Device> devices = devices(userId);
		List<Cast> cast = dao.findCast(userId);
		List<Map<String, Object>> videos = new ArrayList<>();
		Map<String, IfWealthVideoShotDao.Brief> briefs = shots == null ? Map.of() : shots.briefs(userId);
		for (Video video : dao.findVideos(userId)) {
			Channel channel = channels.stream().filter(one -> one.id().equals(video.channelId())).findFirst().orElse(null);
			if (channel != null) {
				Map<String, Object> map = map(video, channel, devices, cast);
				ai(map, video, briefs.get(video.id()));
				videos.add(map);
			}
		}
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("channels", channels.stream().map(one -> {
			Map<String, Object> map = new LinkedHashMap<>();
			map.put("id", one.id());
			map.put("title", one.title());
			map.put("cartoon", one.cartoon());
			map.put("aiVideo", one.aiVideo());
			return map;
		}).toList());
		data.put("devices", devices.stream().map(one -> {
			Map<String, Object> map = new LinkedHashMap<>();
			map.put("id", one.id());
			map.put("name", one.name());
			map.put("online", one.online());
			map.put("cloud", one.cloud());
			map.put("starts", one.starts());
			map.put("card", one.card());
			return map;
		}).toList());
		data.put("videos", videos);
		data.put("watchMax", WATCH_MAX);
		Map<String, Object> rates = new LinkedHashMap<>();
		rates.put(CARTOON, RATES_CARTOON);
		rates.put(AI_VIDEO, RATES_AI);
		data.put("rates", rates);
		Map<String, Object> usual = new LinkedHashMap<>();
		usual.put(CARTOON, RATE_CARTOON);
		usual.put(AI_VIDEO, RATE_AI);
		data.put("ratesUsual", usual);
		Map<String, Object> longest = new LinkedHashMap<>();
		longest.put(CARTOON, LENGTH_CARTOON);
		longest.put(AI_VIDEO, LENGTH_AI);
		data.put("lengthMin", LENGTH_MIN);
		data.put("lengthMax", longest);
		return result(ok, note, data);
	}

	private Map<String, Object> map(Video video, Channel channel, List<Device> devices, List<Cast> cast) {
		String way = way(channel, video.makeAs());
		List<Device> chosen = devices.stream().filter(one -> video.filmOn().contains(one.id())).toList();
		// An online graphics account that the app can start is not "off".
		boolean off = !video.filmOn().isEmpty() && chosen.stream().noneMatch(one -> one.online() || one.starts());
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", video.id());
		map.put("channelId", video.channelId());
		map.put("channel", channel.title());
		map.put("title", video.title());
		map.put("format", video.format());
		map.put("plannedOn", video.plannedOn());
		map.put("ways", ways(channel));
		map.put("makeAs", way);
		map.put("filmOn", chosen.stream().map(Device::id).toList());
		// Ticked devices that were cut or removed since; the video waits until the owner picks again.
		map.put("devicesGone", video.filmOn().size() - chosen.size());
		map.put("deviceOff", off);
		map.put("filmAt", video.filmAt());
		map.put("joinIn", video.joinIn());
		map.put("aiMark", video.aiMark() || AI_VIDEO.equals(way));
		map.put("aiMarkFixed", AI_VIDEO.equals(way));
		map.put("fps", rate(way, video.fps()));
		map.put("lengthSeconds", length(way, video.lengthSeconds()));
		map.put("characters", people(video, cast));
		map.put("charactersBy", video.charactersSet() ? "you" : "name");
		boolean job = !video.jobId().isEmpty();
		List<Share> shares = job && "open".equals(video.jobStatus()) ? dao.findShares(video.jobId()) : List.of();
		int sent = shares.stream().filter(one -> "sent".equals(one.state())).mapToInt(Share::parts).sum();
		int filming = shares.stream().filter(one -> "rendering".equals(one.state())).mapToInt(Share::parts).sum();
		map.put("state", state(video, sent, off));
		if (job) {
			Map<String, Object> made = new LinkedHashMap<>();
			made.put("id", video.jobId());
			made.put("parts", video.parts());
			made.put("sent", "joined".equals(video.jobStatus()) ? video.parts() : sent);
			made.put("filming", filming);
			made.put("shares", shares.stream().filter(one -> !one.laptop().isEmpty()).map(one -> Map.<String, Object>of("laptop", one.laptop(), "state", one.state(), "parts", one.parts())).toList());
			made.put("videoBytes", video.videoBytes());
			made.put("joinedAt", video.joinedAt());
			made.put("canWatch", "joined".equals(video.jobStatus()) && video.videoBytes() > 0 && video.videoBytes() <= WATCH_MAX);
			map.put("job", made);
		}
		return map;
	}

	// What an AI video and an upload from the app add to a video of the list: its shots, its job's kind and failed shots, and how the upload stands.
	private void ai(Map<String, Object> map, Video video, IfWealthVideoShotDao.Brief brief) {
		if (brief == null) {
			return;
		}
		map.put("shots", brief.shots());
		map.put("shotSeconds", brief.seconds());
		map.put("voice", brief.voice());
		if (map.get("job") instanceof Map<?, ?> made) {
			@SuppressWarnings("unchecked")
			Map<String, Object> job = (Map<String, Object>) made;
			job.put("kind", brief.kind());
			job.put("failed", brief.failed());
			job.put("note", video.joinNote());
		}
		if ("ai".equals(brief.kind())) {
			map.put("state", aiState(String.valueOf(map.get("state")), video.joinNote(), brief.failed(), map.get("job") instanceof Map<?, ?> job && Integer.valueOf(0).equals(job.get("filming"))));
		}
		Map<String, Object> upload = new LinkedHashMap<>();
		upload.put("state", video.uploadState());
		upload.put("by", brief.uploadBy());
		upload.put("note", brief.uploadNote());
		upload.put("sending", publish != null && publish.sending(video.id()));
		map.put("upload", upload);
	}

	// An AI video needs no sound and is always joined in the app; shots that failed three times wait for the owner.
	static String aiState(String state, String joinNote, int failed, boolean idle) {
		if ("sound".equals(state) || "collecting".equals(state)) {
			return joinNote.isEmpty() ? "joining" : "join_failed";
		}
		return failed > 0 && idle && List.of("filming", "device_off").contains(state) ? "shot_failed" : state;
	}

	// The channel's characters for one planned video. on: ticked by the owner, else the name stands in the title or the story.
	// built: there is a 3D model a cartoon can use. aiRefs: reference images that guide an AI video.
	static List<Map<String, Object>> people(Video video, List<Cast> cast) {
		List<Map<String, Object>> people = new ArrayList<>();
		for (Cast one : cast) {
			if (!one.channelId().equals(video.channelId())) {
				continue;
			}
			int inTitle = count(one.name(), video.title()), inStory = count(one.name(), video.story());
			Map<String, Object> map = new LinkedHashMap<>();
			map.put("id", one.id());
			map.put("name", one.name());
			map.put("on", video.charactersSet() ? video.characters().contains(one.id()) : inTitle + inStory > 0);
			map.put("inTitle", inTitle > 0);
			map.put("inStory", inStory);
			map.put("built", one.built());
			map.put("aiRefs", one.aiRefs());
			people.add(map);
		}
		return people;
	}

	// How often a name stands in a text as a whole word, whatever the capitals.
	static int count(String name, String text) {
		if (name == null || name.isBlank() || text == null || text.isEmpty()) {
			return 0;
		}
		Matcher matcher = Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(name.trim()) + "(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(text);
		int found = 0;
		while (matcher.find()) {
			found++;
		}
		return found;
	}

	// Where the video stands: joined, joining, sound (parts here, sound missing), join_failed, collecting (the maker joins), starts, device_off, filming, uploading, writing, late or waiting.
	static String state(Video video, int sent, boolean off) {
		if ("joined".equals(video.jobStatus())) {
			return "joined";
		}
		if ("open".equals(video.jobStatus())) {
			if (sent >= video.parts()) {
				if (!JOIN_APP.equals(video.joinIn())) {
					return "collecting";
				}
				return video.soundBytes() <= 0 ? "sound" : video.joinNote().isEmpty() ? "joining" : "join_failed";
			}
			if (video.filmAt() != null && !video.filmDue()) {
				return "starts";
			}
			return off ? "device_off" : "filming";
		}
		if (List.of("open", "uploaded", "done").contains(video.uploadState())) {
			return "uploading";
		}
		if (List.of("claimed", "checked").contains(video.uploadState())) {
			return "writing";
		}
		return video.filmAt() != null && video.filmDue() ? "late" : "waiting";
	}

	@Override
	public Map<String, Map<String, Object>> forMaker(String userId) {
		List<Channel> channels = dao.findChannels(userId);
		List<Device> devices = devices(userId);
		List<Cast> cast = dao.findCast(userId);
		Map<String, Map<String, Object>> all = new LinkedHashMap<>();
		for (Video video : dao.findVideos(userId)) {
			Channel channel = channels.stream().filter(one -> one.id().equals(video.channelId())).findFirst().orElse(null);
			if (channel == null) {
				continue;
			}
			String way = way(channel, video.makeAs());
			Map<String, Object> one = new LinkedHashMap<>();
			one.put("makeAs", way);
			one.put("filmOn", devices.stream().filter(device -> video.filmOn().contains(device.id())).map(Device::name).toList());
			one.put("filmOnChosen", !video.filmOn().isEmpty());
			one.put("startFilming", video.filmAt());
			one.put("joinIn", video.joinIn());
			one.put("aiMark", video.aiMark() || AI_VIDEO.equals(way));
			if (!EXPLAINER.equals(way)) {
				one.put("fps", rate(way, video.fps()));
				one.put("lengthSeconds", length(way, video.lengthSeconds()));
				one.put("characters", people(video, cast).stream().filter(each -> Boolean.TRUE.equals(each.get("on"))).map(each -> each.get("name")).toList());
				// An AI video takes a character from its reference images, a cartoon from its 3D model.
				one.put("characterFrom", AI_VIDEO.equals(way) ? "reference_images" : "model");
			}
			all.put(video.id(), one);
		}
		return all;
	}

	@Override
	public boolean aiVideo(String userId, String channelId) {
		return dao.findChannels(userId).stream().anyMatch(one -> one.id().equals(channelId) && one.aiVideo());
	}

	// The user's working laptops, then the online graphics accounts. A session's own laptop row is shown as its account.
	private List<Device> devices(String userId) {
		List<IfRenderCloudService.Device> clouds = cloudService.devices(userId);
		List<Device> all = new ArrayList<>();
		for (IfWealthRenderDao.Laptop one : renderDao.findLaptops(userId)) {
			if (one.revokedAt() == null && clouds.stream().noneMatch(cloud -> cloud.id().equals(one.id()))) {
				all.add(new Device(one.id(), one.name(), one.online(), false, false, card(one.health())));
			}
		}
		clouds.forEach(one -> all.add(new Device(one.id(), one.name(), one.online(), true, one.starts(), "")));
		return all;
	}

	// The graphics card a laptop last reported, or empty.
	static String card(String health) {
		try {
			String card = health == null || health.isBlank() ? "" : JSON.readTree(health).path("gpu").asText("");
			return card.length() > 80 ? card.substring(0, 80) : card;
		} catch (IOException e) {
			return "";
		}
	}

	// The ways this channel's videos may be made; none = plain explainer videos.
	static List<String> ways(Channel channel) {
		List<String> ways = new ArrayList<>();
		if (channel.cartoon()) {
			ways.add(CARTOON);
		}
		if (channel.aiVideo()) {
			ways.add(AI_VIDEO);
		}
		return ways;
	}

	// The way a video is made: its own choice while the channel still allows it, else the channel's.
	static String way(Channel channel, String makeAs) {
		List<String> ways = ways(channel);
		return ways.contains(makeAs) ? makeAs : ways.isEmpty() ? EXPLAINER : ways.get(0);
	}

	// The rates a way of making a video allows; none for a plain explainer video, whose maker sets its own.
	static List<Integer> rates(String way) {
		return CARTOON.equals(way) ? RATES_CARTOON : AI_VIDEO.equals(way) ? RATES_AI : List.of();
	}

	// The video's own rate while its way allows it, else that way's usual one; 0 for a plain explainer video.
	static int rate(String way, int own) {
		return rates(way).contains(own) ? own : CARTOON.equals(way) ? RATE_CARTOON : AI_VIDEO.equals(way) ? RATE_AI : 0;
	}

	// The longest video a way of making allows, in seconds; 0 for a plain explainer video, whose maker sets its own.
	static int longest(String way) {
		return CARTOON.equals(way) ? LENGTH_CARTOON : AI_VIDEO.equals(way) ? LENGTH_AI : 0;
	}

	// The video's own length while its way allows it, else 0 = as long as the story needs.
	static int length(String way, int own) {
		return own >= LENGTH_MIN && own <= longest(way) ? own : 0;
	}

	private boolean usable(String filmAt) {
		try {
			LocalDateTime at = LocalDateTime.parse(filmAt, MINUTE);
			return filmAt.length() == 16 && at.isBefore(LocalDateTime.now(clock).plusDays(DAYS_AHEAD)) && at.isAfter(LocalDateTime.now(clock).minusDays(DAYS_AHEAD));
		} catch (DateTimeParseException e) {
			return false;
		}
	}

	private static String text(Map<String, Object> data, String name) {
		Object value = data.get(name);
		return value instanceof String text ? text.trim() : "";
	}

	private static AiCallResultDto result(boolean ok, String note, Map<String, Object> data) {
		AiCallResultDto result = new AiCallResultDto();
		result.setCall("make");
		result.setOk(ok);
		result.setCode(ok ? "ok" : "refused");
		result.setNote(note);
		result.setData(data);
		return result;
	}
}
