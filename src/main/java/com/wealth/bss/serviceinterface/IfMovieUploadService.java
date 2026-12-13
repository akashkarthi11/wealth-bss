package com.wealth.bss.serviceinterface;

import java.io.InputStream;

import com.wealth.common.model.dto.movie.MovieDto;
import com.wealth.common.model.dto.movie.MovieUploadStartRequestDto;

// Admin only. A file arrives in chunks written straight to the movie disk, so a dropped connection can resume at the saved offset.
public interface IfMovieUploadService {

	// Checks the name, size, quota and free space, allows one upload at a time, and opens the movie in the uploading state.
	MovieDto start(MovieUploadStartRequestDto request);

	// Writes the next chunk at offset (which must equal the bytes already saved) and returns the movie with the new count. The caller has checked an upload ticket.
	MovieDto chunk(String id, long offset, long contentLength, InputStream body);

	// Checks every byte arrived and the file is MP4 or WebM (H.265 is kept; only some browsers play it); the movie becomes ready, or failed with a reason.
	MovieDto complete(String id);
}
