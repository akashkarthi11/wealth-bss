package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfMoviePartyServiceContract;
import com.wealth.bss.serviceinterface.IfMoviePartyService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.movie.MoviePartyControlRequestDto;
import com.wealth.common.model.dto.movie.MoviePartyCreateRequestDto;
import com.wealth.common.model.dto.movie.MoviePartyIdRequestDto;
import com.wealth.common.model.dto.movie.MoviePartyListDto;
import com.wealth.common.model.dto.movie.MoviePartySignalRequestDto;
import com.wealth.common.model.dto.movie.MoviePartyStateDto;

@RestController
public class MoviePartyServiceController implements IfMoviePartyServiceContract {

	private final IfMoviePartyService partyService;
	private final ApiResponseTemplate responseTemplate;

	public MoviePartyServiceController(IfMoviePartyService partyService, ApiResponseTemplate responseTemplate) {
		this.partyService = partyService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<MoviePartyListDto, Void>> list() throws KarthiException {
		return responseTemplate.apires(partyService.list(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<MoviePartyListDto, Void>> create(MoviePartyCreateRequestDto request) throws KarthiException {
		return responseTemplate.apires(partyService.create(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<MoviePartyStateDto, Void>> join(MoviePartyIdRequestDto request) throws KarthiException {
		return responseTemplate.apires(partyService.join(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<MoviePartyStateDto, Void>> state(MoviePartyIdRequestDto request) throws KarthiException {
		return responseTemplate.apires(partyService.state(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<MoviePartyStateDto, Void>> control(MoviePartyControlRequestDto request) throws KarthiException {
		return responseTemplate.apires(partyService.control(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<Boolean, Void>> signal(MoviePartySignalRequestDto request) throws KarthiException {
		return responseTemplate.apires(partyService.signal(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<MoviePartyListDto, Void>> close(MoviePartyIdRequestDto request) throws KarthiException {
		return responseTemplate.apires(partyService.close(request), BaseError.Success);
	}
}
