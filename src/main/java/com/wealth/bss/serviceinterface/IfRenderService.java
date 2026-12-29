package com.wealth.bss.serviceinterface;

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
}
