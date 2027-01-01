package com.wealth.bss.serviceimplement;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthAiKeyDao;
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.common.model.dao.IfWealthVideoIdeaDao;
import com.wealth.bss.common.utils.security.LoginRateLimiter;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfAiAccessService;
import com.wealth.bss.serviceinterface.IfAiUploadService;
import com.wealth.bss.serviceinterface.IfChannelReportService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.bss.serviceinterface.IfVideoGuideService;
import com.wealth.bss.serviceinterface.IfVideoMakeService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.model.dto.videoideas.AiKeyDto;
import com.wealth.common.model.dto.videoideas.AiKeysDto;
import com.wealth.common.model.dto.videoideas.ChannelReportDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoGuideDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class AiAccessServiceImple implements IfAiAccessService {

	private static final KarthiLogger LOGGER = new KarthiLogger(AiAccessServiceImple.class);
	static final String KEY_PREFIX = "wk_";
	private static final int KEY_BYTES = 32;
	private static final Pattern KEY = Pattern.compile("^wk_[A-Za-z0-9_-]{43}$");
	private static final Pattern ID = Pattern.compile("^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$");
	private static final Pattern CALL = Pattern.compile("^[a-z][a-z0-9-]{0,39}$");
	static final int KEYS_MAX = 10;
	static final int NAME_MAX = 40;
	// Wrong keys from one address, and the calls of one key, each counted over an hour.
	static final String BAD_KEY_RATE_KEY = "aikeybad:";
	static final long BAD_KEY_IP_LIMIT = 20;
	static final String KEY_RATE_KEY = "aikey:";
	static final long KEY_HOUR_LIMIT = 600;
	static final long WINDOW_SECONDS = 3600;
	static final int LESSONS_A_DAY = 10;
	// The ideas an AI is shown: what is waiting to be made, and what was made in these days so nothing is repeated.
	private static final int MADE_DAYS = 60;
	private static final int IDEAS_MAX = 300;
	private static final Duration LOG_KEPT = Duration.ofDays(90);
	private static final int NOTE_MAX = 300;

	static final String CODE_OK = "ok";
	static final String CODE_KEY_INVALID = "key_invalid";
	static final String CODE_TOO_MANY = "too_many";
	static final String CODE_CHANNEL_REFUSED = "channel_refused";
	static final String CODE_UNKNOWN_CALL = "unknown_call";
	static final String CODE_REFUSED = "refused";

	static final String CALL_START = "start";
	static final String CALL_CHANNELS = "channels";
	static final String CALL_GUIDES = "guides";
	static final String CALL_IDEAS = "ideas";
	static final String CALL_REPORT = "report";
	static final String CALL_LESSON = "lesson";
	private static final Set<String> NEED_CHANNEL = Set.of(CALL_GUIDES, CALL_IDEAS, CALL_REPORT, CALL_LESSON);

	static final String NOTE_NAME = "Give the key a name of 1 to 40 letters.";
	static final String NOTE_NAME_TAKEN = "You already have a key with this name.";
	static final String NOTE_TOO_MANY_KEYS = "You can have at most 10 keys. Cut one first.";
	static final String NOTE_CUT = "The key is cut. It stops working at once.";
	static final String NOTE_ALREADY_CUT = "This key was already cut.";
	static final String NOTE_REMOVED = "The key is removed, with the record of what it did.";
	static final String NOTE_ALREADY_REMOVED = "This key was already removed.";
	static final String NOTE_KEY_INVALID = "The key is not valid or was cut.";
	static final String NOTE_TOO_MANY_WRONG = "Too many wrong keys from this address. Try again in an hour.";
	static final String NOTE_TOO_MANY_CALLS = "This key made too many calls in the last hour. Try again later.";
	static final String NOTE_NOT_KEYS_CHANNEL = "This channel is not one of this key's channels.";
	static final String NOTE_PAUSED = "The channel is paused.";
	static final String NOTE_UNKNOWN_CALL = "There is no such call. The start call lists the calls.";
	static final String NOTE_NEED_CHANNEL = "Send channelId. The start call lists the channels.";
	static final String NOTE_KIND = "kind is one of restrictions, creator, seo, viewer_test, lessons, cartoon.";
	static final String NOTE_LESSON_CAP = "This key has added 10 lessons today. Add more tomorrow.";
	static final String NOTE_FAILED = "The app could not do this just now. Try again in a while.";

	private static final SecureRandom RANDOM = new SecureRandom();
	private static final ObjectMapper JSON = new ObjectMapper();
	private static final TypeReference<LinkedHashMap<String, Object>> MAP = new TypeReference<>() {
	};
	private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

	private final IfWealthAiKeyDao dao;
	private final IfWealthVideoChannelDao channelDao;
	private final IfWealthVideoIdeaDao ideaDao;
	private final IfVideoGuideService guides;
	private final IfChannelReportService reports;
	private final ObjectProvider<IfAiUploadService> uploadsBean;
	private final IfAiUploadService uploadsGiven;
	private final IfRequestContextService requestContextService;
	private final LoginRateLimiter rateLimiter;
	private final Clock clock;
	private volatile Instant nextPrune = Instant.EPOCH;
	// Set by Spring; absent in tests that do not need it.
	private IfVideoMakeService making;

	@Autowired(required = false)
	void setMaking(IfVideoMakeService making) {
		this.making = making;
	}

	@Autowired
	public AiAccessServiceImple(IfWealthAiKeyDao dao, IfWealthVideoChannelDao channelDao, IfWealthVideoIdeaDao ideaDao, IfVideoGuideService guides, IfChannelReportService reports,
			ObjectProvider<IfAiUploadService> uploads, IfRequestContextService requestContextService, LoginRateLimiter rateLimiter) {
		this(dao, channelDao, ideaDao, guides, reports, uploads, null, requestContextService, rateLimiter, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)));
	}

	// For tests: the upload calls are given directly.
	AiAccessServiceImple(IfWealthAiKeyDao dao, IfWealthVideoChannelDao channelDao, IfWealthVideoIdeaDao ideaDao, IfVideoGuideService guides, IfChannelReportService reports,
			IfAiUploadService uploads, IfRequestContextService requestContextService, LoginRateLimiter rateLimiter, Clock clock) {
		this(dao, channelDao, ideaDao, guides, reports, null, uploads, requestContextService, rateLimiter, clock);
	}

	private AiAccessServiceImple(IfWealthAiKeyDao dao, IfWealthVideoChannelDao channelDao, IfWealthVideoIdeaDao ideaDao, IfVideoGuideService guides, IfChannelReportService reports,
			ObjectProvider<IfAiUploadService> uploadsBean, IfAiUploadService uploadsGiven, IfRequestContextService requestContextService, LoginRateLimiter rateLimiter, Clock clock) {
		this.dao = dao;
		this.channelDao = channelDao;
		this.ideaDao = ideaDao;
		this.guides = guides;
		this.reports = reports;
		this.uploadsBean = uploadsBean;
		this.uploadsGiven = uploadsGiven;
		this.requestContextService = requestContextService;
		this.rateLimiter = rateLimiter;
		this.clock = clock;
	}

	@Override
	public AiKeysDto view() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		String userId = RequestHeaderUtil.getUserId();
		return read(userId, channelDao.findByUser(userId), null);
	}

	@Override
	public AiKeysDto create(AiKeyDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		if (request == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String userId = RequestHeaderUtil.getUserId();
		List<VideoChannelDto> mine = channelDao.findByUser(userId);
		List<String> channelIds = channelIds(request.getChannelIds(), mine);
		String name = line(request.getName());
		if (name.isEmpty() || name.length() > NAME_MAX) {
			return read(userId, mine, NOTE_NAME);
		}
		List<AiKeyDto> working = dao.findByUser(userId, todayStart()).stream().filter(key -> !key.isCut()).toList();
		if (working.stream().anyMatch(key -> name.equalsIgnoreCase(key.getName()))) {
			return read(userId, mine, NOTE_NAME_TAKEN);
		}
		if (working.size() >= KEYS_MAX) {
			return read(userId, mine, NOTE_TOO_MANY_KEYS);
		}
		byte[] bytes = new byte[KEY_BYTES];
		RANDOM.nextBytes(bytes);
		String key = KEY_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		dao.insert(userId, name, SmsServiceImple.hashOf(key), key.substring(key.length() - 4), channelIds);
		AiKeysDto view = read(userId, mine, null);
		// The one time the key leaves the server; only its hash was stored.
		view.setNewKey(key);
		return view;
	}

	@Override
	public AiKeysDto revoke(AiKeyDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		String userId = RequestHeaderUtil.getUserId();
		boolean cut = dao.revoke(userId, id(request));
		return read(userId, channelDao.findByUser(userId), cut ? NOTE_CUT : NOTE_ALREADY_CUT);
	}

	@Override
	public AiKeysDto remove(AiKeyDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		String userId = RequestHeaderUtil.getUserId();
		boolean removed = dao.remove(userId, id(request));
		return read(userId, channelDao.findByUser(userId), removed ? NOTE_REMOVED : NOTE_ALREADY_REMOVED);
	}

	@Override
	public AiKeysDto calls(AiKeyDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		String userId = RequestHeaderUtil.getUserId();
		String keyId = request == null || request.getId() == null || request.getId().isBlank() ? null : id(request);
		AiKeysDto view = read(userId, channelDao.findByUser(userId), null);
		view.setCalls(dao.findCalls(userId, keyId));
		return view;
	}

	@Override
	public AiCallResultDto call(AiCallRequestDto request) {
		String asked = request == null || request.getCall() == null ? "" : request.getCall().trim().toLowerCase(Locale.ROOT);
		String call = CALL.matcher(asked).matches() ? asked : "";
		IfWealthAiKeyDao.Key key = key(request);
		if (key == null) {
			boolean allowed = rateLimiter.attempt(BAD_KEY_RATE_KEY + ip(request), BAD_KEY_IP_LIMIT, WINDOW_SECONDS);
			return result(call, allowed ? CODE_KEY_INVALID : CODE_TOO_MANY, allowed ? NOTE_KEY_INVALID : NOTE_TOO_MANY_WRONG);
		}
		// Over the limit the call is not written to the log either, so a runaway AI cannot fill it.
		if (!rateLimiter.attempt(KEY_RATE_KEY + key.id(), KEY_HOUR_LIMIT, WINDOW_SECONDS)) {
			return result(call, CODE_TOO_MANY, NOTE_TOO_MANY_CALLS);
		}
		List<VideoChannelDto> mine = channelDao.findByUser(key.userId());
		String channelId = request.getChannelId() == null ? "" : request.getChannelId().trim();
		VideoChannelDto channel = mine.stream().filter(one -> one.getId().equalsIgnoreCase(channelId)).findFirst().orElse(null);
		AiCallResultDto result;
		if (!channelId.isEmpty() && (channel == null || !allowed(key, channel))) {
			channel = null;
			result = result(call, CODE_CHANNEL_REFUSED, NOTE_NOT_KEYS_CHANNEL);
		} else if (channel != null && !channel.isActive()) {
			result = result(call, CODE_CHANNEL_REFUSED, NOTE_PAUSED);
		} else {
			result = answer(key, call, channel, mine, request);
		}
		written(key, channel, request, result);
		return result;
	}

	// The call itself, after the key and the channel were checked. A failure inside is a refusal, never an error page.
	private AiCallResultDto answer(IfWealthAiKeyDao.Key key, String call, VideoChannelDto channel, List<VideoChannelDto> mine, AiCallRequestDto request) {
		try {
			if (NEED_CHANNEL.contains(call) && channel == null) {
				return result(call, CODE_REFUSED, NOTE_NEED_CHANNEL);
			}
			IfAiUploadService uploads = uploads();
			switch (call) {
			case CALL_START:
				return start(key, mine, uploads);
			case CALL_CHANNELS:
				List<Map<String, Object>> channels = channels(key, mine);
				return ok(call, channels.size() + " channels", Map.of("channels", channels));
			case CALL_GUIDES:
				return guides(key, channel, request);
			case CALL_IDEAS:
				return ideas(key, channel);
			case CALL_REPORT:
				return report(channel);
			case CALL_LESSON:
				return lesson(key, channel, request);
			default:
				if (uploads != null && !call.isEmpty() && uploads.handles(call)) {
					AiCallResultDto result = uploads.handle(new IfAiUploadService.Caller(key.id(), key.name(), key.userId(), channel), request);
					if (result == null) {
						return result(call, CODE_REFUSED, NOTE_FAILED);
					}
					result.setCall(call);
					result.setCode(result.isOk() ? CODE_OK : result.getCode() == null || result.getCode().isBlank() || CODE_OK.equals(result.getCode()) ? CODE_REFUSED : result.getCode());
					return result;
				}
				return result(call, CODE_UNKNOWN_CALL, NOTE_UNKNOWN_CALL);
			}
		} catch (RuntimeException e) {
			LOGGER.warn("AI call " + call + " failed (" + e.getClass().getSimpleName() + ")");
			return result(call, CODE_REFUSED, NOTE_FAILED);
		}
	}

	private AiCallResultDto start(IfWealthAiKeyDao.Key key, List<VideoChannelDto> mine, IfAiUploadService uploads) {
		List<Map<String, String>> calls = new ArrayList<>(OWN_CALLS);
		if (uploads != null) {
			calls.addAll(uploads.help());
		}
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("key", key.name());
		data.put("how", HOW);
		data.put("channels", channels(key, mine));
		data.put("calls", calls);
		data.put("order", ORDER);
		data.put("rules", RULES);
		return ok(CALL_START, "Started", data);
	}

	private AiCallResultDto guides(IfWealthAiKeyDao.Key key, VideoChannelDto channel, AiCallRequestDto request) {
		String kind = request.getKind() == null ? "" : request.getKind().trim();
		if (!kind.isEmpty() && !VideoGuideServiceImple.KINDS.contains(kind)) {
			return result(CALL_GUIDES, CODE_REFUSED, NOTE_KIND);
		}
		List<Map<String, Object>> list = new ArrayList<>();
		for (VideoGuideDto guide : guides.current(key.userId(), channel.getId())) {
			// The cartoon guide is for cartoon channels only.
			boolean wanted = channel.isCartoon() || !VideoGuideServiceImple.CARTOON.equals(guide.getKind());
			if (wanted && (kind.isEmpty() || kind.equals(guide.getKind()))) {
				Map<String, Object> one = new LinkedHashMap<>();
				one.put("kind", guide.getKind());
				one.put("version", guide.getVersion());
				one.put("changedAt", guide.getCreatedAt());
				one.put("savedBy", guide.getSavedBy());
				one.put("text", guide.getBody());
				list.add(one);
			}
		}
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("channelId", channel.getId());
		data.put("guides", list);
		return ok(CALL_GUIDES, kind.isEmpty() ? "Read the guides" : "Read the " + kind + " guide", data);
	}

	private AiCallResultDto ideas(IfWealthAiKeyDao.Key key, VideoChannelDto channel) {
		LocalDate since = LocalDate.now(clock).minusDays(MADE_DAYS);
		Map<String, Map<String, Object>> choices = making == null ? Map.of() : making.forMaker(key.userId());
		List<Map<String, Object>> toMake = new ArrayList<>();
		List<Map<String, Object>> made = new ArrayList<>();
		for (VideoIdeaDto idea : ideaDao.findIdeas(channel.getId(), since, IDEAS_MAX)) {
			if ("approved".equals(idea.getStatus())) {
				Map<String, Object> one = toMake(idea, channel);
				one.putAll(choices.getOrDefault(idea.getId(), Map.of()));
				toMake.add(one);
			} else if ("built".equals(idea.getStatus()) || "uploaded".equals(idea.getStatus())) {
				String day = idea.getPlannedOn() == null ? idea.getFoundOn() : idea.getPlannedOn();
				if (day == null || day.compareTo(since.toString()) >= 0) {
					Map<String, Object> one = new LinkedHashMap<>();
					one.put("id", idea.getId());
					one.put("title", idea.getTitle());
					one.put("format", idea.getFormat());
					one.put("status", idea.getStatus());
					one.put("plannedOn", idea.getPlannedOn());
					one.put("videoId", idea.getVideoId());
					made.add(one);
				}
			}
		}
		toMake.sort(Comparator.comparing((Map<String, Object> one) -> (String) one.get("plannedOn"), Comparator.nullsLast(Comparator.naturalOrder())));
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("channelId", channel.getId());
		data.put("toMake", toMake);
		data.put("made", made);
		return ok(CALL_IDEAS, toMake.size() + " ideas to make", data);
	}

	// An approved idea as the AI gets it. The public time is the idea's own, else the channel's time for that kind on the planned day.
	private static Map<String, Object> toMake(VideoIdeaDto idea, VideoChannelDto channel) {
		Map<String, Object> one = new LinkedHashMap<>();
		one.put("id", idea.getId());
		one.put("title", idea.getTitle());
		one.put("angle", idea.getAngle());
		one.put("whyNow", idea.getWhyNow());
		one.put("format", idea.getFormat());
		one.put("urgency", idea.getUrgency());
		one.put("origin", idea.getOrigin());
		one.put("plannedOn", idea.getPlannedOn());
		LocalDateTime india = publicAt(idea, channel);
		one.put("publicAtIndia", india == null ? null : india.format(MINUTE));
		one.put("publicAtUtc", india == null ? null : india.atZone(ZoneId.of(WealthServiceConstants.BROKER_ZONE)).toInstant().toString());
		one.put("sources", JSON.convertValue(idea.getSources(), new TypeReference<List<LinkedHashMap<String, Object>>>() {
		}));
		one.put("trend", idea.getTrend() == null ? null : JSON.convertValue(idea.getTrend(), MAP));
		return one;
	}

	// India time; null when the idea has neither its own public time nor a planned day.
	static LocalDateTime publicAt(VideoIdeaDto idea, VideoChannelDto channel) {
		try {
			if (idea.getPublishAt() != null && !idea.getPublishAt().isBlank()) {
				return LocalDateTime.ofInstant(Instant.parse(idea.getPublishAt()), ZoneId.of(WealthServiceConstants.BROKER_ZONE));
			}
			String time = "short".equals(idea.getFormat()) ? channel.getShortTime() : channel.getLongTime();
			return idea.getPlannedOn() == null || time == null ? null : LocalDateTime.of(LocalDate.parse(idea.getPlannedOn()), LocalTime.parse(time));
		} catch (DateTimeParseException e) {
			return null;
		}
	}

	private AiCallResultDto report(VideoChannelDto channel) {
		List<Map<String, Object>> list = new ArrayList<>();
		for (ChannelReportDto report : reports.reports(channel.getId())) {
			list.add(JSON.convertValue(report, MAP));
		}
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("channelId", channel.getId());
		data.put("reports", list);
		return ok(CALL_REPORT, "Read the numbers", data);
	}

	private AiCallResultDto lesson(IfWealthAiKeyDao.Key key, VideoChannelDto channel, AiCallRequestDto request) {
		if (dao.countCalls(key.id(), CALL_LESSON, todayStart()) >= LESSONS_A_DAY) {
			return result(CALL_LESSON, CODE_REFUSED, NOTE_LESSON_CAP);
		}
		IfVideoGuideService.Lesson lesson = guides.addLesson(key.userId(), channel.getId(), key.name(), request.getText());
		if (lesson.version() == null) {
			return result(CALL_LESSON, CODE_REFUSED, lesson.note());
		}
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("channelId", channel.getId());
		data.put("version", lesson.version());
		return ok(CALL_LESSON, "Lesson saved as version " + lesson.version(), data);
	}

	// Every call with a valid key goes to the log and marks the key as used. A log that cannot be written never breaks the call.
	private void written(IfWealthAiKeyDao.Key key, VideoChannelDto channel, AiCallRequestDto request, AiCallResultDto result) {
		try {
			String ideaId = request.getIdeaId() == null ? "" : request.getIdeaId().trim();
			String note = result.getNote() == null ? "" : result.getNote().replaceAll("\\p{Cntrl}", " ");
			dao.insertCall(key.id(), channel == null ? null : channel.getId(), ID.matcher(ideaId).matches() ? ideaId : null, result.getCall().isEmpty() ? "unknown" : result.getCall(), result.isOk(),
					note.length() > NOTE_MAX ? note.substring(0, NOTE_MAX) : note);
			dao.touch(key.id());
			Instant now = Instant.now(clock);
			if (now.isAfter(nextPrune)) {
				nextPrune = now.plus(Duration.ofDays(1));
				dao.deleteCallsBefore(now.minus(LOG_KEPT));
			}
		} catch (RuntimeException e) {
			LOGGER.warn("An AI call could not be written to the log (" + e.getClass().getSimpleName() + ")");
		}
	}

	// The key of the call when it works: well formed, known, not cut, its user active and the role still allowed Video ideas. Anything else is null.
	private IfWealthAiKeyDao.Key key(AiCallRequestDto request) {
		String shown = request == null || request.getKey() == null ? "" : request.getKey().trim();
		if (!KEY.matcher(shown).matches()) {
			return null;
		}
		IfWealthAiKeyDao.Key key = dao.findByHash(SmsServiceImple.hashOf(shown));
		return key != null && !key.cut() && key.userActive() && requestContextService.roleHasMenu(key.userRole(), WealthServiceConstants.MENU_VIDEO_IDEAS) ? key : null;
	}

	private static boolean allowed(IfWealthAiKeyDao.Key key, VideoChannelDto channel) {
		return key.allChannels() || key.channelIds().stream().anyMatch(id -> id.equalsIgnoreCase(channel.getId()));
	}

	// The channels the key may work for, paused ones too (marked), as the AI gets them.
	private List<Map<String, Object>> channels(IfWealthAiKeyDao.Key key, List<VideoChannelDto> mine) {
		List<Map<String, Object>> list = new ArrayList<>();
		for (VideoChannelDto channel : mine) {
			if (!allowed(key, channel)) {
				continue;
			}
			Map<String, Object> one = new LinkedHashMap<>();
			one.put("id", channel.getId());
			one.put("title", channel.getTitle());
			one.put("youtubeChannelId", channel.getYoutubeChannelId());
			one.put("languages", channel.getLanguages());
			one.put("topic", channel.getTopic());
			one.put("focusCountries", channel.getCountries());
			one.put("descriptionLine", channel.getDescriptionLine());
			one.put("longDays", channel.getLongDays());
			one.put("longTime", channel.getLongTime());
			one.put("shortDays", channel.getShortDays());
			one.put("shortTime", channel.getShortTime());
			one.put("cartoon", channel.isCartoon());
			one.put("aiVideo", making != null && making.aiVideo(key.userId(), channel.getId()));
			one.put("paused", !channel.isActive());
			one.put("youtubeSignin", channel.getYoutubeSignin() == null ? "none" : channel.getYoutubeSignin());
			one.put("youtubeRights", channel.getYoutubeRights());
			// on = the app itself posts to the channel's blog (blog-check, blog-publish); laptop = the owner's laptop writes it.
			one.put("blog", channel.isBlogLaptop() ? "laptop" : AiChannelBlogServiceImple.ready(channel) ? "on" : "off");
			one.put("blogUrl", channel.getBlogUrl());
			// The fixed topics of the blog (empty = any), and what the app's daily look found in online posts that needs new text.
			one.put("blogTopics", channel.getBlogTopics());
			one.put("blogToFix", channel.getBlogSeo() == null ? List.of() : channel.getBlogSeo().getToFix().stream().map(fix -> Map.of("title", fix.getTitle(), "url", fix.getUrl(), "point", fix.getPoint())).toList());
			list.add(one);
		}
		return list;
	}

	// Every part that answers calls beyond the six here (the uploads, the blog), as one; null when there is none.
	private IfAiUploadService uploads() {
		if (uploadsGiven != null) {
			return uploadsGiven;
		}
		List<IfAiUploadService> parts = uploadsBean == null ? List.of() : uploadsBean.orderedStream().toList();
		return parts.isEmpty() ? null : parts.size() == 1 ? parts.get(0) : new Parts(parts);
	}

	// Several parts behind one face: a call goes to the first part that handles it, and the help is theirs in order.
	private record Parts(List<IfAiUploadService> parts) implements IfAiUploadService {

		@Override
		public boolean handles(String call) {
			return parts.stream().anyMatch(part -> part.handles(call));
		}

		@Override
		public AiCallResultDto handle(Caller caller, AiCallRequestDto request) {
			String call = request.getCall() == null ? "" : request.getCall().trim().toLowerCase(Locale.ROOT);
			return parts.stream().filter(part -> part.handles(call)).findFirst().map(part -> part.handle(caller, request)).orElse(null);
		}

		@Override
		public List<Map<String, String>> help() {
			List<Map<String, String>> help = new ArrayList<>();
			parts.forEach(part -> help.addAll(part.help()));
			return help;
		}
	}

	private AiKeysDto read(String userId, List<VideoChannelDto> mine, String note) {
		AiKeysDto view = new AiKeysDto();
		List<AiKeyDto> keys = dao.findByUser(userId, todayStart());
		for (AiKeyDto key : keys) {
			List<String> names = new ArrayList<>();
			for (String id : key.getChannelIds()) {
				mine.stream().filter(one -> one.getId().equalsIgnoreCase(id)).findFirst().ifPresent(one -> names.add(one.getTitle()));
			}
			key.setChannelNames(names);
		}
		view.setKeys(keys);
		view.setNote(note);
		return view;
	}

	// The channels chosen for a key, each once; one that is not the user's own is refused.
	private static List<String> channelIds(List<String> asked, List<VideoChannelDto> mine) {
		Set<String> ids = new LinkedHashSet<>();
		for (String one : asked) {
			String id = one == null ? "" : one.trim();
			VideoChannelDto channel = mine.stream().filter(own -> own.getId().equalsIgnoreCase(id)).findFirst().orElseThrow(() -> new KarthiException(BaseError.INVALID_REQUEST));
			ids.add(channel.getId());
		}
		return new ArrayList<>(ids);
	}

	private static String id(AiKeyDto request) {
		String id = request == null || request.getId() == null ? "" : request.getId().trim();
		if (!ID.matcher(id).matches()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return id;
	}

	// The caller's address as the BFF passed it on, else as this request shows it.
	private static String ip(AiCallRequestDto request) {
		String sent = request == null || request.getIp() == null ? "" : request.getIp().trim();
		String ip = sent.isEmpty() ? RequestHeaderUtil.getIp() : sent;
		return ip == null || ip.isBlank() ? "unknown" : ip.length() > 64 ? ip.substring(0, 64) : ip;
	}

	private Instant todayStart() {
		return LocalDate.now(clock).atStartOfDay(clock.getZone()).toInstant();
	}

	private static AiCallResultDto ok(String call, String note, Map<String, Object> data) {
		AiCallResultDto result = result(call, CODE_OK, note);
		result.setOk(true);
		result.setData(new LinkedHashMap<>(data));
		return result;
	}

	private static AiCallResultDto result(String call, String code, String note) {
		AiCallResultDto result = new AiCallResultDto();
		result.setCall(call);
		result.setOk(false);
		result.setCode(code);
		result.setNote(note);
		return result;
	}

	private static String line(String value) {
		return value == null ? "" : value.replaceAll("<[^>]*>", " ").replaceAll("\\p{Cntrl}", " ").replaceAll("\\s+", " ").trim();
	}

	private static Map<String, String> help(String call, String does, String send, String returns) {
		Map<String, String> one = new LinkedHashMap<>();
		one.put("call", call);
		one.put("does", does);
		one.put("send", send);
		one.put("returns", returns);
		return one;
	}

	private static final String HOW = "Every call is a POST to this address with the call's name in place of the last word (start), the header Authorization: Bearer <key>, "
			+ "and a JSON body with what the call needs. The answer has ok, code, note and data. code is ok, key_invalid, too_many, channel_refused, unknown_call or refused; note says why in plain words.";

	private static final List<Map<String, String>> OWN_CALLS = List.of(
			help(CALL_START, "Says who the key is, which channels it may work for, the calls there are, the order of work and the fixed rules.", "Nothing.", "key, how, channels, calls, order, rules"),
			help(CALL_CHANNELS, "The channels this key may work for, with language, topic, focusCountries (whose people the videos are for: use their services, laws, money and examples only), description line, upload days and times, and the state of the YouTube sign-in the app keeps.", "Nothing.", "channels"),
			help(CALL_GUIDES, "The guides of a channel as the owner wrote them: creator, seo, viewer_test, lessons, restrictions, and cartoon for a cartoon channel. Read them before making anything.", "channelId; kind for one guide only.",
					"channelId, guides (kind, version, changedAt, savedBy, text)"),
			help(CALL_IDEAS, "The ideas the owner approved and that wait to be made, and what was made in the last 60 days so that nothing is repeated.", "channelId.",
					"channelId, toMake (id, title, angle, whyNow, format, urgency, origin, plannedOn, publicAtIndia, publicAtUtc, sources, trend, makeAs, filmOn, filmOnChosen, startFilming, joinIn, aiMark, fps, lengthSeconds, characters, characterFrom), "
							+ "made (id, title, format, status, plannedOn, videoId)"),
			help(CALL_REPORT, "The channel's numbers: views, likes, comments, subscribers, by day and by search.", "channelId.", "channelId, reports"),
			help(CALL_LESSON, "Adds one lesson learned to the lessons guide, as a dated line. At most 10 a day.", "channelId and text (1 to 600 letters).", "channelId, version"));

	private static final List<String> ORDER = List.of(
			"1. start: see the channels and the calls.",
			"2. guides: read all the guides of the channel and follow them exactly, the restrictions first. A cartoon channel (cartoon true) also has a cartoon guide: its video is an animation made as that guide says.",
			"3. ideas: take the first idea in toMake (the list is in order of plannedOn, earliest first). Do not make a title that is in made.",
			"3a. The owner's choices for an idea: makeAs (cartoon, ai_video or explainer) is how it is made. filmOn names the render laptops that may film it when filmOnChosen is true: "
					+ "if this laptop's name (farm.js health says it) is not among them, do not film it here; start the render with farm.js render <folder> --idea <id> and the ticked laptops take the parts. "
					+ "startFilming is the India time filming may begin (null = at once). joinIn app = the app joins the parts with the sound; maker = this laptop joins them. "
					+ "aiMark true = the app tells YouTube the video is AI-made when it opens the upload.",
			"3b. fps is the pictures a second the video is filmed at: farm.js render --idea follows it by itself. When it is not 60, get the newest kit first (node get.mjs): an older farm.js films only at 60. "
					+ "lengthSeconds is the total length the owner wants for the finished video, in seconds: write the story, the voice and the scenes so that it ends within a tenth of that; 0 = as long as the story needs. "
					+ "characters names the owner's characters that are in this video: use these and no other of the owner's characters. "
					+ "characterFrom says where a character's look comes from: model = its approved 3D model (farm.js design get <name>), reference_images = the owner's reference images, for an AI video.",
			"4. Make the video on your own machine as the creator guide says, test the draft as the viewer test guide says, and write the title, description and tags as the SEO guide says.",
			"5. Upload through the upload calls in the list of calls, in the order they give. The app holds the YouTube sign-in and opens the upload for you.",
			"6. After the video is public: report to see the numbers, and lesson to add what was learned.",
			"7. When the channel's blog is on (blog: on in channels) and the video is on YouTube: blog-check, then blog-publish. The app holds the blog sign-in and posts for you.");

	private static final List<String> RULES = List.of(
			"The key reaches the video part and the channel's blog posts only. Banks, investments and other money data cannot be reached with it.",
			"Never ask for the Google or YouTube sign-in. The app keeps it and never gives it out.",
			"Only an idea the owner approved is made, and each idea once.",
			"A video is uploaded as private with a public time, never public at once.",
			"The channel's description line is in every description, word for word.",
			"A paused channel is not worked on.",
			"Every call is written to a log the owner can read. The owner can cut the key at any time.");
}
