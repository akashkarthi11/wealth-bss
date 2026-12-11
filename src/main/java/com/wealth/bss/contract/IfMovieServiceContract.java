package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.movie.MovieActionRequestDto;
import com.wealth.common.model.dto.movie.MovieListDto;
import com.wealth.common.model.dto.movie.MovieTicketDto;
import com.wealth.common.model.dto.movie.MovieTicketRequestDto;

// Not public: the interceptor needs a valid token, and the service checks the caller is an admin.
@RequestMapping(WealthServiceConstants.MOVIE_BASE)
public interface IfMovieServiceContract {

	@PostMapping(WealthServiceConstants.MOVIE_LIST)
	ResponseEntity<ApiResponse<MovieListDto, Void>> list() throws KarthiException;

	@PostMapping(WealthServiceConstants.MOVIE_ACTION)
	ResponseEntity<ApiResponse<MovieListDto, Void>> act(@RequestBody MovieActionRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.MOVIE_TICKET)
	ResponseEntity<ApiResponse<MovieTicketDto, Void>> ticket(@RequestBody MovieTicketRequestDto request) throws KarthiException;
}
