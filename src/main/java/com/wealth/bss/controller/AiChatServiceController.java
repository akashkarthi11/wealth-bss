package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfAiChatServiceContract;
import com.wealth.bss.serviceinterface.IfAiChatService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.aichat.AiChatRequestDto;

import reactor.core.publisher.Flux;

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
	public Flux<ServerSentEvent<String>> stream(AiChatRequestDto request) throws KarthiException {
		LOGGER.info("Entering ai chat stream");
		return aiChatService.stream(request).map(piece -> ServerSentEvent.builder(piece).build())
				.onErrorResume(error -> {
					LOGGER.warn("ai chat stream failed " + error.getClass().getSimpleName());
					return Flux.just(ServerSentEvent.builder("The answer could not be completed.").event("error").build());
				});
	}

	@Override
	public ResponseEntity<ApiResponse<String, Void>> ask(AiChatRequestDto request) throws KarthiException {
		LOGGER.info("Entering ai chat ask");
		return responseTemplate.apires(aiChatService.ask(request), BaseError.Success);
	}
}
