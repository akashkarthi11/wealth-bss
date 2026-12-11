package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.movie.MoviePartyControlRequestDto;
import com.wealth.common.model.dto.movie.MoviePartyCreateRequestDto;
import com.wealth.common.model.dto.movie.MoviePartyIdRequestDto;
import com.wealth.common.model.dto.movie.MoviePartyListDto;
import com.wealth.common.model.dto.movie.MoviePartySignalRequestDto;
import com.wealth.common.model.dto.movie.MoviePartyStateDto;

// Needs the Party Watch menu. Only an admin starts a party; the host controls it; the people on its allow-list join and follow. The live position is kept in the cache (Redis when it answers).
public interface IfMoviePartyService {

	// The open parties of the caller; for an admin also the ready movies and the people who can be invited.
	MoviePartyListDto list();

	// Admin: closes the caller's earlier party and opens one for a ready movie with 1 to 3 invited people.
	MoviePartyListDto create(MoviePartyCreateRequestDto request);

	// An invited person (or the host) opens the party: marks it joined and returns the live state.
	MoviePartyStateDto join(MoviePartyIdRequestDto request);

	// The live state; every call also tells the others this person is still connected.
	MoviePartyStateDto state(MoviePartyIdRequestDto request);

	// Anyone in the party: play or pause (the position stays where the host has it). Host only: seek. Returns the new state.
	MoviePartyStateDto control(MoviePartyControlRequestDto request);

	// Leaves a voice set-up message (hello, offer, answer, candidate, bye) for another member; they receive it once, on their next state call.
	boolean signal(MoviePartySignalRequestDto request);

	// Host only: closes the party.
	MoviePartyListDto close(MoviePartyIdRequestDto request);
}
