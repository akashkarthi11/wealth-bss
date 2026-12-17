package com.wealth.bss.contract;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;

import reactor.core.publisher.Flux;

public interface IfAiChatServiceContract {

	@PostMapping(WealthServiceConstants.AI_CHAT_ASK)
	ResponseEntity<ApiResponse<String, Void>> ask(@RequestBody String prompt) throws KarthiException;

	// The answer in pieces as it is written (server-sent events). A refused question answers the usual envelope before any piece.
	@PostMapping(value = WealthServiceConstants.AI_CHAT_STREAM, produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	Flux<ServerSentEvent<String>> stream(@RequestBody String prompt) throws KarthiException;
}
