package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;

// The one call an AI makes with its key. No sign-in: the key in the request is the proof, and the service checks it on every call.
@RequestMapping(WealthServiceConstants.AI_KEY_BASE)
public interface IfAiCallServiceContract {

	// Always answers Success; the result's code says ok or why not.
	@PostMapping(WealthServiceConstants.AI_KEY_CALL)
	ResponseEntity<ApiResponse<AiCallResultDto, Void>> call(@RequestBody AiCallRequestDto request) throws KarthiException;
}
