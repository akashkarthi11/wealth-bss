package com.wealth.bss.serviceinterface;

import java.util.Map;

import com.wealth.common.model.dto.videoideas.AiCallResultDto;

// Upload to YouTube from the app: a video joined in the app goes up by the upload rules every AI key follows.
public interface IfVideoPublishService {

	boolean handles(String call);

	// The owner's calls: publish-text, publish-start, publish-state, publish-stop. The menu was already checked.
	AiCallResultDto owner(String userId, String call, Map<String, Object> data);

	// Whether this planned video's file is being sent just now.
	boolean sending(String ideaId);
}
