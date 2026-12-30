package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.videoideas.VideoChannelConnectDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoChannelsDto;

// The signed-in user's YouTube channels: the list, a new one, one's settings, pause and resume. Admin only.
public interface IfVideoChannelService {

	// The user's channels, each with its ideas still to decide and its next planned video.
	VideoChannelsDto list();

	// No id = a new channel; with an id = that channel's settings and its active mark. The list comes back; a note says why nothing was saved.
	VideoChannelsDto save(VideoChannelDto request);

	// Asks Google now whether the channel's kept YouTube sign-in still works; the list comes back with a note that says what was found.
	VideoChannelsDto checkYoutube(VideoChannelDto request);

	// Forgets the channel's kept YouTube sign-in. Google's own list of permissions is not changed.
	VideoChannelsDto forgetYoutube(VideoChannelDto request);

	// The id alone: note says what would go, nothing is removed. With the channel's own title: the channel, all that hangs on it and the AI keys made
	// only for it are removed for good, savedId is its id; keys shared with other channels lose it. YouTube itself is not touched.
	VideoChannelsDto remove(VideoChannelDto request);

	// Google's page for connecting the YouTube of one of the user's channels (id and redirectUri); a start not done says why in note.
	VideoChannelConnectDto connectYoutubeUrl(VideoChannelConnectDto request);

	// Finishes a connect with what Google sent back (code, state, redirectUri). Done = savedId is the channel; else note says why and nothing is kept.
	VideoChannelsDto connectYoutubeFinish(VideoChannelConnectDto request);

	// From the minute tick: every kept sign-in is asked of Google about once a day, in the background.
	void checkSigninsDue();
}
