package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.movie.MovieDto;
import com.wealth.common.model.dto.movie.MovieLinkRequestDto;

// Admin only. The BSS downloads an MP4 or WebM from a public http(s) link in the background; the list shows the progress and Cancel upload stops it.
public interface IfMovieLinkService {

	// Checks the address (never a private or internal one), quota and free space, allows one transfer at a time, and starts the download.
	MovieDto start(MovieLinkRequestDto request);
}
