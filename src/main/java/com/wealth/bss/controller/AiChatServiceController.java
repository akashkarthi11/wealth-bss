package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfAiChatServiceContract;
import com.wealth.bss.serviceinterface.IfAiChatService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;

@RestController
public class AiChatServiceController implements IfAiChatServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(AiChatServiceController.class);

	private final IfAiChatService aiChatService;
	private final ApiResponseTemplate responseTemplate;

	public AiChatServiceController(IfAiChatService aiChatService, ApiResponseTemplate responseTemplate) {
		this.aiChatService = aiChatService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<String, Void>> ask(String prompt) throws KarthiException {
		LOGGER.info("Entering ai chat ask");
		return responseTemplate.apires(aiChatService.ask(prompt), BaseError.Success);
	}
}
