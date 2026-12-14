package com.wealth.bss.serviceimplement;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthMovieDao;
import com.wealth.bss.common.model.entity.WealthMovieEntity;
import com.wealth.bss.config.MovieTicketSigner;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfMovieAccessService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.movie.MovieTicketDto;
import com.wealth.common.model.dto.movie.MovieTicketRequestDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class MovieAccessServiceImple implements IfMovieAccessService {

	private static final Duration UPLOAD_LIFETIME = Duration.ofHours(12);
	private static final Duration WATCH_LIFETIME = Duration.ofHours(6);

	private final IfRequestContextService requestContextService;
	private final IfWealthMovieDao movieDao;
	private final MovieTicketSigner signer;
	private final Path addressFile;

	public MovieAccessServiceImple(IfRequestContextService requestContextService, IfWealthMovieDao movieDao, MovieTicketSigner signer,
			@Value("${wealth.movies.address-file:/opt/wealth/movies/.address}") String addressFile) {
		this.requestContextService = requestContextService;
		this.movieDao = movieDao;
		this.signer = signer;
		this.addressFile = Path.of(addressFile);
	}

	@Override
	public MovieTicketDto ticket(MovieTicketRequestDto request) {
		if (request == null || request.getId() == null || request.getScope() == null || !request.getId().matches("[0-9a-fA-F-]{36}") || !signer.available()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		WealthMovieEntity movie = movieDao.findById(request.getId());
		if (movie == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		Duration lifetime;
		switch (request.getScope()) {
		case WealthServiceConstants.MOVIE_SCOPE_UPLOAD -> {
			requestContextService.requireMenu(WealthServiceConstants.MENU_MOVIES);
			if (!WealthServiceConstants.MOVIE_STATUS_UPLOADING.equals(movie.getStatus()) || !MovieServiceImple.mayManage(isAdmin(), movie, RequestHeaderUtil.getUserId())) {
				throw new KarthiException(BaseError.INVALID_REQUEST);
			}
			lifetime = UPLOAD_LIFETIME;
		}
		case WealthServiceConstants.MOVIE_SCOPE_DOWNLOAD -> {
			requestContextService.requireMenu(WealthServiceConstants.MENU_MOVIES);
			if (!WealthServiceConstants.MOVIE_STATUS_READY.equals(movie.getStatus())) {
				throw new KarthiException(BaseError.INVALID_REQUEST);
			}
			lifetime = WATCH_LIFETIME;
		}
		case WealthServiceConstants.MOVIE_SCOPE_WATCH -> {
			if (!WealthServiceConstants.MOVIE_STATUS_READY.equals(movie.getStatus()) || !isAdmin() && !movieDao.isPartyMember(movie.getId(), RequestHeaderUtil.getUserId())) {
				throw new KarthiException(BaseError.INVALID_REQUEST);
			}
			lifetime = WATCH_LIFETIME;
		}
		default -> throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		MovieTicketDto dto = new MovieTicketDto();
		dto.setTicket(signer.issue(request.getScope(), movie.getId(), RequestHeaderUtil.getUserId(), lifetime));
		dto.setBaseUrl(baseUrl());
		dto.setExpiresInSeconds((int) lifetime.toSeconds());
		return dto;
	}

	private boolean isAdmin() {
		try {
			requestContextService.requireAdmin();
			return true;
		} catch (KarthiException e) {
			return false;
		}
	}

	// The public https address of the movie file path (the tunnel), kept in a file the tunnel service writes; empty when it is not set up.
	private String baseUrl() {
		try {
			String value = Files.isRegularFile(addressFile) ? Files.readString(addressFile).trim() : "";
			return value.startsWith("https://") ? value.replaceAll("/+$", "") : "";
		} catch (IOException e) {
			return "";
		}
	}
}
