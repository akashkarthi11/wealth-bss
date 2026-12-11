package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.movie.MovieActionRequestDto;
import com.wealth.common.model.dto.movie.MovieListDto;

// Admin only. Archive, restore and delete are manual; there is no due date.
public interface IfMovieService {

	// The movies and the movie disk figures.
	MovieListDto list();

	// Archive (ready to archived), restore (archived to ready) or delete (removes the file from the disk); returns the new list.
	MovieListDto act(MovieActionRequestDto request);
}
