package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.movie.MovieTicketDto;
import com.wealth.common.model.dto.movie.MovieTicketRequestDto;

// Hands out the short-lived ticket for the movie address. Upload: an admin, while the movie is uploading. Watch: an admin, or a member of an open party playing it.
public interface IfMovieAccessService {

	MovieTicketDto ticket(MovieTicketRequestDto request);
}
