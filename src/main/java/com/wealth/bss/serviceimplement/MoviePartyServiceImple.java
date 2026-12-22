package com.wealth.bss.serviceimplement;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthMovieDao;
import com.wealth.bss.common.model.dao.IfWealthMoviePartyDao;
import com.wealth.bss.common.model.dao.IfWealthUserDao;
import com.wealth.bss.common.model.entity.WealthMovieEntity;
import com.wealth.bss.common.model.entity.WealthMoviePartyEntity;
import com.wealth.bss.common.model.entity.WealthMoviePartyMemberEntity;
import com.wealth.bss.common.model.entity.WealthUserEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusCacheService;
import com.wealth.bss.serviceinterface.IfMoviePartyService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.movie.MoviePartyControlRequestDto;
import com.wealth.common.model.dto.movie.MoviePartyCreateRequestDto;
import com.wealth.common.model.dto.movie.MoviePartyDto;
import com.wealth.common.model.dto.movie.MoviePartyIdRequestDto;
import com.wealth.common.model.dto.movie.MoviePartyListDto;
import com.wealth.common.model.dto.movie.MoviePartySignalDto;
import com.wealth.common.model.dto.movie.MoviePartySignalRequestDto;
import com.wealth.common.model.dto.movie.MoviePartyMemberDto;
import com.wealth.common.model.dto.movie.MoviePartyStateDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

@Service
public class MoviePartyServiceImple implements IfMoviePartyService {

	private static final String ID_PATTERN = "[0-9a-fA-F-]{36}";
	private static final String STATE_KEY = "wealth:movie-party:";
	private static final Duration STATE_TTL = Duration.ofHours(12);
	private static final Duration SEEN_TTL = Duration.ofSeconds(15);
	private static final Duration GUEST_CONTROL_GAP = Duration.ofSeconds(4);
	private static final double MAX_POSITION = 1_000_000;
	private static final Duration SIGNAL_TTL = Duration.ofSeconds(60);
	private static final List<String> SIGNAL_KINDS = Arrays.asList("hello", "offer", "answer", "candidate", "bye");
	private static final List<String> SOURCES = Arrays.asList("direct", "site", "");
	private static final ObjectMapper JSON = new ObjectMapper();
	private final Object signalLock = new Object();

	private final IfRequestContextService requestContextService;
	private final IfWealthMovieDao movieDao;
	private final IfWealthMoviePartyDao partyDao;
	private final IfWealthUserDao userDao;
	private final IfNexusCacheService cache;
	private final Clock clock;

	@Autowired
	public MoviePartyServiceImple(IfRequestContextService requestContextService, IfWealthMovieDao movieDao, IfWealthMoviePartyDao partyDao, IfWealthUserDao userDao, IfNexusCacheService cache) {
		this(requestContextService, movieDao, partyDao, userDao, cache, Clock.systemUTC());
	}

	MoviePartyServiceImple(IfRequestContextService requestContextService, IfWealthMovieDao movieDao, IfWealthMoviePartyDao partyDao, IfWealthUserDao userDao, IfNexusCacheService cache, Clock clock) {
		this.requestContextService = requestContextService;
		this.movieDao = movieDao;
		this.partyDao = partyDao;
		this.userDao = userDao;
		this.cache = cache;
		this.clock = clock;
	}

	@Override
	public MoviePartyListDto list() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_PARTY_WATCH);
		return build();
	}

	@Override
	public MoviePartyListDto create(MoviePartyCreateRequestDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_PARTY_WATCH);
		String host = RequestHeaderUtil.getUserId();
		if (request == null || request.getMovieId() == null || !request.getMovieId().matches(ID_PATTERN) || request.getUserIds() == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		Set<String> guests = new LinkedHashSet<>();
		for (String userId : request.getUserIds()) {
			if (userId == null || !userId.matches(ID_PATTERN)) {
				throw new KarthiException(BaseError.INVALID_REQUEST);
			}
			guests.add(userId);
		}
		guests.remove(host);
		WealthMovieEntity movie = movieDao.findById(request.getMovieId());
		if (movie == null || !WealthServiceConstants.MOVIE_STATUS_READY.equals(movie.getStatus()) || guests.isEmpty() || guests.size() > WealthServiceConstants.MOVIE_PARTY_MAX_GUESTS) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		Map<String, WealthUserEntity> users = activeUsers();
		for (String guest : guests) {
			if (!users.containsKey(guest)) {
				throw new KarthiException(BaseError.INVALID_REQUEST);
			}
		}
		partyDao.closeOpenOfHost(host);
		String partyId = partyDao.create(movie.getId(), host);
		for (String guest : guests) {
			partyDao.addMember(partyId, guest);
		}
		save(partyId, false, 0, 1);
		return build();
	}

	@Override
	public MoviePartyStateDto join(MoviePartyIdRequestDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_PARTY_WATCH);
		WealthMoviePartyEntity party = open(request);
		String me = RequestHeaderUtil.getUserId();
		if (!party.getHostId().equals(me)) {
			partyDao.markJoined(party.getId(), me);
		}
		return stateOf(party, me, false);
	}

	@Override
	public MoviePartyStateDto state(MoviePartyIdRequestDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_PARTY_WATCH);
		String me = RequestHeaderUtil.getUserId();
		WealthMoviePartyEntity party = find(request);
		allowed(party, me);
		return stateOf(party, me, true);
	}

	@Override
	public MoviePartyStateDto control(MoviePartyControlRequestDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_PARTY_WATCH);
		String me = RequestHeaderUtil.getUserId();
		if (request == null || request.getAction() == null || Double.isNaN(request.getPositionSec()) || request.getPositionSec() < 0 || request.getPositionSec() > MAX_POSITION) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		MoviePartyIdRequestDto id = new MoviePartyIdRequestDto();
		id.setPartyId(request.getPartyId());
		WealthMoviePartyEntity party = open(id);
		boolean isHost = party.getHostId().equals(me);
		if (!isHost && !"play".equals(request.getAction()) && !"pause".equals(request.getAction())) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		if ("source".equals(request.getAction())) {
			// Host only (checked above): the source every guest plays from.
			if (!SOURCES.contains(request.getSource())) {
				throw new KarthiException(BaseError.INVALID_REQUEST);
			}
			cache.put(STATE_KEY + party.getId() + ":src", request.getSource(), STATE_TTL);
			return stateOf(party, me, false);
		}
		if (!isHost) {
			// A guest can change play or pause once every few seconds, so nobody can toggle it over and over.
			String gate = STATE_KEY + party.getId() + ":ctl:" + me;
			if (cache.get(gate) != null) {
				return stateOf(party, me, false);
			}
			cache.put(gate, "1", GUEST_CONTROL_GAP);
		}
		long[] current = read(party.getId());
		boolean playing = current[0] == 1;
		// The host's time is the right time: a guest only starts or stops it, from where the party is now.
		double position = isHost ? request.getPositionSec() : (current[0] == 1 ? current[1] + (clock.millis() - current[2]) : current[1]) / 1000.0;
		switch (request.getAction()) {
		case "play" -> playing = true;
		case "pause" -> playing = false;
		case "seek" -> {
			// keeps playing or paused as it was
		}
		default -> throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		save(party.getId(), playing, position, current[3] + 1);
		return stateOf(party, me, false);
	}

	@Override
	public MoviePartyListDto close(MoviePartyIdRequestDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_PARTY_WATCH);
		WealthMoviePartyEntity party = open(request);
		if (!party.getHostId().equals(RequestHeaderUtil.getUserId())) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		partyDao.close(party.getId());
		cache.remove(STATE_KEY + party.getId());
		cache.remove(STATE_KEY + party.getId() + ":src");
		return build();
	}

	private MoviePartyListDto build() {
		String me = RequestHeaderUtil.getUserId();
		Map<String, WealthUserEntity> users = activeUsers();
		List<MoviePartyDto> parties = new ArrayList<>();
		for (WealthMoviePartyEntity party : partyDao.findOpenForUser(me)) {
			MoviePartyDto dto = new MoviePartyDto();
			dto.setId(party.getId());
			dto.setMovieId(party.getMovieId());
			dto.setMovieTitle(party.getMovieTitle());
			WealthMovieEntity shown = movieDao.findById(party.getMovieId());
			dto.setYoutubeId(shown != null && WealthServiceConstants.MOVIE_TYPE_YOUTUBE.equals(shown.getContentType()) ? shown.getFileName() : "");
			dto.setHostId(party.getHostId());
			dto.setHostName(name(users.get(party.getHostId())));
			dto.setStatus(party.getStatus());
			dto.setHost(party.getHostId().equals(me));
			List<MoviePartyMemberDto> members = new ArrayList<>();
			for (WealthMoviePartyMemberEntity member : partyDao.members(party.getId())) {
				members.add(member(member.getUserId(), name(users.get(member.getUserId())), member.getJoinedAt() != null));
			}
			dto.setMembers(members);
			parties.add(dto);
		}
		MoviePartyListDto list = new MoviePartyListDto();
		list.setParties(parties);
		list.setMovies(new ArrayList<>());
		list.setInvitable(new ArrayList<>());
		// Hosting: any ready video can be hosted by anyone; the people to invite are listed once there is a video to host.
		for (WealthMovieEntity movie : movieDao.findAll()) {
			if (WealthServiceConstants.MOVIE_STATUS_READY.equals(movie.getStatus())) {
				list.getMovies().add(MovieServiceImple.toDto(movie));
			}
		}
		if (!list.getMovies().isEmpty()) {
			for (WealthUserEntity user : users.values()) {
				if (!user.getId().equals(me)) {
					list.getInvitable().add(member(user.getId(), name(user), false));
				}
			}
		}
		return list;
	}

	// Only the state call (drain true) hands over the waiting voice messages; they are removed as they are read.
	private MoviePartyStateDto stateOf(WealthMoviePartyEntity party, String me, boolean drain) {
		cache.put(STATE_KEY + party.getId() + ":seen:" + me, "1", SEEN_TTL);
		long[] current = read(party.getId());
		List<String> peers = new ArrayList<>();
		if (cache.get(STATE_KEY + party.getId() + ":seen:" + party.getHostId()) != null) {
			peers.add(party.getHostId());
		}
		for (WealthMoviePartyMemberEntity member : partyDao.members(party.getId())) {
			if (cache.get(STATE_KEY + party.getId() + ":seen:" + member.getUserId()) != null) {
				peers.add(member.getUserId());
			}
		}
		int viewers = peers.size();
		peers.remove(me);
		MoviePartyStateDto state = new MoviePartyStateDto();
		state.setPartyId(party.getId());
		state.setMovieId(party.getMovieId());
		state.setStatus(party.getStatus());
		state.setPlaying(current[0] == 1);
		state.setPositionSec(current[1] / 1000.0);
		state.setServerTimeMs(clock.millis());
		state.setVersion(current[3]);
		state.setViewers(viewers);
		state.setHost(party.getHostId().equals(me));
		state.setMe(me);
		state.setPeers(peers);
		state.setSignals(drain ? drainSignals(party.getId(), me) : new ArrayList<>());
		String chosen = cache.get(STATE_KEY + party.getId() + ":src");
		state.setSource(chosen == null ? "" : chosen);
		// The position is stored as of the moment it was saved; move it forward by the time since while it plays.
		if (current[0] == 1) {
			state.setPositionSec((current[1] + (clock.millis() - current[2])) / 1000.0);
		}
		return state;
	}

	@Override
	public boolean signal(MoviePartySignalRequestDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_PARTY_WATCH);
		String me = RequestHeaderUtil.getUserId();
		if (request == null || request.getTo() == null || !request.getTo().matches(ID_PATTERN) || request.getTo().equals(me) || !SIGNAL_KINDS.contains(request.getKind())
				|| request.getData() == null || request.getData().length() > WealthServiceConstants.MOVIE_SIGNAL_MAX_CHARS) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		MoviePartyIdRequestDto id = new MoviePartyIdRequestDto();
		id.setPartyId(request.getPartyId());
		WealthMoviePartyEntity party = open(id);
		allowed(party, request.getTo());
		MoviePartySignalDto message = new MoviePartySignalDto();
		message.setFrom(me);
		message.setKind(request.getKind());
		message.setData(request.getData());
		String key = STATE_KEY + party.getId() + ":sig:" + request.getTo();
		synchronized (signalLock) {
			List<MoviePartySignalDto> waiting = readSignals(key);
			waiting.add(message);
			while (waiting.size() > WealthServiceConstants.MOVIE_SIGNAL_MAX_PENDING) {
				waiting.remove(0);
			}
			writeSignals(key, waiting);
		}
		return true;
	}

	private List<MoviePartySignalDto> drainSignals(String partyId, String me) {
		String key = STATE_KEY + partyId + ":sig:" + me;
		synchronized (signalLock) {
			List<MoviePartySignalDto> waiting = readSignals(key);
			if (!waiting.isEmpty()) {
				cache.remove(key);
			}
			return waiting;
		}
	}

	private List<MoviePartySignalDto> readSignals(String key) {
		String text = cache.get(key);
		if (text == null) {
			return new ArrayList<>();
		}
		try {
			return new ArrayList<>(JSON.readValue(text, new TypeReference<List<MoviePartySignalDto>>() {
			}));
		} catch (JsonProcessingException e) {
			return new ArrayList<>();
		}
	}

	private void writeSignals(String key, List<MoviePartySignalDto> waiting) {
		try {
			cache.put(key, JSON.writeValueAsString(waiting), SIGNAL_TTL);
		} catch (JsonProcessingException e) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
	}

	// {playing 0/1, position in ms, saved at ms, version}
	private long[] read(String partyId) {
		String text = cache.get(STATE_KEY + partyId);
		if (text != null) {
			String[] parts = text.split("\\|");
			if (parts.length == 4) {
				try {
					return new long[] { Long.parseLong(parts[0]), Long.parseLong(parts[1]), Long.parseLong(parts[2]), Long.parseLong(parts[3]) };
				} catch (NumberFormatException e) {
					// falls through to the start state
				}
			}
		}
		return new long[] { 0, 0, clock.millis(), 1 };
	}

	private void save(String partyId, boolean playing, double positionSec, long version) {
		cache.put(STATE_KEY + partyId, (playing ? 1 : 0) + "|" + Math.round(positionSec * 1000) + "|" + clock.millis() + "|" + version, STATE_TTL);
	}

	private WealthMoviePartyEntity find(MoviePartyIdRequestDto request) {
		if (request == null || request.getPartyId() == null || !request.getPartyId().matches(ID_PATTERN)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		WealthMoviePartyEntity party = partyDao.findParty(request.getPartyId());
		if (party == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return party;
	}

	private WealthMoviePartyEntity open(MoviePartyIdRequestDto request) {
		WealthMoviePartyEntity party = find(request);
		if (!"open".equals(party.getStatus())) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		allowed(party, RequestHeaderUtil.getUserId());
		return party;
	}

	private void allowed(WealthMoviePartyEntity party, String userId) {
		if (party.getHostId().equals(userId)) {
			return;
		}
		for (WealthMoviePartyMemberEntity member : partyDao.members(party.getId())) {
			if (member.getUserId().equals(userId)) {
				return;
			}
		}
		throw new KarthiException(BaseError.INVALID_REQUEST);
	}

	private Map<String, WealthUserEntity> activeUsers() {
		Map<String, WealthUserEntity> users = new HashMap<>();
		for (WealthUserEntity user : userDao.findAll()) {
			if (!Boolean.FALSE.equals(user.getActive())) {
				users.put(user.getId(), user);
			}
		}
		return users;
	}

	private static String name(WealthUserEntity user) {
		if (user == null) {
			return "";
		}
		return user.getDisplayName() != null && !user.getDisplayName().isBlank() ? user.getDisplayName() : user.getEmail();
	}

	private static MoviePartyMemberDto member(String userId, String name, boolean joined) {
		MoviePartyMemberDto dto = new MoviePartyMemberDto();
		dto.setUserId(userId);
		dto.setName(name);
		dto.setJoined(joined);
		return dto;
	}
}
