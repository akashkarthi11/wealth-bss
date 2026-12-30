package com.wealth.bss.serviceinterface;

import java.util.Map;

import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;

public interface IfCharacterService {

	// The owner's Characters screen: list, create, ref, send, approve, changes, takeback, delete, file, jobs.
	AiCallResultDto owner(AiCallRequestDto request);

	// A laptop's design-* and character-* calls; the key was already checked.
	AiCallResultDto laptop(String userId, String laptopId, String call, Map<String, Object> data);
}
