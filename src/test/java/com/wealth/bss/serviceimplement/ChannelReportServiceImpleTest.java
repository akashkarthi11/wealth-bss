package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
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
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao.NumbersSignin;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.YoutubeClient;
import com.wealth.bss.config.YoutubeClient.Access;
import com.wealth.bss.config.YoutubeClient.Line;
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
	private SettingsCipher cipher;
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
		cipher = mock(SettingsCipher.class);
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

	// Half past nine in the evening in India, the same day.
	private static final Instant EVENING = NOW.plusSeconds(30 * 60);
	private static final LocalDate SINCE = LocalDate.of(2005, 2, 14);
	private static final String TUBE_ID2 = "UCzyxwvutsrqponmlkjihgfe";
	// Made-up sign-ins: one for everything, and one with a numbers part of its own.
	private static final String ONE_SIGNIN = "{\"clientId\":\"made-up-client\",\"clientSecret\":\"made-up-secret\",\"refreshToken\":\"made-up-refresh\"}";
	private static final String TWO_PARTS = "{\"clientId\":\"made-up-client\",\"clientSecret\":\"made-up-secret\",\"refreshToken\":\"made-up-refresh\",\"numbersRefreshToken\":\"made-up-numbers\"}";

	private void evening(String... signins) {
		when(clock.instant()).thenReturn(EVENING);
		when(cipher.isConfigured()).thenReturn(true);
		when(cipher.decrypt("one")).thenReturn(ONE_SIGNIN);
		when(cipher.decrypt("two")).thenReturn(TWO_PARTS);
		List<NumbersSignin> found = new java.util.ArrayList<>();
		for (int i = 0; i < signins.length; i++) {
			found.add(new NumbersSignin(i == 0 ? CH : CH2, i == 0 ? TUBE_ID : TUBE_ID2, signins[i], "upload manage numbers"));
		}
		when(channels.findNumbersSignins()).thenReturn(found);
	}

	@Test
	void theListsAreReadOnceADayFromHalfPastNineWithTheSigninsOwnNumbersPart() {
		evening("two");
		when(youtube.access("made-up-client", "made-up-secret", "made-up-numbers")).thenReturn(new Access("numbers-token", "numbers"));
		// What YouTube answered for the owner's channel on 2026-12-28.
		when(youtube.origins("numbers-token", TUBE_ID, SINCE, TODAY)).thenReturn(List.of(new Line("NO_LINK_OTHER", 0), new Line("SUBSCRIBER", 1), new Line("YT_CHANNEL", 3), new Line("EXT_URL", 2)));
		when(youtube.searchTerms("numbers-token", TUBE_ID, SINCE, TODAY, 10)).thenReturn(List.of());

		when(clock.instant()).thenReturn(EVENING.minusSeconds(1));
		service.listsDue();
		verifyNoInteractions(youtube);
		when(clock.instant()).thenReturn(EVENING);
		service.listsDue();
		service.listsDue();
		when(clock.instant()).thenReturn(EVENING.plusSeconds(2 * 3600));
		service.listsDue();

		verify(dao, times(1)).saveYoutubeLists(CH, "[]", "[{\"label\":\"Channel page\",\"count\":3},{\"label\":\"Blog and other sites\",\"count\":2},{\"label\":\"YouTube home\",\"count\":1}]");
		verify(youtube, never()).access(anyString(), anyString(), eq("made-up-refresh"));
		verify(channels, never()).saveSigninCheck(any(), any(), any());
		verify(channels, never()).saveSigninRights(any(), any());
		// the next evening it is read again
		when(clock.instant()).thenReturn(EVENING.plusSeconds(24 * 3600));
		service.listsDue();
		verify(youtube, times(2)).access("made-up-client", "made-up-secret", "made-up-numbers");
	}

	@Test
	void aSigninForEverythingReadsTheNumbersItself() {
		evening("one");
		when(youtube.access("made-up-client", "made-up-secret", "made-up-refresh")).thenReturn(new Access("all-token", "all"));
		when(youtube.searchTerms("all-token", TUBE_ID, SINCE, TODAY, 10)).thenReturn(List.of(new Line("sip", 4)));
		when(youtube.origins("all-token", TUBE_ID, SINCE, TODAY)).thenReturn(List.of(new Line("YT_SEARCH", 4)));
		service.listsDue();
		verify(dao).saveYoutubeLists(CH, "[{\"label\":\"sip\",\"count\":4}]", "[{\"label\":\"YouTube search\",\"count\":4}]");
	}

	@Test
	void theListsAreCleanedSortedAndCutToFiveLikeTheLaptopsReport() {
		evening("one");
		when(youtube.access(anyString(), anyString(), anyString())).thenReturn(new Access("all-token", "all"));
		when(youtube.searchTerms(any(), any(), any(), any(), anyInt())).thenReturn(List.of(new Line("a", 1), new Line("<b>  \"sip\"  vs  fd\n</b>", 9), new Line("\u0b9a\u0bbf\u0baa\u0bcd \u20b9500 (50%)", 7),
				new Line("***", 6), new Line("none", 0), new Line("c", 5), new Line("d", 4), new Line("e", 3), new Line("x".repeat(90), 2)));
		when(youtube.origins(any(), any(), any(), any())).thenReturn(List.of(new Line("ADVERTISING", 2), new Line("NEW_KIND_2", 3), new Line("END_SCREEN", 1)));
		service.listsDue();
		verify(dao).saveYoutubeLists(CH, "[{\"label\":\"b sip vs fd b\",\"count\":9},{\"label\":\"\u0b9a\u0bbf\u0baa\u0bcd \u20b9500 (50%)\",\"count\":7},{\"label\":\"c\",\"count\":5},{\"label\":\"d\",\"count\":4},{\"label\":\"e\",\"count\":3}]",
				"[{\"label\":\"new kind 2\",\"count\":3},{\"label\":\"advertising\",\"count\":2},{\"label\":\"End screens\",\"count\":1}]");
		assertEquals(80, ChannelReportServiceImple.words("x".repeat(90)).length());
		assertEquals("", ChannelReportServiceImple.words(null));
		assertEquals("Suggested videos", ChannelReportServiceImple.origin("RELATED_VIDEO"));
	}

	@Test
	void oneChannelThatFailsDoesNotStopTheOthersAndChangesNoSignin() {
		evening("one", "two");
		when(youtube.access("made-up-client", "made-up-secret", "made-up-refresh")).thenReturn(new Access("first", "all"));
		when(youtube.access("made-up-client", "made-up-secret", "made-up-numbers")).thenReturn(new Access("second", "numbers"));
		// Google's answer when the sign-in is not this channel's, or lacks the numbers right.
		when(youtube.searchTerms(eq("first"), any(), any(), any(), anyInt())).thenThrow(new ExternalApiException(Code.REFUSED, 403, "YouTube answered HTTP 403 (forbidden)"));
		when(youtube.searchTerms(eq("second"), any(), any(), any(), anyInt())).thenReturn(List.of());
		when(youtube.origins(eq("second"), any(), any(), any())).thenReturn(List.of());
		service.listsDue();
		verify(dao, times(1)).saveYoutubeLists(any(), any(), any());
		verify(dao).saveYoutubeLists(CH2, "[]", "[]");
		verify(youtube).origins("second", TUBE_ID2, SINCE, TODAY);
		verify(channels, never()).saveSigninCheck(any(), any(), any());
		verify(channels, never()).saveSigninRights(any(), any());
		// a plain refusal is not asked again the same evening
		when(clock.instant()).thenReturn(EVENING.plusSeconds(31 * 60));
		service.listsDue();
		verify(youtube, times(2)).access(anyString(), anyString(), anyString());
	}

	@Test
	void aNumbersPartGoogleRefusesLosesOnlyTheWordNumbers() {
		evening("two");
		when(youtube.access("made-up-client", "made-up-secret", "made-up-numbers")).thenThrow(new ExternalApiException(Code.AUTH_REFUSED, 400, "over"));
		service.listsDue();
		verify(channels).saveSigninRights(CH, "upload manage");
		verify(channels, never()).saveSigninCheck(any(), any(), any());
		verify(dao, never()).saveYoutubeLists(any(), any(), any());
		verify(youtube, never()).searchTerms(any(), any(), any(), any(), anyInt());
	}

	@Test
	void aSigninForEverythingThatGoogleRefusesHasEnded() {
		evening("one");
		when(youtube.access("made-up-client", "made-up-secret", "made-up-refresh")).thenThrow(new ExternalApiException(Code.AUTH_REFUSED, 400, "over"));
		service.listsDue();
		verify(channels).saveSigninCheck(CH, "ended", null);
		verify(channels, never()).saveSigninRights(any(), any());
		verify(dao, never()).saveYoutubeLists(any(), any(), any());
	}

	@Test
	void aTokenYoutubeTurnsDownOrAnApiSwitchedOffChangesNothing() {
		evening("one");
		when(youtube.access(anyString(), anyString(), anyString())).thenReturn(new Access("all-token", "all"));
		int asked = 0;
		for (ExternalApiException refusal : List.of(new ExternalApiException(Code.AUTH_REFUSED, 401, "no"), new ExternalApiException(Code.CONFIG_ERROR, 403, "off"), new ExternalApiException(Code.MAPPING_FAILED, 200, "odd"))) {
			doThrow(refusal).when(youtube).origins(any(), any(), any(), any());
			service.listsDue();
			asked++;
			when(clock.instant()).thenReturn(EVENING.plusSeconds(asked * 24 * 3600L));
		}
		verify(youtube, times(3)).origins(any(), any(), any(), any());
		verify(channels, never()).saveSigninCheck(any(), any(), any());
		verify(channels, never()).saveSigninRights(any(), any());
		verify(dao, never()).saveYoutubeLists(any(), any(), any());
	}

	@Test
	void whenGoogleIsAwayTheListsAreTriedAgainAfterHalfAnHour() {
		evening("one");
		when(youtube.access(anyString(), anyString(), anyString())).thenThrow(new ExternalApiException(Code.UNREACHABLE, "away")).thenReturn(new Access("all-token", "all"));
		service.listsDue();
		when(clock.instant()).thenReturn(EVENING.plusSeconds(29 * 60));
		service.listsDue();
		verify(youtube, times(1)).access(anyString(), anyString(), anyString());
		when(clock.instant()).thenReturn(EVENING.plusSeconds(31 * 60));
		service.listsDue();
		verify(youtube, times(2)).access(anyString(), anyString(), anyString());
		verify(dao).saveYoutubeLists(CH, "[]", "[]");
		verify(channels, never()).saveSigninCheck(any(), any(), any());
	}

	@Test
	void aSigninThisServerCannotReadIsLeftAloneAndAServerWithoutItsKeyAsksNothing() {
		evening("odd", "one");
		when(cipher.decrypt("odd")).thenReturn("not-json", (String) null);
		when(youtube.access(anyString(), anyString(), anyString())).thenReturn(new Access("all-token", "all"));
		service.listsDue();
		verify(dao, times(1)).saveYoutubeLists(CH2, "[]", "[]");
		verify(channels, never()).saveSigninCheck(any(), any(), any());

		when(cipher.isConfigured()).thenReturn(false);
		when(clock.instant()).thenReturn(EVENING.plusSeconds(24 * 3600));
		service.listsDue();
		verify(channels, times(1)).findNumbersSignins();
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
