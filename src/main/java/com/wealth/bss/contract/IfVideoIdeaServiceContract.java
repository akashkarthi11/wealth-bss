package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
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

	// The id alone = what would go, nothing removed; the id and the channel's own title = the channel is removed for good.
	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_CHANNEL_REMOVE)
	ResponseEntity<ApiResponse<VideoChannelsDto, Void>> removeChannel(@RequestBody VideoChannelDto request) throws KarthiException;

	// id and redirectUri; the answer carries Google's page in url.
	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_CHANNEL_YOUTUBE_CONNECT_URL)
	ResponseEntity<ApiResponse<VideoChannelConnectDto, Void>> channelYoutubeConnectUrl(@RequestBody VideoChannelConnectDto request) throws KarthiException;

	// code, state and redirectUri as Google sent them back.
	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_CHANNEL_YOUTUBE_CONNECT_FINISH)
	ResponseEntity<ApiResponse<VideoChannelsDto, Void>> channelYoutubeConnectFinish(@RequestBody VideoChannelConnectDto request) throws KarthiException;

	// A channel's own blog. id and redirectUri; the answer carries Google's page in url.
	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_CHANNEL_BLOG_CONNECT_URL)
	ResponseEntity<ApiResponse<VideoChannelConnectDto, Void>> channelBlogConnectUrl(@RequestBody VideoChannelConnectDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_CHANNEL_BLOG_CONNECT_FINISH)
	ResponseEntity<ApiResponse<VideoChannelsDto, Void>> channelBlogConnectFinish(@RequestBody VideoChannelConnectDto request) throws KarthiException;

	// id with blogId = choose that blog; id without blogId = the switch as blogOn says.
	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_CHANNEL_BLOG_SET)
	ResponseEntity<ApiResponse<VideoChannelsDto, Void>> setChannelBlog(@RequestBody VideoChannelDto request) throws KarthiException;

	// Only the id is read in these four.
	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_CHANNEL_BLOG_BLOGS)
	ResponseEntity<ApiResponse<VideoChannelsDto, Void>> channelBlogs(@RequestBody VideoChannelDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_CHANNEL_BLOG_POSTS)
	ResponseEntity<ApiResponse<VideoChannelsDto, Void>> channelBlogPosts(@RequestBody VideoChannelDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_CHANNEL_BLOG_CHECK)
	ResponseEntity<ApiResponse<VideoChannelsDto, Void>> checkChannelBlog(@RequestBody VideoChannelDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_CHANNEL_BLOG_FORGET)
	ResponseEntity<ApiResponse<VideoChannelsDto, Void>> forgetChannelBlog(@RequestBody VideoChannelDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_CHANNEL_BLOG_SEO)
	ResponseEntity<ApiResponse<VideoChannelsDto, Void>> runChannelBlogSeo(@RequestBody VideoChannelDto request) throws KarthiException;

	// The AI keys of the signed-in user. The key itself is in the answer to a create only, the one time it is shown.
	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_RENDER)
	ResponseEntity<ApiResponse<AiCallResultDto, Void>> renderLaptops() throws KarthiException;

	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_RENDER_CREATE)
	ResponseEntity<ApiResponse<AiCallResultDto, Void>> renderLaptopCreate(@RequestBody(required = false) AiKeyDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_RENDER_REVOKE)
	ResponseEntity<ApiResponse<AiCallResultDto, Void>> renderLaptopRevoke(@RequestBody(required = false) AiKeyDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_CHARACTERS)
	ResponseEntity<ApiResponse<AiCallResultDto, Void>> characters(@RequestBody(required = false) com.wealth.common.model.dto.videoideas.AiCallRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_RENDER_REMOVE)
	ResponseEntity<ApiResponse<AiCallResultDto, Void>> renderLaptopRemove(@RequestBody(required = false) AiKeyDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_RENDER_CLOUD)
	ResponseEntity<ApiResponse<AiCallResultDto, Void>> renderCloud(@RequestBody(required = false) com.wealth.common.model.dto.videoideas.AiCallRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_AI_KEYS)
	ResponseEntity<ApiResponse<AiKeysDto, Void>> aiKeys() throws KarthiException;

	// name and channelIds (empty = every channel).
	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_AI_KEY_CREATE)
	ResponseEntity<ApiResponse<AiKeysDto, Void>> createAiKey(@RequestBody AiKeyDto request) throws KarthiException;

	// Only the id is read.
	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_AI_KEY_REVOKE)
	ResponseEntity<ApiResponse<AiKeysDto, Void>> revokeAiKey(@RequestBody AiKeyDto request) throws KarthiException;

	// Only the id is read. The key goes for good, with the log of its calls.
	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_AI_KEY_REMOVE)
	ResponseEntity<ApiResponse<AiKeysDto, Void>> removeAiKey(@RequestBody AiKeyDto request) throws KarthiException;

	// The newest calls; with an id, of that key only.
	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_AI_KEY_CALLS)
	ResponseEntity<ApiResponse<AiKeysDto, Void>> aiKeyCalls(@RequestBody(required = false) AiKeyDto request) throws KarthiException;

	// channelId (none = the first channel) and, for the list of versions, kind.
	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_GUIDES)
	ResponseEntity<ApiResponse<VideoGuidesDto, Void>> guides(@RequestBody(required = false) VideoGuideDto request) throws KarthiException;

	// channelId, kind and body: saved as a new version.
	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_GUIDE_SAVE)
	ResponseEntity<ApiResponse<VideoGuidesDto, Void>> saveGuide(@RequestBody VideoGuideDto request) throws KarthiException;

	// channelId, kind and version: the text of that version is saved as a new version.
	@PostMapping(WealthServiceConstants.VIDEO_IDEAS_GUIDE_RESTORE)
	ResponseEntity<ApiResponse<VideoGuidesDto, Void>> restoreGuide(@RequestBody VideoGuideDto request) throws KarthiException;
}
