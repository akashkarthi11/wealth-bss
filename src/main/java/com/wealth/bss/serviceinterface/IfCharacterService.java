package com.wealth.bss.serviceinterface;

import java.util.List;
import java.util.Map;

import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;

public interface IfCharacterService {

	// The owner's Characters screen: list, create, ref, send, approve, changes, takeback, delete, file, jobs.
	AiCallResultDto owner(AiCallRequestDto request);

	// A laptop's design-* and character-* calls; the key was already checked.
	AiCallResultDto laptop(String userId, String laptopId, String call, Map<String, Object> data);

	// What an AI shot needs of these characters, in the order given: id, name, details and the reference images that may guide an AI video.
	List<Map<String, Object>> aiBrief(String userId, List<String> ids);
}
