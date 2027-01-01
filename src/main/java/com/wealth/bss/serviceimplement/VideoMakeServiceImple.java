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
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthRenderDao;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao.Channel;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao.Share;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao.Video;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfRenderService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.bss.serviceinterface.IfVideoMakeService;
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
	static final String CARTOON = "cartoon";
	static final String AI_VIDEO = "ai_video";
	static final String EXPLAINER = "explainer";
	static final String JOIN_APP = "app";
	static final String JOIN_MAKER = "maker";
	static final int DEVICES_MAX = 10;
	static final int DAYS_AHEAD = 366;
	// A larger video is not played or saved from the screen: it would fill a phone's memory.
	static final long WATCH_MAX = 200L * 1024 * 1024;

	static final String NOTE_SAVED = "Saved.";
	static final String NOTE_WHICH = "Say which planned video.";
	static final String NOTE_GONE = "This video is no longer planned. Nothing was changed.";
	static final String NOTE_WAY = "This channel does not make videos that way. Switch it on for the channel first.";
	static final String NOTE_DEVICE = "One of the devices is not among your render laptops. Nothing was changed.";
	static final String NOTE_DEVICES = "Tick at most 10 devices.";
	static final String NOTE_TIME = "The start time is not a usable day and time.";
	static final String NOTE_JOIN = "Join the parts in the app or on the maker laptop.";
	static final String NOTE_CHANNEL = "This channel was not found.";
	static final String NOTE_AI_ON = "AI video is on for this channel.";
	static final String NOTE_AI_OFF = "AI video is off for this channel.";
	static final String NOTE_NO_VIDEO = "There is no joined video to show.";
	static final String NOTE_LARGE = "This video is too large to watch here. The maker laptop has it.";
	static final String NOTE_UNKNOWN = "There is no such call.";

	private final IfWealthVideoMakeDao dao;
	private final IfWealthRenderDao renderDao;
	private final IfRenderService renderService;
	private final IfRequestContextService requestContextService;
	private final Clock clock;

	@Autowired
	public VideoMakeServiceImple(IfWealthVideoMakeDao dao, IfWealthRenderDao renderDao, IfRenderService renderService, IfRequestContextService requestContextService) {
		this(dao, renderDao, renderService, requestContextService, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)));
	}

	VideoMakeServiceImple(IfWealthVideoMakeDao dao, IfWealthRenderDao renderDao, IfRenderService renderService, IfRequestContextService requestContextService, Clock clock) {
		this.dao = dao;
		this.renderDao = renderDao;
		this.renderService = renderService;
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
		Set<String> mine = new LinkedHashSet<>();
		working(userId).forEach(one -> mine.add(one.id()));
		Set<String> filmOn = new LinkedHashSet<>();
		if (data.get("filmOn") instanceof List<?> list) {
			for (Object one : list) {
				String id = String.valueOf(one).toLowerCase();
				if (!mine.contains(id)) {
					return view(userId, false, NOTE_DEVICE);
				}
				filmOn.add(id);
			}
		}
		if (filmOn.size() > DEVICES_MAX) {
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
		boolean saved = dao.saveChoices(userId, ideaId, makeAs, List.copyOf(filmOn), filmAt.isEmpty() ? null : filmAt, joinIn, Boolean.TRUE.equals(data.get("aiMark")));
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
		List<IfWealthRenderDao.Laptop> working = working(userId);
		List<Map<String, Object>> videos = new ArrayList<>();
		for (Video video : dao.findVideos(userId)) {
			Channel channel = channels.stream().filter(one -> one.id().equals(video.channelId())).findFirst().orElse(null);
			if (channel != null) {
				videos.add(map(video, channel, working));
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
		data.put("devices", working.stream().map(one -> {
			Map<String, Object> map = new LinkedHashMap<>();
			map.put("id", one.id());
			map.put("name", one.name());
			map.put("online", one.online());
			return map;
		}).toList());
		data.put("videos", videos);
		data.put("watchMax", WATCH_MAX);
		return result(ok, note, data);
	}

	private Map<String, Object> map(Video video, Channel channel, List<IfWealthRenderDao.Laptop> working) {
		String way = way(channel, video.makeAs());
		List<IfWealthRenderDao.Laptop> chosen = working.stream().filter(one -> video.filmOn().contains(one.id())).toList();
		boolean off = !video.filmOn().isEmpty() && chosen.stream().noneMatch(IfWealthRenderDao.Laptop::online);
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", video.id());
		map.put("channelId", video.channelId());
		map.put("channel", channel.title());
		map.put("title", video.title());
		map.put("format", video.format());
		map.put("plannedOn", video.plannedOn());
		map.put("ways", ways(channel));
		map.put("makeAs", way);
		map.put("filmOn", chosen.stream().map(IfWealthRenderDao.Laptop::id).toList());
		// Ticked devices that were cut or removed since; the video waits until the owner picks again.
		map.put("devicesGone", video.filmOn().size() - chosen.size());
		map.put("deviceOff", off);
		map.put("filmAt", video.filmAt());
		map.put("joinIn", video.joinIn());
		map.put("aiMark", video.aiMark() || AI_VIDEO.equals(way));
		map.put("aiMarkFixed", AI_VIDEO.equals(way));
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
		List<IfWealthRenderDao.Laptop> working = working(userId);
		Map<String, Map<String, Object>> all = new LinkedHashMap<>();
		for (Video video : dao.findVideos(userId)) {
			Channel channel = channels.stream().filter(one -> one.id().equals(video.channelId())).findFirst().orElse(null);
			if (channel == null) {
				continue;
			}
			String way = way(channel, video.makeAs());
			Map<String, Object> one = new LinkedHashMap<>();
			one.put("makeAs", way);
			one.put("filmOn", working.stream().filter(laptop -> video.filmOn().contains(laptop.id())).map(IfWealthRenderDao.Laptop::name).toList());
			one.put("filmOnChosen", !video.filmOn().isEmpty());
			one.put("startFilming", video.filmAt());
			one.put("joinIn", video.joinIn());
			one.put("aiMark", video.aiMark() || AI_VIDEO.equals(way));
			all.put(video.id(), one);
		}
		return all;
	}

	@Override
	public boolean aiVideo(String userId, String channelId) {
		return dao.findChannels(userId).stream().anyMatch(one -> one.id().equals(channelId) && one.aiVideo());
	}

	private List<IfWealthRenderDao.Laptop> working(String userId) {
		return renderDao.findLaptops(userId).stream().filter(one -> one.revokedAt() == null).toList();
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
