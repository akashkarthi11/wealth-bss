package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfVideoIdeaServiceContract;
import com.wealth.bss.serviceinterface.IfAiAccessService;
import com.wealth.bss.serviceinterface.IfChannelBlogSeoService;
import com.wealth.bss.serviceinterface.IfChannelBlogService;
import com.wealth.bss.serviceinterface.IfCharacterService;
import com.wealth.bss.serviceinterface.IfRenderCloudService;
import com.wealth.bss.serviceinterface.IfRenderService;
import com.wealth.bss.serviceinterface.IfVideoMakeService;
import com.wealth.bss.serviceinterface.IfVideoChannelService;
import com.wealth.bss.serviceinterface.IfVideoGuideService;
import com.wealth.bss.serviceinterface.IfVideoIdeaService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.model.dto.videoideas.AiKeyDto;
import com.wealth.common.model.dto.videoideas.AiKeysDto;
import com.wealth.common.model.dto.videoideas.VideoChannelConnectDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoChannelsDto;
import com.wealth.common.model.dto.videoideas.VideoGuideDto;
import com.wealth.common.model.dto.videoideas.VideoGuidesDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaDecisionDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaDto;
import com.wealth.common.model.dto.videoideas.VideoIdeasDto;

@RestController
public class VideoIdeaServiceController implements IfVideoIdeaServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(VideoIdeaServiceController.class);

	private final IfVideoIdeaService videoIdeaService;
	private final IfVideoChannelService videoChannelService;
	private final IfAiAccessService aiAccessService;
	private final IfRenderService renderService;
	private final IfRenderCloudService renderCloudService;
	private final IfVideoMakeService videoMakeService;
	private final IfCharacterService characterService;
	private final IfVideoGuideService videoGuideService;
	private final IfChannelBlogService channelBlogService;
	private final IfChannelBlogSeoService channelBlogSeoService;
	private final ApiResponseTemplate responseTemplate;

	public VideoIdeaServiceController(IfVideoIdeaService videoIdeaService, IfVideoChannelService videoChannelService, IfAiAccessService aiAccessService, IfVideoGuideService videoGuideService,
			ApiResponseTemplate responseTemplate, IfRenderService renderService, IfCharacterService characterService, IfChannelBlogService channelBlogService,
			IfChannelBlogSeoService channelBlogSeoService, IfRenderCloudService renderCloudService, IfVideoMakeService videoMakeService) {
		this.videoMakeService = videoMakeService;
		this.renderCloudService = renderCloudService;
		this.channelBlogService = channelBlogService;
		this.channelBlogSeoService = channelBlogSeoService;
		this.characterService = characterService;
		this.renderService = renderService;
		this.videoIdeaService = videoIdeaService;
		this.videoChannelService = videoChannelService;
		this.aiAccessService = aiAccessService;
		this.videoGuideService = videoGuideService;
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

	@Override
	public ResponseEntity<ApiResponse<VideoChannelsDto, Void>> removeChannel(VideoChannelDto request) throws KarthiException {
		LOGGER.info("Entering Video channel remove");
		return responseTemplate.apires(videoChannelService.remove(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<VideoChannelConnectDto, Void>> channelYoutubeConnectUrl(VideoChannelConnectDto request) throws KarthiException {
		LOGGER.info("Entering Video channel YouTube connect start");
		return responseTemplate.apires(videoChannelService.connectYoutubeUrl(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<VideoChannelsDto, Void>> channelYoutubeConnectFinish(VideoChannelConnectDto request) throws KarthiException {
		LOGGER.info("Entering Video channel YouTube connect finish");
		return responseTemplate.apires(videoChannelService.connectYoutubeFinish(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<VideoChannelConnectDto, Void>> channelBlogConnectUrl(VideoChannelConnectDto request) throws KarthiException {
		LOGGER.info("Entering Video channel blog connect start");
		return responseTemplate.apires(channelBlogService.connectUrl(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<VideoChannelsDto, Void>> channelBlogConnectFinish(VideoChannelConnectDto request) throws KarthiException {
		LOGGER.info("Entering Video channel blog connect finish");
		return responseTemplate.apires(channelBlogService.connectFinish(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<VideoChannelsDto, Void>> setChannelBlog(VideoChannelDto request) throws KarthiException {
		LOGGER.info("Entering Video channel blog set");
		return responseTemplate.apires(channelBlogService.set(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<VideoChannelsDto, Void>> channelBlogs(VideoChannelDto request) throws KarthiException {
		LOGGER.info("Entering Video channel blogs");
		return responseTemplate.apires(channelBlogService.blogs(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<VideoChannelsDto, Void>> channelBlogPosts(VideoChannelDto request) throws KarthiException {
		LOGGER.info("Entering Video channel blog posts");
		return responseTemplate.apires(channelBlogService.posts(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<VideoChannelsDto, Void>> checkChannelBlog(VideoChannelDto request) throws KarthiException {
		LOGGER.info("Entering Video channel blog check");
		return responseTemplate.apires(channelBlogService.check(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<VideoChannelsDto, Void>> forgetChannelBlog(VideoChannelDto request) throws KarthiException {
		LOGGER.info("Entering Video channel blog forget");
		return responseTemplate.apires(channelBlogService.forget(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<VideoChannelsDto, Void>> runChannelBlogSeo(VideoChannelDto request) throws KarthiException {
		LOGGER.info("Entering Video channel blog SEO run");
		return responseTemplate.apires(channelBlogSeoService.run(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<AiKeysDto, Void>> aiKeys() throws KarthiException {
		LOGGER.info("Entering AI keys list");
		return responseTemplate.apires(aiAccessService.view(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<AiKeysDto, Void>> createAiKey(AiKeyDto request) throws KarthiException {
		LOGGER.info("Entering AI key create");
		return responseTemplate.apires(aiAccessService.create(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<AiKeysDto, Void>> revokeAiKey(AiKeyDto request) throws KarthiException {
		LOGGER.info("Entering AI key cut");
		return responseTemplate.apires(aiAccessService.revoke(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<AiKeysDto, Void>> removeAiKey(AiKeyDto request) throws KarthiException {
		LOGGER.info("Entering AI key remove");
		return responseTemplate.apires(aiAccessService.remove(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<AiKeysDto, Void>> aiKeyCalls(AiKeyDto request) throws KarthiException {
		LOGGER.info("Entering AI key calls");
		return responseTemplate.apires(aiAccessService.calls(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<VideoGuidesDto, Void>> guides(VideoGuideDto request) throws KarthiException {
		LOGGER.info("Entering Video guides view");
		return responseTemplate.apires(videoGuideService.view(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<VideoGuidesDto, Void>> saveGuide(VideoGuideDto request) throws KarthiException {
		LOGGER.info("Entering Video guide save");
		return responseTemplate.apires(videoGuideService.save(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<VideoGuidesDto, Void>> restoreGuide(VideoGuideDto request) throws KarthiException {
		LOGGER.info("Entering Video guide put back");
		return responseTemplate.apires(videoGuideService.restore(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<AiCallResultDto, Void>> renderLaptops() throws KarthiException {
		return responseTemplate.apires(renderService.view(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<AiCallResultDto, Void>> renderLaptopCreate(AiKeyDto request) throws KarthiException {
		return responseTemplate.apires(renderService.create(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<AiCallResultDto, Void>> renderLaptopRevoke(AiKeyDto request) throws KarthiException {
		return responseTemplate.apires(renderService.revoke(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<AiCallResultDto, Void>> characters(com.wealth.common.model.dto.videoideas.AiCallRequestDto request) throws KarthiException {
		return responseTemplate.apires(characterService.owner(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<AiCallResultDto, Void>> renderLaptopRemove(AiKeyDto request) throws KarthiException {
		return responseTemplate.apires(renderService.remove(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<AiCallResultDto, Void>> renderCloud(com.wealth.common.model.dto.videoideas.AiCallRequestDto request) throws KarthiException {
		// The same route carries the calls about how and where a planned video is made, and the owner's change to an idea.
		String call = request == null || request.getCall() == null ? "" : request.getCall();
		if ("idea-edit".equals(call)) {
			return responseTemplate.apires(videoIdeaService.edit(request), BaseError.Success);
		}
		return responseTemplate.apires(call.startsWith("make-") ? videoMakeService.owner(request) : renderCloudService.owner(request), BaseError.Success);
	}
}
