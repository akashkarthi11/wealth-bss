package com.wealth.bss.controller;

import java.io.IOException;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfMovieUploadService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.movie.MovieDto;
import com.wealth.common.model.dto.movie.MovieUploadStartRequestDto;

import jakarta.servlet.http.HttpServletRequest;

// Not public: the interceptor needs a valid token and the service checks the caller is an admin. The chunk body is the raw bytes, read as a stream.
@RestController
@RequestMapping(WealthServiceConstants.MOVIE_BASE)
public class MovieUploadController {

	private static final KarthiLogger LOGGER = new KarthiLogger(MovieUploadController.class);

	private final IfMovieUploadService uploadService;
	private final ApiResponseTemplate responseTemplate;

	public MovieUploadController(IfMovieUploadService uploadService, ApiResponseTemplate responseTemplate) {
		this.uploadService = uploadService;
		this.responseTemplate = responseTemplate;
	}

	@PostMapping(WealthServiceConstants.MOVIE_UPLOAD_START)
	public ResponseEntity<ApiResponse<MovieDto, Void>> start(@RequestBody MovieUploadStartRequestDto request) throws KarthiException {
		LOGGER.info("Entering movie upload start");
		return responseTemplate.apires(uploadService.start(request), BaseError.Success);
	}

	@PutMapping(WealthServiceConstants.MOVIE_UPLOAD_CHUNK)
	public ResponseEntity<ApiResponse<MovieDto, Void>> chunk(@PathVariable("id") String id, @RequestParam("offset") long offset, HttpServletRequest request) throws KarthiException, IOException {
		return responseTemplate.apires(uploadService.chunk(id, offset, request.getContentLengthLong(), request.getInputStream()), BaseError.Success);
	}

	@PostMapping(WealthServiceConstants.MOVIE_UPLOAD_COMPLETE)
	public ResponseEntity<ApiResponse<MovieDto, Void>> complete(@PathVariable("id") String id) throws KarthiException {
		LOGGER.info("Entering movie upload complete");
		return responseTemplate.apires(uploadService.complete(id), BaseError.Success);
	}
}
