package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthChannelCountDao;
import com.wealth.bss.common.model.dao.IfWealthChannelCountDao.Count;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.YoutubeClient;
import com.wealth.bss.config.YoutubeClient.Totals;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.model.dto.videoideas.ChannelCountDto;
import com.wealth.common.model.dto.videoideas.ChannelReportDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;

class ChannelReportServiceImpleTest {

	private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
	// Wednesday 6 January 2027, 21:00 in India.
	private static final Instant NOW = Instant.parse("2027-01-06T15:30:00Z");
	private static final LocalDate TODAY = LocalDate.of(2027, 1, 6);
	private static final String TUBE = "https://www.googleapis.com";
	private static final List<String> IDS = List.of("TZVoQ9mnOrU");

	private static final String CH = "22222222-2222-2222-2222-222222222222";
	private static final String CH2 = "33333333-3333-3333-3333-333333333333";
	private static final String TUBE_ID = "UCabcdefghijklmnopqrstuv";

	private IfWealthChannelCountDao dao;
	private IfWealthVideoChannelDao channels;
	private IfWealthConnectionDao connections;
	private YoutubeClient youtube;
	private Clock clock;
	private ChannelReportServiceImple service;

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthChannelCountDao.class);
		channels = mock(IfWealthVideoChannelDao.class);
		when(channels.findActive()).thenReturn(List.of(channel(CH, null)));
		connections = mock(IfWealthConnectionDao.class);
		youtube = mock(YoutubeClient.class);
		clock = mock(Clock.class);
		when(clock.getZone()).thenReturn(INDIA);
		when(clock.instant()).thenReturn(NOW);
		SettingsCipher cipher = mock(SettingsCipher.class);
		when(cipher.decrypt("enc")).thenReturn("key");
		WealthConnectionEntity row = new WealthConnectionEntity();
		row.setProvider(WealthServiceConstants.YOUTUBE_PROVIDER);
		row.setEnabled(true);
		row.setCredentialEnc("enc");
		row.setBaseUrl(TUBE);
		when(connections.findAll()).thenReturn(List.of(row));
		when(dao.findPublicVideoIds(CH)).thenReturn(IDS);
		service = new ChannelReportServiceImple(dao, channels, connections, cipher, youtube, clock, Runnable::run);
	}

	private static VideoChannelDto channel(String id, String youtubeId) {
		VideoChannelDto channel = new VideoChannelDto();
		channel.setId(id);
		channel.setYoutubeChannelId(youtubeId);
		return channel;
	}

	private static Count count(String source, int daysAgo, long views, List<ChannelCountDto> searches) {
		return new Count(source, TODAY.minusDays(daysAgo), 2, views, 3L, null, daysAgo == 1 ? 7L : null, null, null, searches, null, NOW.minusSeconds(86_400L * daysAgo));
	}

	@Test
	void eachDayShowsWhatItAddedAndTheWeekStartsSevenDaysBack() {
		when(dao.findSince(CH, LocalDate.EPOCH)).thenReturn(List.of(count("blog", 0, 51, null), count("youtube", 9, 19, null), count("youtube", 7, 40, List.of(new ChannelCountDto("itr", 4))),
				count("youtube", 1, 100, null), count("youtube", 0, 95, null)));
		List<ChannelReportDto> reports = service.reports(CH);
		assertEquals(List.of("youtube", "blog"), reports.stream().map(ChannelReportDto::getSource).toList());
		ChannelReportDto tube = reports.get(0);
		assertEquals(95, tube.getViews());
		// Not known in the newest count: the last known number stays.
		assertEquals(7L, tube.getSubscribers());
		assertEquals(55, tube.getViews7());
		assertEquals(List.of("2026-12-30=21", "2027-01-05=60", "2027-01-06=0"), tube.getDays().stream().map(day -> day.getLabel() + "=" + day.getCount()).toList());
		assertEquals("itr", tube.getSearches().get(0).getLabel());
		assertTrue(tube.getOrigins().isEmpty());
		assertEquals("2027-01-06T21:00:00+05:30", tube.getCountedAt());
		assertFalse(tube.isLate());
		// The blog's first count: no day to compare with, so the week is everything.
		assertEquals(51, reports.get(1).getViews7());
		assertTrue(reports.get(1).getDays().isEmpty());
	}

	@Test
	void aDaySaysHowManyVideosCameOutAndOneTakenDownIsNotCounted() {
		when(dao.findSince(any(), any())).thenReturn(List.of(items(3, 0), items(2, 2), items(1, 1), items(0, 4)));
		assertEquals(List.of(2, 0, 3), service.reports(CH).get(0).getDays().stream().map(ChannelCountDto::getItems).toList());
	}

	private static Count items(int daysAgo, int items) {
		return new Count("youtube", TODAY.minusDays(daysAgo), items, 10, null, null, null, null, null, null, null, NOW);
	}

	@Test
	void anOldCountIsLateAndNoCountIsNoReport() {
		when(dao.findSince(any(), any())).thenReturn(List.of(count("blog", 2, 51, null)));
		assertTrue(service.reports(CH).get(0).isLate());
		when(dao.findSince(any(), any())).thenReturn(List.of());
		assertTrue(service.reports(CH).isEmpty());
	}

	@Test
	void countsOnceEveryThreeHours() {
		when(youtube.totals(TUBE, "key", IDS)).thenReturn(new Totals(1, 19, 0, 1, "UC1"));
		when(youtube.subscribers(TUBE, "key", List.of("UC1"))).thenReturn(Map.of("UC1", 4L));
		service.countDue();
		service.countDue();
		verify(dao, times(1)).saveYoutube(CH, TODAY, 1, 19, 0, 1, 4L);
		when(clock.instant()).thenReturn(NOW.plusSeconds(3 * 3600));
		service.countDue();
		verify(youtube, times(2)).totals(TUBE, "key", IDS);
	}

	@Test
	void theTotalsAreSavedWhenTheSubscribersAreNotKnown() {
		when(youtube.totals(TUBE, "key", IDS)).thenReturn(new Totals(1, 19, 0, 1, "UC1"));
		when(youtube.subscribers(any(), any(), any())).thenThrow(new ExternalApiException(Code.SLOW_DOWN, "used up"));
		service.countDue();
		verify(dao).saveYoutube(CH, TODAY, 1, 19, 0, 1, null);
	}

	@Test
	void aFailureIsTriedAgainAfterHalfAnHourAndSavesNothing() {
		when(youtube.totals(any(), any(), any())).thenThrow(new ExternalApiException(Code.SLOW_DOWN, "used up")).thenReturn(new Totals(0, 0, 0, 0, ""));
		service.countDue();
		when(clock.instant()).thenReturn(NOW.plusSeconds(29 * 60));
		service.countDue();
		verify(youtube, times(1)).totals(any(), any(), any());
		when(clock.instant()).thenReturn(NOW.plusSeconds(31 * 60));
		service.countDue();
		verify(youtube, times(2)).totals(any(), any(), any());
		verify(dao, never()).saveYoutube(any(), any(), anyInt(), anyLong(), anyLong(), anyLong(), any());
	}

	@Test
	void withoutAKeyYoutubeIsNotAsked() {
		when(connections.findAll()).thenReturn(List.of());
		service.countDue();
		verifyNoInteractions(youtube);
	}

	@Test
	void everyActiveChannelIsCountedFromItsOwnVideos() {
		when(channels.findActive()).thenReturn(List.of(channel(CH, TUBE_ID), channel(CH2, null), channel("no-videos", null)));
		List<String> others = List.of("oWhOSadUxR4", "r6hPOIZauI8");
		when(dao.findPublicVideoIds(CH2)).thenReturn(others);
		when(youtube.totals(TUBE, "key", IDS)).thenReturn(new Totals(1, 19, 0, 1, TUBE_ID));
		when(youtube.totals(TUBE, "key", others)).thenReturn(new Totals(2, 300, 7, 2, "UC1"));
		service.countDue();
		verify(dao).saveYoutube(CH, TODAY, 1, 19, 0, 1, null);
		verify(dao).saveYoutube(CH2, TODAY, 2, 300, 7, 2, null);
		verify(youtube, times(2)).totals(any(), any(), any());
		// "UC1" is not shaped like a YouTube channel id and the first channel has its id already
		verify(channels, never()).saveYoutubeChannelId(any(), any());
	}

	@Test
	void aChannelWithoutItsYoutubeIdGetsTheOneItsVideosNameAndAFailureKeepsTheCount() {
		when(youtube.totals(TUBE, "key", IDS)).thenReturn(new Totals(1, 19, 0, 1, TUBE_ID));
		org.mockito.Mockito.doThrow(new IllegalStateException("taken")).when(channels).saveYoutubeChannelId(CH, TUBE_ID);
		service.countDue();
		verify(channels).saveYoutubeChannelId(CH, TUBE_ID);
		verify(dao).saveYoutube(CH, TODAY, 1, 19, 0, 1, null);
		// no retry in half an hour: the count itself worked
		when(clock.instant()).thenReturn(NOW.plusSeconds(31 * 60));
		service.countDue();
		verify(youtube, times(1)).totals(any(), any(), any());
	}
}
