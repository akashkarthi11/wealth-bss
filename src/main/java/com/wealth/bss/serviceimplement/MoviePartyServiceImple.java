package com.wealth.bss.serviceimplement;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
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
import com.wealth.common.model.dto.movie.MoviePartyMemberDto;
import com.wealth.common.model.dto.movie.MoviePartyStateDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class MoviePartyServiceImple implements IfMoviePartyService {

	private static final String ID_PATTERN = "[0-9a-fA-F-]{36}";
	private static final String STATE_KEY = "wealth:movie-party:";
	private static final Duration STATE_TTL = Duration.ofHours(12);
	private static final Duration SEEN_TTL = Duration.ofSeconds(15);
	private static final double MAX_POSITION = 1_000_000;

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
		requestContextService.requireAdmin();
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
		return stateOf(party, me);
	}

	@Override
	public MoviePartyStateDto state(MoviePartyIdRequestDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_PARTY_WATCH);
		String me = RequestHeaderUtil.getUserId();
		WealthMoviePartyEntity party = find(request);
		allowed(party, me);
		return stateOf(party, me);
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
		if (!party.getHostId().equals(me)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		long[] current = read(party.getId());
		boolean playing = current[0] == 1;
		switch (request.getAction()) {
		case "play" -> playing = true;
		case "pause" -> playing = false;
		case "seek" -> {
			// keeps playing or paused as it was
		}
		default -> throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		save(party.getId(), playing, request.getPositionSec(), current[3] + 1);
		return stateOf(party, me);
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
		if (isAdmin()) {
			for (WealthMovieEntity movie : movieDao.findAll()) {
				if (WealthServiceConstants.MOVIE_STATUS_READY.equals(movie.getStatus())) {
					list.getMovies().add(MovieServiceImple.toDto(movie));
				}
			}
			for (WealthUserEntity user : users.values()) {
				if (!user.getId().equals(me)) {
					list.getInvitable().add(member(user.getId(), name(user), false));
				}
			}
		}
		return list;
	}

	private MoviePartyStateDto stateOf(WealthMoviePartyEntity party, String me) {
		cache.put(STATE_KEY + party.getId() + ":seen:" + me, "1", SEEN_TTL);
		long[] current = read(party.getId());
		int viewers = cache.get(STATE_KEY + party.getId() + ":seen:" + party.getHostId()) != null ? 1 : 0;
		for (WealthMoviePartyMemberEntity member : partyDao.members(party.getId())) {
			viewers += cache.get(STATE_KEY + party.getId() + ":seen:" + member.getUserId()) != null ? 1 : 0;
		}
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
		// The position is stored as of the moment it was saved; move it forward by the time since while it plays.
		if (current[0] == 1) {
			state.setPositionSec((current[1] + (clock.millis() - current[2])) / 1000.0);
		}
		return state;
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

	private boolean isAdmin() {
		try {
			requestContextService.requireAdmin();
			return true;
		} catch (KarthiException e) {
			return false;
		}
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
