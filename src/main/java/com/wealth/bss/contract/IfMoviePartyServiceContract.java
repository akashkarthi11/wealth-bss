package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.movie.MoviePartyControlRequestDto;
import com.wealth.common.model.dto.movie.MoviePartyCreateRequestDto;
import com.wealth.common.model.dto.movie.MoviePartyIdRequestDto;
import com.wealth.common.model.dto.movie.MoviePartyListDto;
import com.wealth.common.model.dto.movie.MoviePartySignalRequestDto;
import com.wealth.common.model.dto.movie.MoviePartyStateDto;

// Not public: the interceptor needs a valid token, and the service checks the Party Watch menu (and the admin for starting a party).
@RequestMapping(WealthServiceConstants.MOVIE_BASE)
public interface IfMoviePartyServiceContract {

	@PostMapping(WealthServiceConstants.MOVIE_PARTY_LIST)
	ResponseEntity<ApiResponse<MoviePartyListDto, Void>> list() throws KarthiException;

	@PostMapping(WealthServiceConstants.MOVIE_PARTY_CREATE)
	ResponseEntity<ApiResponse<MoviePartyListDto, Void>> create(@RequestBody MoviePartyCreateRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.MOVIE_PARTY_JOIN)
	ResponseEntity<ApiResponse<MoviePartyStateDto, Void>> join(@RequestBody MoviePartyIdRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.MOVIE_PARTY_STATE)
	ResponseEntity<ApiResponse<MoviePartyStateDto, Void>> state(@RequestBody MoviePartyIdRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.MOVIE_PARTY_CONTROL)
	ResponseEntity<ApiResponse<MoviePartyStateDto, Void>> control(@RequestBody MoviePartyControlRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.MOVIE_PARTY_SIGNAL)
	ResponseEntity<ApiResponse<Boolean, Void>> signal(@RequestBody MoviePartySignalRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.MOVIE_PARTY_CLOSE)
	ResponseEntity<ApiResponse<MoviePartyListDto, Void>> close(@RequestBody MoviePartyIdRequestDto request) throws KarthiException;
}
