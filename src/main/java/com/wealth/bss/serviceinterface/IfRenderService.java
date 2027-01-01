package com.wealth.bss.serviceinterface;

import java.io.IOException;
import java.util.Map;

import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.model.dto.videoideas.AiKeyDto;

// Render laptops: the owner adds and cuts them; a laptop calls with its key to take, send and collect parts of a video.
public interface IfRenderService {

	AiCallResultDto view();

	AiCallResultDto create(AiKeyDto request);

	AiCallResultDto revoke(AiKeyDto request);

	AiCallResultDto remove(AiKeyDto request);

	AiCallResultDto call(AiCallRequestDto request);

	// A piece of a video joined in the app (bytes as base64, and size), for its owner; null when there is none.
	Map<String, Object> videoPiece(String userId, String jobId, long offset) throws IOException;

	// Removes joined videos that are no longer needed, and any of this planned video (may be empty).
	void tidy(String userId, String ideaId) throws IOException;
}
