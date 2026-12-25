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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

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
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.VideoIdeasAgentClient;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.bss.serviceinterface.IfVideoIdeaService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.videoideas.VideoIdeaDecisionDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaSourceDto;
import com.wealth.common.model.dto.videoideas.VideoIdeasDto;

// Video ideas: the AI agent searches the week's money news and proposes topics; this service stores the checked ones, the owner's own ideas and the owner's decisions.
// Only a day, a count and earlier titles are sent to the agent. Nothing here builds or uploads a video.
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
	private static final String DECISION_PLAN = "plan";
	private static final int OWN_DAY_AHEAD = 365;
	private static final LocalTime RUN_FROM = LocalTime.of(7, 0);
	private static final int FAILED_RUNS_A_DAY = 3;
	private static final Duration RETRY_AFTER = Duration.ofMinutes(30);
	private static final int RUN_STALE_SECONDS = 600;
	private static final int IDEAS_PER_RUN = 6;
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
	private static final Set<String> SOURCE_KINDS = Set.of("news", "date");
	// Long videos on Tuesday and Friday, shorts the day after.
	private static final Set<DayOfWeek> LONG_DAYS = Set.of(DayOfWeek.TUESDAY, DayOfWeek.FRIDAY);
	private static final Set<DayOfWeek> SHORT_DAYS = Set.of(DayOfWeek.WEDNESDAY, DayOfWeek.SATURDAY);

	private final ObjectMapper mapper = new ObjectMapper();
	private final IfWealthVideoIdeaDao dao;
	private final IfWealthConnectionDao connectionDao;
	private final SettingsCipher cipher;
	private final VideoIdeasAgentClient agent;
	private final IfRequestContextService requestContextService;
	private final String serviceKey;
	private final Clock clock;
	private final Executor worker;
	private volatile LocalDate settledDay;

	@Autowired
	public VideoIdeaServiceImple(IfWealthVideoIdeaDao dao, IfWealthConnectionDao connectionDao, SettingsCipher cipher, VideoIdeasAgentClient agent, IfRequestContextService requestContextService,
			@Value("${WEALTH_SERVICE_KEY:}") String serviceKey) {
		this(dao, connectionDao, cipher, agent, requestContextService, serviceKey, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)), Executors.newSingleThreadExecutor(runnable -> {
			Thread thread = new Thread(runnable, "video-ideas");
			thread.setDaemon(true);
			return thread;
		}));
	}

	VideoIdeaServiceImple(IfWealthVideoIdeaDao dao, IfWealthConnectionDao connectionDao, SettingsCipher cipher, VideoIdeasAgentClient agent, IfRequestContextService requestContextService, String serviceKey,
			Clock clock, Executor worker) {
		this.dao = dao;
		this.connectionDao = connectionDao;
		this.cipher = cipher;
		this.agent = agent;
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

	// Runs behind the request: one agent call, each idea checked again here, then saved. A refusal is saved on the run as failed with a plain note.
	void run(String runId, String baseUrl, String secret, LocalDate today) {
		int headlines = 0;
		try {
			dao.expireIdeas(today.minusDays(PROPOSED_DAYS));
			List<String> covered = dao.findCoveredTitles(today.minusDays(COVERED_DAYS), COVERED_MAX);
			ObjectNode request = mapper.createObjectNode();
			request.put("today", today.toString());
			request.put("max", IDEAS_PER_RUN);
			ArrayNode titles = request.putArray("covered");
			covered.forEach(titles::add);
			JsonNode answer = agent.ideas(baseUrl, secret, request);
			headlines = Math.max(0, answer.path("headlines").asInt(0));
			Set<String> known = new HashSet<>();
			covered.forEach(title -> known.add(title.toLowerCase(Locale.ROOT)));
			int kept = 0;
			for (JsonNode raw : answer.path("ideas")) {
				VideoIdeaDto idea = clean(raw);
				if (kept < IDEAS_PER_RUN && idea != null && known.add(idea.getTitle().toLowerCase(Locale.ROOT))) {
					dao.insertIdea(idea, today);
					kept++;
				}
			}
			dao.finishRun(runId, RUN_DONE, headlines, kept, kept == 0 ? "No new topic today." : "");
		} catch (AgentFailure failure) {
			LOGGER.warn("The AI agent did not gather video ideas: " + failure.getCode());
			dao.finishRun(runId, RUN_FAILED, headlines, 0, "The AI agent could not answer (" + cut(failure.getCode(), 60) + ").");
		} catch (RuntimeException e) {
			LOGGER.warn("The video ideas run stopped (" + e.getClass().getSimpleName() + ")");
			dao.finishRun(runId, RUN_FAILED, headlines, 0, "The run stopped (" + e.getClass().getSimpleName() + ").");
		}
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
			if (sources.size() == SOURCES_MAX || !SOURCE_KINDS.contains(kind) || sourceTitle.isEmpty() || url.length() > SOURCE_URL_MAX || (url.isEmpty() ? "news".equals(kind) : !url.startsWith("https://"))) {
				continue;
			}
			VideoIdeaSourceDto source = new VideoIdeaSourceDto();
			source.setKind(kind);
			source.setTitle(sourceTitle);
			source.setPublisher(text(node.path("publisher").asText(""), 80));
			source.setUrl(url);
			source.setDate(day(node.path("date").asText("")));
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
		view.setAgentReady(agentConnection() != null);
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
		view.setNote(note);
		return view;
	}

	private WealthConnectionEntity agentConnection() {
		return connectionDao.findAll().stream().filter(row -> WealthServiceConstants.AI_AGENT_PROVIDER.equals(row.getProvider()) && row.isEnabled() && !blank(row.getCredentialEnc())
				&& !blank(row.getBaseUrl())).findFirst().orElse(null);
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
