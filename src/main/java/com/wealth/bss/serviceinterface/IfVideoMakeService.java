package com.wealth.bss.serviceinterface;

import java.util.Map;

import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;

// How and where each planned video is made: the owner's choices, the list of videos waiting, and what the maker laptop is told.
public interface IfVideoMakeService {

	// The owner's calls: make-view, make-channel, make-save, make-video; and the shots-* and publish-* calls of an AI video and of an upload from the app.
	AiCallResultDto owner(AiCallRequestDto request);

	// For the maker laptop: each planned video's makeAs, filmOn (device names), startFilming, joinIn and aiMark, by idea id;
	// for a cartoon or an AI video also fps, characters (names) and characterFrom (model or reference_images).
	Map<String, Map<String, Object>> forMaker(String userId);

	// Whether this channel of the user may have AI videos.
	boolean aiVideo(String userId, String channelId);
}
