package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthMovieDao;
import com.wealth.bss.common.model.dao.IfWealthMoviePartyDao;
import com.wealth.bss.common.model.dao.IfWealthUserDao;
import com.wealth.bss.common.model.entity.WealthMovieEntity;
import com.wealth.bss.common.model.entity.WealthMoviePartyEntity;
import com.wealth.bss.common.model.entity.WealthMoviePartyMemberEntity;
import com.wealth.bss.common.model.entity.WealthUserEntity;
import com.wealth.bss.nexus.service.IfNexusCacheService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.movie.MoviePartyControlRequestDto;
import com.wealth.common.model.dto.movie.MoviePartyCreateRequestDto;
import com.wealth.common.model.dto.movie.MoviePartyIdRequestDto;
import com.wealth.common.model.dto.movie.MoviePartyListDto;
import com.wealth.common.model.dto.movie.MoviePartySignalDto;
import com.wealth.common.model.dto.movie.MoviePartySignalRequestDto;
import com.wealth.common.model.dto.movie.MoviePartyStateDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class MoviePartyServiceImpleTest {

	private static final String HOST = "00000000-0000-0000-0000-000000000001";
	private static final String GUEST = "00000000-0000-0000-0000-000000000002";
	private static final String GUEST2 = "00000000-0000-0000-0000-000000000003";
	private static final String STRANGER = "00000000-0000-0000-0000-000000000009";
	private static final String MOVIE = "11111111-2222-3333-4444-555555555555";
	private static final String PARTY = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";

	private final IfRequestContextService context = mock(IfRequestContextService.class);
	private final IfWealthMovieDao movieDao = mock(IfWealthMovieDao.class);
	private final IfWealthMoviePartyDao partyDao = mock(IfWealthMoviePartyDao.class);
	private final IfWealthUserDao userDao = mock(IfWealthUserDao.class);
	private final Map<String, String> store = new HashMap<>();
	private final Map<String, Long> expires = new HashMap<>();
	private final IfNexusCacheService cache = new IfNexusCacheService() {
		public String get(String key) {
			Long until = expires.get(key);
			if (until != null && now[0] >= until) {
				store.remove(key);
				expires.remove(key);
			}
			return store.get(key);
		}

		public void put(String key, String value, Duration ttl) {
			store.put(key, value);
			expires.put(key, now[0] + ttl.toMillis());
		}

		public boolean remove(String key) {
			return store.remove(key) != null;
		}

		public long increment(String key, Duration window) {
			return 1;
		}

		public long count(String key) {
			return 0;
		}

		public boolean tryLock(String key, Duration ttl) {
			return true;
		}
	};
	private final long[] now = { 1_000_000L };
	private final Clock clock = new Clock() {
		public ZoneOffset getZone() {
			return ZoneOffset.UTC;
		}

		public Clock withZone(java.time.ZoneId zone) {
			return this;
		}

		public Instant instant() {
			return Instant.ofEpochMilli(now[0]);
		}
	};
	private MoviePartyServiceImple service;

	@BeforeEach
	void setUp() {
		service = new MoviePartyServiceImple(context, movieDao, partyDao, userDao, cache, clock);
		RequestHeaderUtil.setUserId(HOST);
		when(userDao.findAll()).thenReturn(List.of(user(HOST, "Host", true), user(GUEST, "Guest", true), user(GUEST2, "Guest Two", true), user("00000000-0000-0000-0000-000000000004", "Gone", false)));
		WealthMovieEntity movie = new WealthMovieEntity();
		movie.setId(MOVIE);
		movie.setTitle("Film");
		movie.setStatus("ready");
		movie.setOwnerId(HOST);
		when(movieDao.findById(MOVIE)).thenReturn(movie);
		when(movieDao.findAll()).thenReturn(List.of(movie));
		WealthMoviePartyEntity party = new WealthMoviePartyEntity();
		party.setId(PARTY);
		party.setMovieId(MOVIE);
		party.setMovieTitle("Film");
		party.setHostId(HOST);
		party.setStatus("open");
		when(partyDao.findParty(PARTY)).thenReturn(party);
		when(partyDao.findOpenForUser(HOST)).thenReturn(List.of(party));
		WealthMoviePartyMemberEntity member = new WealthMoviePartyMemberEntity();
		member.setPartyId(PARTY);
		member.setUserId(GUEST);
		when(partyDao.members(PARTY)).thenReturn(List.of(member));
	}

	@AfterEach
	void clear() {
		RequestHeaderUtil.setUserId(null);
	}

	private static WealthUserEntity user(String id, String name, boolean active) {
		WealthUserEntity user = new WealthUserEntity();
		user.setId(id);
		user.setDisplayName(name);
		user.setActive(active);
		return user;
	}

	private static MoviePartyIdRequestDto id() {
		MoviePartyIdRequestDto request = new MoviePartyIdRequestDto();
		request.setPartyId(PARTY);
		return request;
	}

	private static MoviePartyControlRequestDto control(String action, double position) {
		MoviePartyControlRequestDto request = new MoviePartyControlRequestDto();
		request.setPartyId(PARTY);
		request.setAction(action);
		request.setPositionSec(position);
		return request;
	}

	private static MoviePartySignalRequestDto signal(String to, String kind, String data) {
		MoviePartySignalRequestDto request = new MoviePartySignalRequestDto();
		request.setPartyId(PARTY);
		request.setTo(to);
		request.setKind(kind);
		request.setData(data);
		return request;
	}

	private static MoviePartyCreateRequestDto create(String movie, String... guests) {
		MoviePartyCreateRequestDto request = new MoviePartyCreateRequestDto();
		request.setMovieId(movie);
		request.setUserIds(List.of(guests));
		return request;
	}

	@Test
	void anAdminStartsAPartyForAReadyMovieWithInvitedPeople() {
		when(partyDao.create(MOVIE, HOST)).thenReturn(PARTY);
		MoviePartyListDto list = service.create(create(MOVIE, GUEST, GUEST2));
		verify(partyDao).closeOpenOfHost(HOST);
		verify(partyDao).addMember(PARTY, GUEST);
		verify(partyDao).addMember(PARTY, GUEST2);
		assertEquals(1, list.getParties().size());
		assertTrue(list.getParties().get(0).getHost());
		assertEquals(1, list.getMovies().size());
		assertEquals(2, list.getInvitable().size());
	}

	@Test
	void startingIsRefusedForBadMoviesOrGuestLists() {
		assertThrows(KarthiException.class, () -> service.create(create(MOVIE)));
		assertThrows(KarthiException.class, () -> service.create(create(MOVIE, GUEST, GUEST2, "00000000-0000-0000-0000-000000000005", "00000000-0000-0000-0000-000000000006")));
		assertThrows(KarthiException.class, () -> service.create(create(MOVIE, STRANGER)));
		assertThrows(KarthiException.class, () -> service.create(create(MOVIE, "00000000-0000-0000-0000-000000000004")));
		assertThrows(KarthiException.class, () -> service.create(create("not-an-id", GUEST)));
		assertThrows(KarthiException.class, () -> service.create(create(MOVIE, HOST)));
		verify(partyDao, never()).create(MOVIE, HOST);
	}

	@Test
	void anyoneCanHostAnyReadyVideo() {
		doThrow(new KarthiException("no")).when(context).requireAdmin();
		when(partyDao.create(MOVIE, HOST)).thenReturn(PARTY);
		MoviePartyListDto list = service.create(create(MOVIE, GUEST));
		assertEquals(1, list.getMovies().size());
		assertEquals(2, list.getInvitable().size());
		RequestHeaderUtil.setUserId(GUEST);
		when(partyDao.create(MOVIE, GUEST)).thenReturn(PARTY);
		assertEquals(1, service.create(create(MOVIE, HOST)).getMovies().size());
	}

	@Test
	void aUserWithoutThePartyMenuCannotStartAParty() {
		doThrow(new KarthiException("no")).when(context).requireMenu("party-watch");
		assertThrows(KarthiException.class, () -> service.create(create(MOVIE, GUEST)));
	}

	@Test
	void onlyThePeopleOnTheListCanSeeTheState() {
		RequestHeaderUtil.setUserId(STRANGER);
		assertThrows(KarthiException.class, () -> service.state(id()));
		RequestHeaderUtil.setUserId(GUEST);
		assertEquals(PARTY, service.state(id()).getPartyId());
		RequestHeaderUtil.setUserId(HOST);
		assertTrue(service.state(id()).getHost());
	}

	@Test
	void theHostPlaysPausesAndSeeksAndEveryoneFollowsTheClock() {
		MoviePartyStateDto first = service.control(control("play", 100));
		assertTrue(first.getPlaying());
		assertEquals(100.0, first.getPositionSec(), 0.001);
		now[0] += 5000;
		RequestHeaderUtil.setUserId(GUEST);
		MoviePartyStateDto seen = service.state(id());
		assertTrue(seen.getPlaying());
		assertEquals(105.0, seen.getPositionSec(), 0.001);
		assertFalse(seen.getHost());
		assertTrue(seen.getVersion() > first.getVersion() - 1);
		RequestHeaderUtil.setUserId(HOST);
		MoviePartyStateDto paused = service.control(control("pause", 106));
		assertFalse(paused.getPlaying());
		now[0] += 9000;
		assertEquals(106.0, service.state(id()).getPositionSec(), 0.001);
		MoviePartyStateDto sought = service.control(control("seek", 500));
		assertFalse(sought.getPlaying());
		assertEquals(500.0, sought.getPositionSec(), 0.001);
		assertTrue(sought.getVersion() > paused.getVersion());
	}

	@Test
	void onlyTheHostSeeksAndControlIsValidated() {
		RequestHeaderUtil.setUserId(GUEST);
		assertThrows(KarthiException.class, () -> service.control(control("seek", 1)));
		assertThrows(KarthiException.class, () -> service.control(control("rewind", 1)));
		RequestHeaderUtil.setUserId(HOST);
		assertThrows(KarthiException.class, () -> service.control(control("rewind", 1)));
		assertThrows(KarthiException.class, () -> service.control(control("play", -1)));
		assertThrows(KarthiException.class, () -> service.control(control("play", Double.NaN)));
		assertThrows(KarthiException.class, () -> service.control(null));
	}

	@Test
	void theHostPicksTheSourceForEveryoneAndGuestsCannot() {
		assertEquals("", service.state(id()).getSource());
		MoviePartyControlRequestDto pick = control("source", 0);
		pick.setSource("direct");
		assertEquals("direct", service.control(pick).getSource());
		RequestHeaderUtil.setUserId(GUEST);
		assertEquals("direct", service.state(id()).getSource());
		MoviePartyControlRequestDto guestPick = control("source", 0);
		guestPick.setSource("site");
		assertThrows(KarthiException.class, () -> service.control(guestPick));
		RequestHeaderUtil.setUserId(HOST);
		MoviePartyControlRequestDto bad = control("source", 0);
		bad.setSource("ip");
		assertThrows(KarthiException.class, () -> service.control(bad));
		assertEquals("direct", service.state(id()).getSource());
		MoviePartyControlRequestDto clear = control("source", 0);
		clear.setSource("");
		assertEquals("", service.control(clear).getSource());
	}

	@Test
	void aGuestPauseStopsEveryoneAtTheHostsTimeNotTheGuestsOwn() {
		service.control(control("play", 100));
		now[0] += 5000;
		RequestHeaderUtil.setUserId(GUEST);
		MoviePartyStateDto paused = service.control(control("pause", 9999));
		assertFalse(paused.getPlaying());
		assertEquals(105.0, paused.getPositionSec(), 0.001);
		now[0] += 9000;
		RequestHeaderUtil.setUserId(HOST);
		assertEquals(105.0, service.state(id()).getPositionSec(), 0.001);
		// the host then reports where its own player really stopped, and that time stands
		MoviePartyStateDto fixed = service.control(control("pause", 104.6));
		assertEquals(104.6, fixed.getPositionSec(), 0.001);
		RequestHeaderUtil.setUserId(GUEST);
		MoviePartyStateDto resumed = service.control(control("play", 0));
		assertTrue(resumed.getPlaying());
		assertEquals(104.6, resumed.getPositionSec(), 0.001);
	}

	@Test
	void aGuestCannotToggleAgainWithinTheGapButTheHostAlwaysCan() {
		service.control(control("play", 100));
		RequestHeaderUtil.setUserId(GUEST);
		assertFalse(service.control(control("pause", 0)).getPlaying());
		MoviePartyStateDto again = service.control(control("play", 0));
		assertFalse(again.getPlaying());
		now[0] += 4001;
		assertTrue(service.control(control("play", 0)).getPlaying());
		RequestHeaderUtil.setUserId(HOST);
		assertFalse(service.control(control("pause", 100)).getPlaying());
		assertTrue(service.control(control("play", 100)).getPlaying());
	}

	@Test
	void voiceMessagesGoToTheOtherMemberOnceAndOnlyOnTheStateCall() {
		RequestHeaderUtil.setUserId(GUEST);
		service.join(id());
		assertTrue(service.signal(signal(HOST, "hello", "{}")));
		assertTrue(service.signal(signal(HOST, "bye", "{}")));
		assertTrue(service.signal(signal(HOST, "offer", "{\"sdp\":1}")));
		assertTrue(service.signal(signal(HOST, "candidate", "{\"c\":2}")));
		RequestHeaderUtil.setUserId(HOST);
		MoviePartyStateDto seen = service.state(id());
		assertEquals(4, seen.getSignals().size());
		assertEquals(GUEST, seen.getSignals().get(0).getFrom());
		assertEquals("hello", seen.getSignals().get(0).getKind());
		assertEquals("offer", seen.getSignals().get(2).getKind());
		assertEquals("{\"sdp\":1}", seen.getSignals().get(2).getData());
		assertEquals(List.of(GUEST), seen.getPeers());
		assertEquals(HOST, seen.getMe());
		assertTrue(service.state(id()).getSignals().isEmpty());
	}

	@Test
	void controlAndJoinNeverUseUpWaitingVoiceMessages() {
		RequestHeaderUtil.setUserId(GUEST);
		service.signal(signal(HOST, "offer", "x"));
		RequestHeaderUtil.setUserId(HOST);
		assertTrue(service.control(control("play", 1)).getSignals().isEmpty());
		assertTrue(service.join(id()).getSignals().isEmpty());
		assertEquals(1, service.state(id()).getSignals().size());
	}

	@Test
	void badVoiceMessagesAreRefused() {
		RequestHeaderUtil.setUserId(GUEST);
		assertThrows(KarthiException.class, () -> service.signal(signal(STRANGER, "offer", "x")));
		assertThrows(KarthiException.class, () -> service.signal(signal(GUEST, "offer", "x")));
		assertThrows(KarthiException.class, () -> service.signal(signal(HOST, "shout", "x")));
		assertThrows(KarthiException.class, () -> service.signal(signal(HOST, "offer", null)));
		assertThrows(KarthiException.class, () -> service.signal(signal(HOST, "offer", "x".repeat(8001))));
		assertThrows(KarthiException.class, () -> service.signal(null));
		RequestHeaderUtil.setUserId(STRANGER);
		assertThrows(KarthiException.class, () -> service.signal(signal(HOST, "offer", "x")));
	}

	@Test
	void onlyTheNewestHundredWaitingMessagesAreKept() {
		RequestHeaderUtil.setUserId(GUEST);
		for (int i = 0; i < 105; i++) {
			service.signal(signal(HOST, "candidate", String.valueOf(i)));
		}
		RequestHeaderUtil.setUserId(HOST);
		List<MoviePartySignalDto> got = service.state(id()).getSignals();
		assertEquals(100, got.size());
		assertEquals("5", got.get(0).getData());
	}

	@Test
	void viewersCountsWhoPolledRecently() {
		assertEquals(1, service.state(id()).getViewers());
		RequestHeaderUtil.setUserId(GUEST);
		assertEquals(2, service.join(id()).getViewers());
		verify(partyDao).markJoined(PARTY, GUEST);
	}

	@Test
	void onlyTheHostClosesTheParty() {
		RequestHeaderUtil.setUserId(GUEST);
		assertThrows(KarthiException.class, () -> service.close(id()));
		verify(partyDao, never()).close(PARTY);
		RequestHeaderUtil.setUserId(HOST);
		service.close(id());
		verify(partyDao).close(PARTY);
	}

	@Test
	void aGuestSeesEveryReadyMovieToHost() {
		doThrow(new KarthiException("no")).when(context).requireAdmin();
		RequestHeaderUtil.setUserId(GUEST);
		MoviePartyListDto list = service.list();
		assertEquals(1, list.getMovies().size());
	}
}
