package com.wealth.bss.serviceimplement;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.wealth.bss.common.model.dao.IfWealthChannelCountDao;
import com.wealth.bss.common.model.dao.IfWealthChannelCountDao.Count;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao.NumbersSignin;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.YoutubeClient;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfChannelReportService;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.videoideas.ChannelCountDto;
import com.wealth.common.model.dto.videoideas.ChannelReportDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;

@Service
public class ChannelReportServiceImple implements IfChannelReportService {

	private static final KarthiLogger LOGGER = new KarthiLogger(ChannelReportServiceImple.class);
	private static final String YOUTUBE = "youtube";
	private static final String BLOG = "blog";
	private static final int WEEK = 7;
	// One count costs two of YouTube's 10,000 free units a day.
	private static final Duration COUNT_EVERY = Duration.ofHours(3);
	private static final Duration RETRY_AFTER = Duration.ofMinutes(30);
	private static final Duration LATE_AFTER = Duration.ofHours(27);
	private static final Pattern YOUTUBE_CHANNEL_ID = Pattern.compile("^UC[A-Za-z0-9_-]{22}$");
	// The search phrases and origins are read once a day from this time on in India, after the laptop's own report of 21:00.
	static final LocalTime LISTS_FROM = LocalTime.of(21, 30);
	// "Since the channel began", as the laptop's report asks: a day before YouTube itself.
	static final LocalDate LISTS_SINCE = LocalDate.of(2005, 2, 14);
	static final int SEARCH_ROWS = 10;
	private static final int LIST_LINES = 5;
	private static final int LABEL_MAX = 80;
	// What a label may hold: letters of any language, digits, a space and a few signs (\u20B9 is the rupee sign).
	private static final Pattern NOT_LABEL = Pattern.compile("[^\\p{L}\\p{M}\\p{N} .,&%\u20B9|()+\\-]");
	private static final Pattern SPACES = Pattern.compile(" +");
	// YouTube's kinds of origin in the report's own words; a kind not listed is shown in small letters.
	private static final Map<String, String> ORIGIN_NAMES = Map.ofEntries(Map.entry("YT_SEARCH", "YouTube search"), Map.entry("RELATED_VIDEO", "Suggested videos"), Map.entry("EXT_URL", "Blog and other sites"),
			Map.entry("YT_CHANNEL", "Channel page"), Map.entry("SUBSCRIBER", "YouTube home"), Map.entry("PLAYLIST", "Playlists"), Map.entry("SHORTS", "Shorts"), Map.entry("NOTIFICATION", "Notifications"),
			Map.entry("YT_OTHER_PAGE", "Other YouTube pages"), Map.entry("NO_LINK_OTHER", "Direct or unknown"), Map.entry("END_SCREEN", "End screens"));
	private static final ObjectMapper JSON = new ObjectMapper();

	private final IfWealthChannelCountDao dao;
	private final IfWealthVideoChannelDao channelDao;
	private final IfWealthConnectionDao connectionDao;
	private final SettingsCipher cipher;
	private final YoutubeClient youtube;
	private final Clock clock;
	private final Executor worker;
	private volatile Instant nextCount = Instant.EPOCH;
	private volatile LocalDate listsDay;
	private volatile Instant nextLists = Instant.EPOCH;

	@Autowired
	public ChannelReportServiceImple(IfWealthChannelCountDao dao, IfWealthVideoChannelDao channelDao, IfWealthConnectionDao connectionDao, SettingsCipher cipher, YoutubeClient youtube) {
		this(dao, channelDao, connectionDao, cipher, youtube, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)), Executors.newSingleThreadExecutor(runnable -> {
			Thread thread = new Thread(runnable, "channel-report");
			thread.setDaemon(true);
			return thread;
		}));
	}

	ChannelReportServiceImple(IfWealthChannelCountDao dao, IfWealthVideoChannelDao channelDao, IfWealthConnectionDao connectionDao, SettingsCipher cipher, YoutubeClient youtube, Clock clock, Executor worker) {
		this.dao = dao;
		this.channelDao = channelDao;
		this.connectionDao = connectionDao;
		this.cipher = cipher;
		this.youtube = youtube;
		this.clock = clock;
		this.worker = worker;
	}

	@Override
	public List<ChannelReportDto> reports(String channelId) {
		// Every count from the first day on: the report shows the growth since the start.
		List<Count> counts = dao.findSince(channelId, LocalDate.EPOCH);
		List<ChannelReportDto> reports = new ArrayList<>();
		for (String source : List.of(YOUTUBE, BLOG)) {
			List<Count> own = counts.stream().filter(count -> source.equals(count.source())).toList();
			if (!own.isEmpty()) {
				reports.add(report(own));
			}
		}
		return reports;
	}

	// One source's report from its counts, oldest first.
	private ChannelReportDto report(List<Count> counts) {
		Count last = counts.get(counts.size() - 1);
		ChannelReportDto report = new ChannelReportDto();
		report.setSource(last.source());
		report.setCountedAt(DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(last.countedAt().atZone(clock.getZone())));
		report.setLate(Instant.now(clock).isAfter(last.countedAt().plus(LATE_AFTER)));
		report.setItems(last.items());
		report.setViews(last.views());
		report.setViews7(week(counts, LocalDate.now(clock).minusDays(WEEK)));
		report.setLikes(last.likes());
		report.setComments(last.comments());
		report.setSubscribers(newest(counts, Count::subscribers));
		report.setGoogleClicks(last.googleClicks());
		report.setGoogleShown(last.googleShown());
		report.setSearches(newest(counts, Count::searches));
		report.setOrigins(newest(counts, Count::origins));
		List<ChannelCountDto> days = new ArrayList<>();
		for (int i = 1; i < counts.size(); i++) {
			Count before = counts.get(i - 1);
			Count after = counts.get(i);
			days.add(new ChannelCountDto(after.day().toString(), gained(before, after), Math.max(0, after.items() - before.items())));
		}
		report.setDays(days);
		return report;
	}

	// Views since the last count made on or before the day given. With no count that old, all views: counting began in the week the channel and the blog did.
	private static long week(List<Count> counts, LocalDate from) {
		Count last = counts.get(counts.size() - 1);
		return counts.stream().filter(count -> !count.day().isAfter(from)).reduce((first, second) -> second).map(before -> gained(before, last)).orElse(last.views());
	}

	// YouTube sometimes takes views back; a day never shows less than 0.
	private static long gained(Count before, Count after) {
		return Math.max(0, after.views() - before.views());
	}

	// A figure or list of the newest count that has one.
	private static <T> T newest(List<Count> counts, Function<Count, T> part) {
		return counts.stream().map(part).filter(Objects::nonNull).reduce((first, second) -> second).orElse(null);
	}

	@Override
	public void countDue() {
		Instant now = Instant.now(clock);
		if (now.isBefore(nextCount)) {
			return;
		}
		// Set before the work starts, so the next tick does not start a second count.
		nextCount = now.plus(COUNT_EVERY);
		worker.execute(this::count);
	}

	@Override
	public void listsDue() {
		Instant now = Instant.now(clock);
		LocalDate today = LocalDate.now(clock);
		if (LocalTime.now(clock).isBefore(LISTS_FROM) || today.equals(listsDay) || now.isBefore(nextLists)) {
			return;
		}
		// Set before the work starts, so the next tick does not start a second read.
		listsDay = today;
		worker.execute(() -> lists(today));
	}

	// Every channel by itself: one that fails does not stop the others. When Google was slow or away, all are read again later the same evening.
	private void lists(LocalDate today) {
		boolean again = false;
		try {
			if (!cipher.isConfigured()) {
				return;
			}
			for (NumbersSignin one : channelDao.findNumbersSignins()) {
				try {
					lists(one, today);
				} catch (ExternalApiException e) {
					again = again || e.code() == Code.SLOW_DOWN || e.code() == Code.TIMEOUT || e.code() == Code.UNREACHABLE || e.code() == Code.REMOTE_ERROR;
					LOGGER.warn("A channel's YouTube search phrases and origins could not be read (" + e.code() + " " + e.httpStatus() + ")");
				} catch (RuntimeException e) {
					again = true;
					LOGGER.warn("A channel's YouTube search phrases and origins could not be saved (" + e.getClass().getSimpleName() + ")");
				}
			}
		} catch (RuntimeException e) {
			again = true;
			LOGGER.warn("The YouTube search phrases and origins could not be read (" + e.getClass().getSimpleName() + ")");
		}
		if (again) {
			listsDay = null;
			nextLists = Instant.now(clock).plus(RETRY_AFTER);
		}
	}

	// One channel: a token from the numbers part of its sign-in (its own part when it has one, else the one sign-in), the two lists, saved on its newest count.
	private void lists(NumbersSignin one, LocalDate today) {
		JsonNode signin = signin(cipher.decrypt(one.stored()));
		if (signin == null) {
			LOGGER.warn("A channel's YouTube sign-in cannot be read on this server, so its numbers were not read");
			return;
		}
		String own = signin.path(VideoChannelServiceImple.NUMBERS_TOKEN).asText("");
		boolean separate = !own.isBlank();
		YoutubeClient.Access access;
		try {
			access = youtube.access(signin.path("clientId").asText(""), signin.path("clientSecret").asText(""), separate ? own : signin.path("refreshToken").asText(""));
		} catch (ExternalApiException e) {
			if (e.code() != Code.AUTH_REFUSED) {
				throw e;
			}
			// Google says this part is over. A numbers part of its own takes only the word "numbers" away; the one sign-in for everything has ended.
			if (separate) {
				channelDao.saveSigninRights(one.channelId(), withoutNumbers(one.rights()));
			} else {
				channelDao.saveSigninCheck(one.channelId(), VideoChannelServiceImple.SIGNIN_ENDED, null);
			}
			LOGGER.warn("Google no longer accepts a channel's sign-in for the numbers");
			return;
		}
		List<YoutubeClient.Line> searches = youtube.searchTerms(access.token(), one.youtubeChannelId(), LISTS_SINCE, today, SEARCH_ROWS);
		List<YoutubeClient.Line> origins = youtube.origins(access.token(), one.youtubeChannelId(), LISTS_SINCE, today);
		dao.saveYoutubeLists(one.channelId(), json(top(searches, ChannelReportServiceImple::words)), json(top(origins, ChannelReportServiceImple::origin)));
	}

	// The kept sign-in as JSON when it names its Google client; null when it cannot be read.
	private static JsonNode signin(String plain) {
		try {
			JsonNode node = plain == null ? null : JSON.readTree(plain);
			return node != null && !node.path("clientId").asText("").isBlank() && !node.path("clientSecret").asText("").isBlank() ? node : null;
		} catch (JsonProcessingException e) {
			return null;
		}
	}

	private static String withoutNumbers(String rights) {
		return String.join(" ", List.of((rights == null ? "" : rights).trim().split("\\s+")).stream().filter(word -> !word.isEmpty() && !VideoChannelServiceImple.RIGHT_NUMBERS.equals(word)).toList());
	}

	// The lines with views, most first, at most five, as the laptop's report listed them.
	private static List<ChannelCountDto> top(List<YoutubeClient.Line> lines, UnaryOperator<String> name) {
		return lines.stream().map(line -> new ChannelCountDto(name.apply(line.name()), line.views())).filter(one -> !one.getLabel().isEmpty() && one.getCount() > 0)
				.sorted(Comparator.comparingLong(ChannelCountDto::getCount).reversed()).limit(LIST_LINES).toList();
	}

	// A phrase as one short line: signs outside the allowed ones become a space.
	static String words(String text) {
		String clean = SPACES.matcher(NOT_LABEL.matcher(text == null ? "" : text).replaceAll(" ")).replaceAll(" ").trim();
		if (clean.length() <= LABEL_MAX) {
			return clean;
		}
		return clean.substring(0, Character.isHighSurrogate(clean.charAt(LABEL_MAX - 1)) ? LABEL_MAX - 1 : LABEL_MAX);
	}

	static String origin(String kind) {
		String known = ORIGIN_NAMES.get(kind);
		return known != null ? known : words((kind == null ? "" : kind).toLowerCase(Locale.ROOT).replace('_', ' '));
	}

	// The list as stored: label and count of each line.
	private static String json(List<ChannelCountDto> lines) {
		ArrayNode list = JSON.createArrayNode();
		lines.forEach(line -> list.addObject().put("label", line.getLabel()).put("count", line.getCount()));
		return list.toString();
	}

	// The channel's subscribers; null when YouTube does not say, so the other totals are still saved.
	private Long subscribers(String baseUrl, String key, String channelId) {
		try {
			return youtube.subscribers(baseUrl, key, List.of(channelId)).get(channelId);
		} catch (RuntimeException e) {
			LOGGER.warn("The YouTube subscribers could not be counted (" + e.getClass().getSimpleName() + ")");
			return null;
		}
	}

	private void count() {
		try {
			WealthConnectionEntity row = connectionDao.findAll().stream().filter(one -> WealthServiceConstants.YOUTUBE_PROVIDER.equals(one.getProvider()) && one.isEnabled()).findFirst().orElse(null);
			String key = row == null || row.getCredentialEnc() == null || row.getCredentialEnc().isBlank() ? null : cipher.decrypt(row.getCredentialEnc());
			if (key == null || key.isBlank()) {
				return;
			}
			for (VideoChannelDto channel : channelDao.findActive()) {
				count(row.getBaseUrl(), key, channel);
			}
		} catch (RuntimeException e) {
			nextCount = Instant.now(clock).plus(RETRY_AFTER);
			LOGGER.warn("The YouTube views could not be counted (" + e.getClass().getSimpleName() + ")");
		}
	}

	// One channel's public videos added up and saved for today.
	private void count(String baseUrl, String key, VideoChannelDto channel) {
		List<String> ids = dao.findPublicVideoIds(channel.getId());
		if (ids.isEmpty()) {
			return;
		}
		YoutubeClient.Totals totals = youtube.totals(baseUrl, key, ids);
		// No video at all in the answer is no count: it would show a drop to 0.
		if (totals.videos() == 0) {
			return;
		}
		dao.saveYoutube(channel.getId(), LocalDate.now(clock), totals.videos(), totals.views(), totals.likes(), totals.comments(), subscribers(baseUrl, key, totals.channelId()));
		keepYoutubeId(channel, totals.channelId());
	}

	// A channel without its YouTube id gets the one its videos name. A failure (the id is another channel's) is logged and the count stays.
	private void keepYoutubeId(VideoChannelDto channel, String youtubeId) {
		boolean has = channel.getYoutubeChannelId() != null && !channel.getYoutubeChannelId().isBlank();
		if (has || youtubeId == null || !YOUTUBE_CHANNEL_ID.matcher(youtubeId).matches()) {
			return;
		}
		try {
			channelDao.saveYoutubeChannelId(channel.getId(), youtubeId);
		} catch (RuntimeException e) {
			LOGGER.warn("The channel's YouTube id could not be saved (" + e.getClass().getSimpleName() + ")");
		}
	}
}
