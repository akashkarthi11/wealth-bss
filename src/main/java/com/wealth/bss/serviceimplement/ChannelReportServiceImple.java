package com.wealth.bss.serviceimplement;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthChannelCountDao;
import com.wealth.bss.common.model.dao.IfWealthChannelCountDao.Count;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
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

	private final IfWealthChannelCountDao dao;
	private final IfWealthVideoChannelDao channelDao;
	private final IfWealthConnectionDao connectionDao;
	private final SettingsCipher cipher;
	private final YoutubeClient youtube;
	private final Clock clock;
	private final Executor worker;
	private volatile Instant nextCount = Instant.EPOCH;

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
