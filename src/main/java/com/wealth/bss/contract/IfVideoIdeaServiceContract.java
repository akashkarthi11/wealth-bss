package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoChannelsDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaDecisionDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaDto;
import com.wealth.common.model.dto.videoideas.VideoIdeasDto;

// Video ideas, for admins only (the service checks the caller's role). channelId = one of the caller's channels; none sent = the first.
@RequestMapping(WealthServiceConstants.VIDEO_IDEAS_BASE)
public interface IfVideoIdeaServiceContract {

	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_VIEW)
	ResponseEntity<ApiResponse<VideoIdeasDto, Void>> view(@RequestParam(value = WealthServiceConstants.VIDEO_IDEAS_CHANNEL_PARAM, required = false) String channelId) throws KarthiException;

	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_GATHER)
	ResponseEntity<ApiResponse<VideoIdeasDto, Void>> gather(@RequestParam(value = WealthServiceConstants.VIDEO_IDEAS_CHANNEL_PARAM, required = false) String channelId) throws KarthiException;

	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_DECIDE)
	ResponseEntity<ApiResponse<VideoIdeasDto, Void>> decide(@RequestBody VideoIdeaDecisionDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_ADD)
	ResponseEntity<ApiResponse<VideoIdeasDto, Void>> add(@RequestBody VideoIdeaDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_CHANNELS)
	ResponseEntity<ApiResponse<VideoChannelsDto, Void>> channels() throws KarthiException;

	// No id = a new channel; with an id = that channel's settings and its active mark.
	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_CHANNEL_SAVE)
	ResponseEntity<ApiResponse<VideoChannelsDto, Void>> saveChannel(@RequestBody VideoChannelDto request) throws KarthiException;

	// Only the id is read.
	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_CHANNEL_YOUTUBE_CHECK)
	ResponseEntity<ApiResponse<VideoChannelsDto, Void>> checkChannelYoutube(@RequestBody VideoChannelDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_CHANNEL_YOUTUBE_FORGET)
	ResponseEntity<ApiResponse<VideoChannelsDto, Void>> forgetChannelYoutube(@RequestBody VideoChannelDto request) throws KarthiException;
}
