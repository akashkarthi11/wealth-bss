package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfAiCallServiceContract;
import com.wealth.bss.serviceinterface.IfAiAccessService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;

@RestController
public class AiCallServiceController implements IfAiCallServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(AiCallServiceController.class);

	private final IfAiAccessService aiAccessService;
	private final ApiResponseTemplate responseTemplate;

	public AiCallServiceController(IfAiAccessService aiAccessService, ApiResponseTemplate responseTemplate) {
		this.aiAccessService = aiAccessService;
		this.responseTemplate = responseTemplate;
	}

	// The key is never logged.
	@Override
	public ResponseEntity<ApiResponse<AiCallResultDto, Void>> call(AiCallRequestDto request) throws KarthiException {
		LOGGER.info("Entering AI key call");
		return responseTemplate.apires(aiAccessService.call(request), BaseError.Success);
	}
}
