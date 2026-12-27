package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoChannelsDto;

// The signed-in user's YouTube channels: the list, a new one, one's settings, pause and resume. Admin only.
public interface IfVideoChannelService {

	// The user's channels, each with its ideas still to decide and its next planned video.
	VideoChannelsDto list();

	// No id = a new channel; with an id = that channel's settings and its active mark. The list comes back; a note says why nothing was saved.
	VideoChannelsDto save(VideoChannelDto request);
}
