package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfVideoIdeaServiceContract;
import com.wealth.bss.serviceinterface.IfVideoChannelService;
import com.wealth.bss.serviceinterface.IfVideoIdeaService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoChannelsDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaDecisionDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaDto;
import com.wealth.common.model.dto.videoideas.VideoIdeasDto;

@RestController
public class VideoIdeaServiceController implements IfVideoIdeaServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(VideoIdeaServiceController.class);

	private final IfVideoIdeaService videoIdeaService;
	private final IfVideoChannelService videoChannelService;
	private final ApiResponseTemplate responseTemplate;

	public VideoIdeaServiceController(IfVideoIdeaService videoIdeaService, IfVideoChannelService videoChannelService, ApiResponseTemplate responseTemplate) {
		this.videoIdeaService = videoIdeaService;
		this.videoChannelService = videoChannelService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<VideoIdeasDto, Void>> view(String channelId) throws KarthiException {
		LOGGER.info("Entering Video ideas view");
		return responseTemplate.apires(videoIdeaService.view(channelId), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<VideoIdeasDto, Void>> gather(String channelId) throws KarthiException {
		LOGGER.info("Entering Video ideas gather");
		return responseTemplate.apires(videoIdeaService.gather(channelId), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<VideoIdeasDto, Void>> decide(VideoIdeaDecisionDto request) throws KarthiException {
		LOGGER.info("Entering Video ideas decide");
		return responseTemplate.apires(videoIdeaService.decide(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<VideoIdeasDto, Void>> add(VideoIdeaDto request) throws KarthiException {
		LOGGER.info("Entering Video ideas add");
		return responseTemplate.apires(videoIdeaService.add(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<VideoChannelsDto, Void>> channels() throws KarthiException {
		LOGGER.info("Entering Video channels list");
		return responseTemplate.apires(videoChannelService.list(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<VideoChannelsDto, Void>> saveChannel(VideoChannelDto request) throws KarthiException {
		LOGGER.info("Entering Video channel save");
		return responseTemplate.apires(videoChannelService.save(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<VideoChannelsDto, Void>> checkChannelYoutube(VideoChannelDto request) throws KarthiException {
		LOGGER.info("Entering Video channel YouTube sign-in check");
		return responseTemplate.apires(videoChannelService.checkYoutube(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<VideoChannelsDto, Void>> forgetChannelYoutube(VideoChannelDto request) throws KarthiException {
		LOGGER.info("Entering Video channel YouTube sign-in forget");
		return responseTemplate.apires(videoChannelService.forgetYoutube(request), BaseError.Success);
	}
}
