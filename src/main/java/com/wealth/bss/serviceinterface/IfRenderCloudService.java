package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;

// Online graphics (Kaggle) on the Render laptops screen: the owner's key, and the sessions the app starts when video parts wait.
public interface IfRenderCloudService {

	// The owner's calls: view, save, settings, test, stop, remove.
	AiCallResultDto owner(AiCallRequestDto request);

	// The timed check of every key: start a session for waiting parts, and close one that ended.
	void tick();
}
