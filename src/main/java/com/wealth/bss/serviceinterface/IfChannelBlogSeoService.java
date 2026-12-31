package com.wealth.bss.serviceinterface;

import java.time.Instant;

import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoChannelsDto;

// The SEO the app does by itself for a channel's connected blog: "Read next" links, the look at every online post, and Google Search.
public interface IfChannelBlogSeoService {

	// Starts a run now for one of the user's own channels; the answer says whether it started.
	VideoChannelsDto run(VideoChannelDto request);

	// From the hourly look: runs every blog whose run is due (once a day, or a post went online since the last run).
	void runDue(Instant now);
}
