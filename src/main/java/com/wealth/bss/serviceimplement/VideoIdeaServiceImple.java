package com.wealth.bss.serviceimplement;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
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
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthVideoIdeaDao;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.config.AiAgentClient.AgentFailure;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.VideoIdeasAgentClient;
import com.wealth.bss.config.YoutubeClient;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfChannelReportService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.bss.serviceinterface.IfVideoIdeaService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.videoideas.VideoIdeaDecisionDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaSourceDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaTrendDto;
import com.wealth.common.model.dto.videoideas.VideoIdeasDto;

// Video ideas: the AI agent proposes topics from what people search and the money news; this service measures each (trend counted here, never by the AI) and stores the strongest, the owner's own ideas and decisions.
// The agent gets only a day, a count and earlier titles; the YouTube key never leaves this server. Nothing here builds or uploads a video.
@Service
public class VideoIdeaServiceImple implements IfVideoIdeaService {

	private static final KarthiLogger LOGGER = new KarthiLogger(VideoIdeaServiceImple.class);

	static final String STATUS_PROPOSED = "proposed";
	static final String STATUS_APPROVED = "approved";
	static final String STATUS_REJECTED = "rejected";
	static final String RUN_RUNNING = "running";
	static final String RUN_DONE = "done";
	static final String RUN_FAILED = "failed";
	static final String NOTE_NO_AGENT = "The AI agent is not set up. Add it in Connections (provider ai-agent) and turn it on.";
	static final String NOTE_GOING = "A run is already going. The new ideas show here when it ends.";
	static final String NOTE_STALE = "The run did not finish (the server restarted or the AI never answered).";
	static final String NOTE_DAY_TAKEN = "That day already has a video planned. Pick another day.";
	static final String NOTE_DAY_RANGE = "Pick a day from today up to one year ahead.";
	static final String NOTE_TITLE_LISTED = "An idea with this title is already in the list.";
	static final String NOTE_NO_SEARCHES = "What people search could not be read today; the news was used instead.";
	private static final String DECISION_PLAN = "plan";
	private static final int OWN_DAY_AHEAD = 365;
	private static final LocalTime RUN_FROM = LocalTime.of(7, 0);
	private static final int FAILED_RUNS_A_DAY = 3;
	private static final Duration RETRY_AFTER = Duration.ofMinutes(30);
	private static final int RUN_STALE_SECONDS = 600;
	private static final int IDEAS_PER_RUN = 6;
	// The agent is asked for more ideas than a run keeps: each is measured and the strongest stay.
	private static final int CANDIDATES = 10;
	private static final int COVERED_DAYS = 120;
	private static final int COVERED_MAX = 120;
	private static final int PROPOSED_DAYS = 14;
	private static final int LIST_DAYS = 30;
	private static final int LIST_MAX = 200;
	private static final int SLOT_SEARCH_DAYS = 90;
	private static final int ID_LENGTH = 36;
	private static final int TITLE_MAX = 100;
	private static final int ANGLE_MAX = 400;
	private static final int WHY_MAX = 300;
	private static final int NOTE_MAX = 300;
	private static final int SOURCES_MAX = 3;
	private static final int SOURCE_TEXT_MAX = 240;
	private static final int SOURCE_URL_MAX = 600;
	private static final Set<String> FORMATS = Set.of("long", "short");
	private static final Set<String> URGENCIES = Set.of("this_week", "this_month", "evergreen");
	private static final String SOURCE_NEWS = "news";
	private static final String SOURCE_VIDEO = "video";
	// A phrase people type in YouTube's search box; its link is YouTube's own result page for it.
	private static final String SOURCE_SUGGEST = "suggest";
	private static final Set<String> SOURCE_KINDS = Set.of(SOURCE_NEWS, "date", SOURCE_VIDEO, "search", SOURCE_SUGGEST);
	private static final String VIDEO_LINK = "https://www.youtube.com/watch?v=";
	private static final Pattern VIDEO_URL = Pattern.compile("^https://www\\.youtube\\.com/watch\\?v=[A-Za-z0-9_-]{11}$");
	private static final Pattern RESULTS_URL = Pattern.compile("^https://www\\.youtube\\.com/results\\?search_query=[A-Za-z0-9%]{1,300}$");
	private static final Pattern KEYWORD = Pattern.compile("^[a-z0-9 ]{2,60}$");
	private static final int KEYWORDS_MAX = 3;
	// Words that only look like a plural: "new" is not the singular of "news".
	private static final Set<String> NOT_PLURAL = Set.of("news", "gas", "us", "is", "as", "has", "was", "its", "this", "pass", "less", "bus", "plus");
	// YouTube, asked only when its key is saved: the last 30 days of videos (4 to 20 minutes long) for each idea's own search phrase.
	private static final int TOPIC_DAYS = 30;
	private static final int TOPIC_RESULTS = 25;
	private static final int FRESH_DAYS = 7;
	private static final long BIG_CHANNEL = 100_000L;
	private static final int CHECK_FAILURES = 3;
	private static final int VIDEO_TITLE_MAX = 120;
	private static final int CHANNEL_MAX = 80;
	private static final int TERM_MAX = 80;
	// The most each of the agent's counts can be, and the days its news count covers when it does not say.
	private static final int STORIES_MAX = 100;
	private static final int TOP_STORIES_MAX = 60;
	private static final int DEADLINE_MAX = 366;
	private static final int SENT_MAX = 100;
	private static final int REJECTED_MAX = 2;
	private static final int REJECTED_TITLE_MAX = 45;
	private static final int REJECTED_SEARCH_MAX = 25;
	private static final int STORY_DAYS_MAX = 7;
	private static final int STORY_DAYS_USUAL = 2;
	// Trend points. News stories: 30 or more 2, 5 or more 1. A top story, a trending search, a money date within 14 days: 1 each.
	// Views on the topic (the week's videos together, or the month's most watched one when that is more): 5 lakh or more 4, 1 lakh or more 2, 10,000 or more 1.
	private static final int STORIES_HOT = 30;
	private static final int STORIES_WARM = 5;
	private static final int DEADLINE_NEAR = 14;
	private static final long VIEWS_HOT = 500_000L;
	private static final long VIEWS_WARM = 100_000L;
	private static final long VIEWS_SOME = 10_000L;
	private static final int VIEWS_HOT_POINTS = 4;
	// Level: high from 4 points with the YouTube figures and from 3 on the news alone (fewer points can be earned); medium from 2.
	private static final int LEVEL_HIGH = 4;
	private static final int LEVEL_HIGH_NEWS = 3;
	private static final int LEVEL_MEDIUM = 2;
	// Long videos on Tuesday and Friday, shorts the day after.
	private static final Set<DayOfWeek> LONG_DAYS = Set.of(DayOfWeek.TUESDAY, DayOfWeek.FRIDAY);
	private static final Set<DayOfWeek> SHORT_DAYS = Set.of(DayOfWeek.WEDNESDAY, DayOfWeek.SATURDAY);

	private final ObjectMapper mapper = new ObjectMapper();
	private final IfWealthVideoIdeaDao dao;
	private final IfWealthConnectionDao connectionDao;
	private final SettingsCipher cipher;
	private final VideoIdeasAgentClient agent;
	private final YoutubeClient youtube;
	private final IfChannelReportService channelReports;
	private final IfRequestContextService requestContextService;
	private final String serviceKey;
	private final Clock clock;
	private final Executor worker;
	private volatile LocalDate settledDay;

	@Autowired
	public VideoIdeaServiceImple(IfWealthVideoIdeaDao dao, IfWealthConnectionDao connectionDao, SettingsCipher cipher, VideoIdeasAgentClient agent, YoutubeClient youtube,
			IfChannelReportService channelReports, IfRequestContextService requestContextService, @Value("${WEALTH_SERVICE_KEY:}") String serviceKey) {
		this(dao, connectionDao, cipher, agent, youtube, channelReports, requestContextService, serviceKey, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)), Executors.newSingleThreadExecutor(runnable -> {
			Thread thread = new Thread(runnable, "video-ideas");
			thread.setDaemon(true);
			return thread;
		}));
	}

	VideoIdeaServiceImple(IfWealthVideoIdeaDao dao, IfWealthConnectionDao connectionDao, SettingsCipher cipher, VideoIdeasAgentClient agent, YoutubeClient youtube,
			IfChannelReportService channelReports, IfRequestContextService requestContextService, String serviceKey, Clock clock, Executor worker) {
		this.dao = dao;
		this.connectionDao = connectionDao;
		this.cipher = cipher;
		this.agent = agent;
		this.youtube = youtube;
		this.channelReports = channelReports;
		this.requestContextService = requestContextService;
		this.serviceKey = serviceKey == null ? "" : serviceKey;
		this.clock = clock;
		this.worker = worker;
	}

	@Override
	public VideoIdeasDto view() {
		requestContextService.requireAdmin();
		return read(null);
	}

	@Override
	public VideoIdeasDto gather() {
		requestContextService.requireAdmin();
		WealthConnectionEntity connection = agentConnection();
		if (connection == null) {
			return read(NOTE_NO_AGENT);
		}
		return read(start(connection) ? null : NOTE_GOING);
	}

	@Override
	public VideoIdeasDto decide(VideoIdeaDecisionDto request) {
		requestContextService.requireAdmin();
		if (request == null || request.getId() == null || request.getId().length() != ID_LENGTH || request.getDecision() == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		VideoIdeaDto idea = dao.findIdea(request.getId());
		if (idea == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String from = idea.getStatus();
		boolean plan = DECISION_PLAN.equals(request.getDecision());
		String to;
		switch (request.getDecision()) {
			case "approve" -> to = STATUS_PROPOSED.equals(from) ? STATUS_APPROVED : null;
			case "reject" -> to = STATUS_PROPOSED.equals(from) || STATUS_APPROVED.equals(from) ? STATUS_REJECTED : null;
			case "reopen" -> to = STATUS_APPROVED.equals(from) || STATUS_REJECTED.equals(from) ? STATUS_PROPOSED : null;
			case DECISION_PLAN -> to = STATUS_APPROVED.equals(from) ? STATUS_APPROVED : null;
			default -> throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		if (to == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		LocalDate today = LocalDate.now(clock);
		Set<LocalDate> taken = STATUS_APPROVED.equals(to) ? new HashSet<>(dao.findPlannedDays(today)) : Set.of();
		LocalDate plannedOn = null;
		if (plan) {
			// The owner's own day for an approved idea; its present day is not in the way.
			plannedOn = askedDay(request.getPlannedOn());
			if (plannedOn == null) {
				throw new KarthiException(BaseError.INVALID_REQUEST);
			}
			if (plannedOn.toString().equals(idea.getPlannedOn())) {
				return read(null);
			}
			String refusal = dayRefusal(plannedOn, today, taken);
			if (refusal != null) {
				return read(refusal);
			}
		} else if (STATUS_APPROVED.equals(to)) {
			plannedOn = nextSlot(idea.getFormat(), today, taken);
		}
		// false = another admin decided it a moment ago; the view shows what it is now.
		dao.decide(request.getId(), from, to, plannedOn);
		return read(null);
	}

	@Override
	public VideoIdeasDto add(VideoIdeaDto request) {
		requestContextService.requireAdmin();
		if (request == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String title = text(request.getTitle(), TITLE_MAX);
		String format = blank(request.getFormat()) ? "long" : request.getFormat();
		if (title.isEmpty() || !FORMATS.contains(format)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		LocalDate today = LocalDate.now(clock);
		LocalDate asked = askedDay(request.getPlannedOn());
		// Nothing is saved when the title is already listed or the day cannot be used: the view comes back with the reason.
		if (dao.findIdeas(today.minusDays(LIST_DAYS), LIST_MAX).stream().anyMatch(idea -> title.equalsIgnoreCase(idea.getTitle()))) {
			return read(NOTE_TITLE_LISTED);
		}
		Set<LocalDate> taken = new HashSet<>(dao.findPlannedDays(today));
		String refusal = asked == null ? null : dayRefusal(asked, today, taken);
		if (refusal != null) {
			return read(refusal);
		}
		dao.insertOwnIdea(title, text(request.getAngle(), ANGLE_MAX), format, today, asked == null ? nextSlot(format, today, taken) : asked);
		return read(null);
	}

	// The day the owner typed; null when none was given. A text that is no day is refused.
	private static LocalDate askedDay(String value) {
		if (blank(value)) {
			return null;
		}
		try {
			return LocalDate.parse(value.trim());
		} catch (DateTimeParseException e) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
	}

	// Why the owner's own day cannot be used, or null when it can: from today up to a year ahead, one video a day.
	private static String dayRefusal(LocalDate day, LocalDate today, Set<LocalDate> taken) {
		if (day.isBefore(today) || day.isAfter(today.plusDays(OWN_DAY_AHEAD))) {
			return NOTE_DAY_RANGE;
		}
		return taken.contains(day) ? NOTE_DAY_TAKEN : null;
	}

	@Override
	public int runDue(String presentedKey) {
		if (serviceKey.isEmpty() || presentedKey == null || !MessageDigest.isEqual(serviceKey.getBytes(StandardCharsets.UTF_8), presentedKey.getBytes(StandardCharsets.UTF_8))) {
			throw new KarthiException(BaseError.SERVICE_KEY_REJECTED);
		}
		channelReports.countDue();
		LocalDate today = LocalDate.now(clock);
		if (LocalTime.now(clock).isBefore(RUN_FROM) || today.equals(settledDay)) {
			return 0;
		}
		IfWealthVideoIdeaDao.Run last = dao.findLastRun();
		if (stale(last)) {
			dao.expireRuns(RUN_STALE_SECONDS, NOTE_STALE);
		}
		IfWealthVideoIdeaDao.DayRuns runs = dao.countRunsOn(today);
		if (runs.failed() >= FAILED_RUNS_A_DAY || (runs.good() > 0 && last != null && RUN_DONE.equals(last.status()))) {
			// Nothing more to do today: the next ticks need no database read.
			settledDay = today;
			return 0;
		}
		boolean tooSoon = runs.lastAt() != null && Instant.now(clock).isBefore(runs.lastAt().plus(RETRY_AFTER));
		if (runs.good() > 0 || tooSoon) {
			return 0;
		}
		WealthConnectionEntity connection = agentConnection();
		return connection != null && start(connection) ? 1 : 0;
	}

	// A run still marked as going long after it started never finished.
	private boolean stale(IfWealthVideoIdeaDao.Run run) {
		return run != null && RUN_RUNNING.equals(run.status()) && Instant.now(clock).isAfter(run.startedAt().plusSeconds(RUN_STALE_SECONDS));
	}

	// The first free day after today on the days this format goes out.
	static LocalDate nextSlot(String format, LocalDate today, Set<LocalDate> taken) {
		Set<DayOfWeek> days = "short".equals(format) ? SHORT_DAYS : LONG_DAYS;
		for (int i = 1; i <= SLOT_SEARCH_DAYS; i++) {
			LocalDate day = today.plusDays(i);
			if (days.contains(day.getDayOfWeek()) && !taken.contains(day)) {
				return day;
			}
		}
		return null;
	}

	private boolean start(WealthConnectionEntity connection) {
		dao.expireRuns(RUN_STALE_SECONDS, NOTE_STALE);
		LocalDate today = LocalDate.now(clock);
		String runId = dao.startRun(today);
		if (runId == null) {
			return false;
		}
		String baseUrl = connection.getBaseUrl();
		String secret = cipher.decrypt(connection.getCredentialEnc());
		worker.execute(() -> run(runId, baseUrl, secret, today));
		return true;
	}

	// Runs behind the request: one agent call, each idea checked again here and measured, then the six strongest saved. A refusal is saved on the run as failed with a plain note.
	// YouTube is asked only when its key is saved; a YouTube failure never fails the run, it only leaves the trend to the news.
	void run(String runId, String baseUrl, String secret, LocalDate today) {
		int headlines = 0;
		try {
			dao.expireIdeas(today.minusDays(PROPOSED_DAYS));
			List<String> covered = dao.findCoveredTitles(today.minusDays(COVERED_DAYS), COVERED_MAX);
			VideoCheck check = videoCheck();
			ObjectNode request = mapper.createObjectNode();
			request.put("today", today.toString());
			request.put("max", CANDIDATES);
			ArrayNode titles = request.putArray("covered");
			covered.forEach(titles::add);
			JsonNode answer = agent.ideas(baseUrl, secret, request);
			headlines = Math.max(0, answer.path("headlines").asInt(0));
			Set<String> known = new HashSet<>();
			covered.forEach(title -> known.add(title.toLowerCase(Locale.ROOT)));
			List<VideoIdeaDto> measured = new ArrayList<>();
			for (JsonNode raw : answer.path("ideas")) {
				VideoIdeaDto idea = clean(raw);
				if (measured.size() < CANDIDATES && idea != null && known.add(idea.getTitle().toLowerCase(Locale.ROOT))) {
					List<String> keywords = keywords(raw);
					idea.setTrend(trend(raw.path("signals"), figures(check, keywords), keywords));
					measured.add(idea);
				}
			}
			// Most points first, then most views; equal ones keep the agent's order.
			List<VideoIdeaDto> best = measured.stream()
					.sorted(Comparator.comparingInt((VideoIdeaDto idea) -> idea.getTrend().getScore()).thenComparingLong(idea -> views(idea.getTrend())).reversed()).limit(IDEAS_PER_RUN).toList();
			best.forEach(idea -> dao.insertIdea(idea, today));
			dao.finishRun(runId, RUN_DONE, headlines, best.size(), runNote(best.size(), check, answer));
		} catch (AgentFailure failure) {
			LOGGER.warn("The AI agent did not gather video ideas: " + failure.getCode());
			dao.finishRun(runId, RUN_FAILED, headlines, 0, "The AI agent could not answer (" + cut(failure.getCode(), 60) + ").");
		} catch (RuntimeException e) {
			LOGGER.warn("The video ideas run stopped (" + e.getClass().getSimpleName() + ")");
			dao.finishRun(runId, RUN_FAILED, headlines, 0, "The run stopped (" + e.getClass().getSimpleName() + ").");
		}
	}

	// One run's use of YouTube. After a refused key, a used-up limit or three failed calls no further call is made; note says why, for the run's note.
	private static final class VideoCheck {

		private final String baseUrl;
		private final String key;
		private boolean stopped;
		private int failures;
		private String note = "";

		private VideoCheck(String baseUrl, String key) {
			this.baseUrl = baseUrl;
			this.key = key;
		}

		private void failed(RuntimeException e) {
			Code code = e instanceof ExternalApiException refusal ? refusal.code() : null;
			failures++;
			if (note.isEmpty()) {
				note = "YouTube check: " + (code == null ? "it stopped (" + e.getClass().getSimpleName() + ")" : e.getMessage()) + ".";
			}
			stopped = stopped || code == null || failures >= CHECK_FAILURES || code == Code.AUTH_REFUSED || code == Code.SLOW_DOWN || code == Code.CONFIG_ERROR;
		}
	}

	// What YouTube shows on an idea's topic in the last 30 days; top is its most watched video (null when there is none).
	private record Figures(int videos7, long views7, int videos30, int bigChannels30, YoutubeClient.Video top) {
	}

	// The run's YouTube access, or null when no key is saved and on. A key that cannot be read counts as none.
	private VideoCheck videoCheck() {
		try {
			WealthConnectionEntity row = usable(connectionDao.findAll(), WealthServiceConstants.YOUTUBE_PROVIDER);
			String key = row == null ? null : cipher.decrypt(row.getCredentialEnc());
			return blank(key) ? null : new VideoCheck(row.getBaseUrl(), key);
		} catch (RuntimeException e) {
			LOGGER.warn("The YouTube key could not be read (" + e.getClass().getSimpleName() + ")");
			return null;
		}
	}

	// The last 30 days of videos whose title holds one of the idea's phrases. Null when YouTube was not asked or one of its answers failed.
	private Figures figures(VideoCheck check, List<String> keywords) {
		if (check == null || check.stopped || keywords.isEmpty()) {
			return null;
		}
		try {
			Instant now = Instant.now(clock);
			List<String> ids = youtube.search(check.baseUrl, check.key, keywords.get(0), now.minus(TOPIC_DAYS, ChronoUnit.DAYS), TOPIC_RESULTS);
			List<YoutubeClient.Video> on = ids.isEmpty() ? List.of() : youtube.videos(check.baseUrl, check.key, ids).stream().filter(video -> holds(video.title(), keywords)).toList();
			Instant fresh = now.minus(FRESH_DAYS, ChronoUnit.DAYS);
			List<YoutubeClient.Video> week = on.stream().filter(video -> !video.publishedAt().isBefore(fresh)).toList();
			List<String> channels = on.stream().map(YoutubeClient.Video::channelId).filter(id -> !blank(id)).distinct().toList();
			Map<String, Long> subscribers = channels.isEmpty() ? Map.of() : youtube.subscribers(check.baseUrl, check.key, channels);
			int big = (int) channels.stream().filter(id -> subscribers.getOrDefault(id, 0L) >= BIG_CHANNEL).count();
			return new Figures(week.size(), week.stream().mapToLong(YoutubeClient.Video::views).sum(), on.size(), big, on.stream().max(Comparator.comparingLong(YoutubeClient.Video::views)).orElse(null));
		} catch (RuntimeException e) {
			check.failed(e);
			return null;
		}
	}

	// True when the title holds one of the phrases whole: its words next to each other, in that order; a plural counts as its singular.
	static boolean holds(String title, List<String> phrases) {
		List<String> words = wordsOf(title);
		return phrases.stream().map(VideoIdeaServiceImple::wordsOf).anyMatch(phrase -> !phrase.isEmpty()
				&& IntStream.rangeClosed(0, words.size() - phrase.size()).anyMatch(at -> IntStream.range(0, phrase.size()).allMatch(i -> same(words.get(at + i), phrase.get(i)))));
	}

	private static List<String> wordsOf(String value) {
		return value == null ? List.of() : Arrays.stream(value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim().split(" ")).filter(word -> !word.isEmpty()).toList();
	}

	// The title's word is the asked word, or its plural or singular.
	private static boolean same(String word, String asked) {
		return word.equals(asked) || !NOT_PLURAL.contains(asked + "s") && word.equals(asked + "s")
				|| asked.length() > 3 && asked.endsWith("s") && !NOT_PLURAL.contains(asked) && word.equals(asked.substring(0, asked.length() - 1));
	}

	// The idea's search phrases as the agent sends them (the typed search first): lowercase words only, three at most.
	private static List<String> keywords(JsonNode raw) {
		List<String> kept = new ArrayList<>();
		for (JsonNode node : raw.path("keywords")) {
			String phrase = node.isTextual() ? node.asText().trim().replaceAll(" +", " ") : "";
			if (kept.size() < KEYWORDS_MAX && KEYWORD.matcher(phrase).matches() && !kept.contains(phrase)) {
				kept.add(phrase);
			}
		}
		return kept;
	}

	// The idea's trend: the agent's news counts, bounded here, and YouTube's figures (null = not counted), with the level worked out from the fixed points.
	private static VideoIdeaTrendDto trend(JsonNode signals, Figures figures, List<String> keywords) {
		Integer stories = count(signals.path("stories"), STORIES_MAX);
		Integer storyDays = count(signals.path("storyDays"), STORY_DAYS_MAX);
		Integer topStories = count(signals.path("topStories"), TOP_STORIES_MAX);
		Integer deadlineDays = count(signals.path("deadlineDays"), DEADLINE_MAX);
		String search = "";
		for (JsonNode term : signals.path("trending")) {
			search = search.isEmpty() && term.isTextual() ? text(term.asText(), TERM_MAX) : search;
		}
		int score = (stories == null ? 0 : stories >= STORIES_HOT ? 2 : stories >= STORIES_WARM ? 1 : 0) + (topStories != null && topStories >= 1 ? 1 : 0) + (search.isEmpty() ? 0 : 1)
				+ (deadlineDays != null && deadlineDays <= DEADLINE_NEAR ? 1 : 0);
		VideoIdeaTrendDto trend = new VideoIdeaTrendDto();
		trend.setStories(stories);
		trend.setStoryDays(storyDays == null || storyDays < 1 ? STORY_DAYS_USUAL : storyDays);
		trend.setTopStories(topStories == null ? 0 : topStories);
		trend.setSearch(search);
		trend.setDeadlineDays(deadlineDays);
		trend.setKeywords(keywords);
		trend.setVideoData(figures != null);
		if (figures != null) {
			long watched = Math.max(figures.views7(), figures.top() == null ? 0 : figures.top().views());
			score += watched >= VIEWS_HOT ? VIEWS_HOT_POINTS : watched >= VIEWS_WARM ? 2 : watched >= VIEWS_SOME ? 1 : 0;
			trend.setVideos7(figures.videos7());
			trend.setViews7(figures.views7());
			trend.setVideos30(figures.videos30());
			trend.setBigChannels30(figures.bigChannels30());
			if (figures.top() != null) {
				trend.setTopVideoTitle(text(figures.top().title(), VIDEO_TITLE_MAX));
				trend.setTopVideoChannel(text(figures.top().channel(), CHANNEL_MAX));
				trend.setTopVideoUrl(VIDEO_LINK + figures.top().id());
				trend.setTopVideoViews(figures.top().views());
			}
		}
		trend.setScore(score);
		trend.setLevel(score >= (figures == null ? LEVEL_HIGH_NEWS : LEVEL_HIGH) ? "high" : score >= LEVEL_MEDIUM ? "medium" : "low");
		return trend;
	}

	// The views a trend rests on: the week's videos together or the month's most watched one, whichever is more; 0 without YouTube.
	private static long views(VideoIdeaTrendDto trend) {
		return Math.max(trend.getViews7() == null ? 0 : trend.getViews7(), trend.getTopVideoViews() == null ? 0 : trend.getTopVideoViews());
	}

	// A count of the agent's answer: null when it is not a whole number of 0 or more; never more than max.
	private static Integer count(JsonNode node, int max) {
		return node.isIntegralNumber() && node.asLong() >= 0 ? (int) Math.min(max, node.asLong()) : null;
	}

	// What the run's line says: that nothing new was found, that the agent read no search phrase (it says 0), and why YouTube was not counted.
	private static String runNote(int kept, VideoCheck check, JsonNode answer) {
		JsonNode phrases = answer.path("feeds").path("phrases");
		String searches = phrases.isIntegralNumber() && phrases.asLong() == 0 ? NOTE_NO_SEARCHES + " " : "";
		return cut(((kept == 0 ? emptyNote(answer) + " " : "") + searches + (check == null ? "" : check.note)).trim(), NOTE_MAX);
	}

	// Why a run kept nothing, from the agent's counts; an agent that sends no counts gets the plain line.
	private static String emptyNote(JsonNode answer) {
		if (!answer.path("sent").isIntegralNumber()) {
			return "No new topic today.";
		}
		int sent = count(answer.path("sent"));
		String asks = count(answer.path("asks")) > 1 ? " (asked twice)" : "";
		if (sent == 0) {
			return "The AI sent no ideas" + asks + ".";
		}
		JsonNode dropped = answer.path("dropped");
		List<String> why = new ArrayList<>();
		addReason(why, count(dropped.path("repeated")), "on a topic already listed");
		addReason(why, count(dropped.path("ungrounded")), "not answering a search");
		addReason(why, count(dropped.path("unsafe")), "promising a return or giving a tip");
		addReason(why, count(dropped.path("unreadable")), "incomplete");
		return "The AI sent " + sent + (sent == 1 ? " idea" : " ideas") + asks + " and none could be used" + (why.isEmpty() ? "" : ": " + String.join(", ", why)) + "." + rejectedNote(answer.path("rejected"));
	}

	// The first titles that answered no search, each with the search the AI named: two at most, shortened so that the note stays in its column.
	private static String rejectedNote(JsonNode rejected) {
		List<String> shown = new ArrayList<>();
		for (JsonNode one : rejected) {
			String title = text(one.path("title").asText(""), REJECTED_TITLE_MAX);
			String search = text(one.path("search").asText(""), REJECTED_SEARCH_MAX);
			if (shown.size() < REJECTED_MAX && !title.isEmpty()) {
				shown.add("\"" + title + "\" (" + (search.isEmpty() ? "no search named" : "for: " + search) + ")");
			}
		}
		return shown.isEmpty() ? "" : " Not used: " + String.join("; ", shown) + ".";
	}

	private static void addReason(List<String> why, int count, String reason) {
		if (count > 0) {
			why.add(count + " " + reason);
		}
	}

	private static int count(JsonNode value) {
		return Math.min(SENT_MAX, Math.max(0, value.asInt(0)));
	}

	// One idea of the agent's answer as it is stored: text cut to size, known values only, and at least one source. Null when it cannot be used.
	private static VideoIdeaDto clean(JsonNode raw) {
		String title = text(raw.path("title").asText(""), TITLE_MAX);
		String angle = text(raw.path("angle").asText(""), ANGLE_MAX);
		List<VideoIdeaSourceDto> sources = new ArrayList<>();
		for (JsonNode node : raw.path("sources")) {
			String kind = node.path("kind").asText("");
			String sourceTitle = text(node.path("title").asText(""), SOURCE_TEXT_MAX);
			String url = node.path("url").asText("").trim();
			boolean video = SOURCE_VIDEO.equals(kind);
			// A headline needs an https link, a video its YouTube link, a typed search its YouTube result page; a date or a trending search may have none.
			boolean linked = video ? VIDEO_URL.matcher(url).matches() : SOURCE_SUGGEST.equals(kind) ? RESULTS_URL.matcher(url).matches() : url.isEmpty() ? !SOURCE_NEWS.equals(kind) : url.startsWith("https://");
			if (sources.size() == SOURCES_MAX || !SOURCE_KINDS.contains(kind) || sourceTitle.isEmpty() || url.length() > SOURCE_URL_MAX || !linked) {
				continue;
			}
			VideoIdeaSourceDto source = new VideoIdeaSourceDto();
			source.setKind(kind);
			source.setTitle(sourceTitle);
			source.setPublisher(text(node.path("publisher").asText(""), 80));
			source.setUrl(url);
			source.setDate(day(node.path("date").asText("")));
			JsonNode views = node.path("views");
			source.setViews(video && views.isIntegralNumber() && views.asLong() >= 0 ? Long.valueOf(views.asLong()) : null);
			sources.add(source);
		}
		if (title.isEmpty() || angle.isEmpty() || sources.isEmpty()) {
			return null;
		}
		String format = raw.path("format").asText("");
		String urgency = raw.path("urgency").asText("");
		VideoIdeaDto idea = new VideoIdeaDto();
		idea.setTitle(title);
		idea.setAngle(angle);
		idea.setWhyNow(text(raw.path("whyNow").asText(""), WHY_MAX));
		idea.setFormat(FORMATS.contains(format) ? format : "long");
		idea.setUrgency(URGENCIES.contains(urgency) ? urgency : "this_month");
		idea.setSources(sources);
		return idea;
	}

	private VideoIdeasDto read(String note) {
		VideoIdeasDto view = new VideoIdeasDto();
		LocalDate today = LocalDate.now(clock);
		List<WealthConnectionEntity> connections = connectionDao.findAll();
		view.setAgentReady(usable(connections, WealthServiceConstants.AI_AGENT_PROVIDER) != null);
		view.setYoutubeReady(usable(connections, WealthServiceConstants.YOUTUBE_PROVIDER) != null);
		view.setToday(today.toString());
		view.setIdeas(dao.findIdeas(today.minusDays(LIST_DAYS), LIST_MAX));
		IfWealthVideoIdeaDao.Run last = dao.findLastRun();
		if (last != null) {
			boolean stale = stale(last);
			view.setRunning(RUN_RUNNING.equals(last.status()) && !stale);
			view.setLastRunStatus(stale ? RUN_FAILED : last.status());
			view.setLastRunNote(stale ? NOTE_STALE : cut(last.note() == null ? "" : last.note(), NOTE_MAX));
			view.setLastRunHeadlines(last.headlines());
			view.setLastRunKept(last.kept());
			view.setLastRunAt(DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(last.startedAt().atZone(clock.getZone())));
		}
		view.setReports(channelReports.reports());
		view.setNote(note);
		return view;
	}

	private WealthConnectionEntity agentConnection() {
		return usable(connectionDao.findAll(), WealthServiceConstants.AI_AGENT_PROVIDER);
	}

	// The provider's row when it is on and has a key and an address; null otherwise.
	private static WealthConnectionEntity usable(List<WealthConnectionEntity> rows, String provider) {
		return rows.stream().filter(row -> provider.equals(row.getProvider()) && row.isEnabled() && !blank(row.getCredentialEnc()) && !blank(row.getBaseUrl())).findFirst().orElse(null);
	}

	private static String day(String value) {
		try {
			return value == null || value.length() < 10 ? "" : LocalDate.parse(value.substring(0, 10)).toString();
		} catch (DateTimeParseException e) {
			return "";
		}
	}

	private static String text(String value, int max) {
		return value == null ? "" : cut(value.replaceAll("<[^>]*>", " ").replaceAll("\\p{Cntrl}", " ").replaceAll("\\s+", " ").trim(), max);
	}

	private static String cut(String value, int max) {
		return value.length() > max ? value.substring(0, max) : value;
	}

	private static boolean blank(String value) {
		return value == null || value.isBlank();
	}
}
