package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfMovieServiceContract;
import com.wealth.bss.serviceinterface.IfMovieAccessService;
import com.wealth.bss.serviceinterface.IfMovieService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.movie.MovieActionRequestDto;
import com.wealth.common.model.dto.movie.MovieListDto;
import com.wealth.common.model.dto.movie.MovieTicketDto;
import com.wealth.common.model.dto.movie.MovieTicketRequestDto;

@RestController
public class MovieServiceController implements IfMovieServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(MovieServiceController.class);

	private final IfMovieService movieService;
	private final IfMovieAccessService accessService;
	private final ApiResponseTemplate responseTemplate;

	public MovieServiceController(IfMovieService movieService, IfMovieAccessService accessService, ApiResponseTemplate responseTemplate) {
		this.movieService = movieService;
		this.accessService = accessService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<MovieListDto, Void>> list() throws KarthiException {
		LOGGER.info("Entering movie list");
		return responseTemplate.apires(movieService.list(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<MovieListDto, Void>> act(MovieActionRequestDto request) throws KarthiException {
		LOGGER.info("Entering movie action");
		return responseTemplate.apires(movieService.act(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<MovieTicketDto, Void>> ticket(MovieTicketRequestDto request) throws KarthiException {
		LOGGER.info("Entering movie ticket");
		return responseTemplate.apires(accessService.ticket(request), BaseError.Success);
	}
}
