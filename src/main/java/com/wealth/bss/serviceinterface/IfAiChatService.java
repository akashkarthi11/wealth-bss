package com.wealth.bss.serviceinterface;

import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.aichat.AiChatRequestDto;

import reactor.core.publisher.Flux;

public interface IfAiChatService {

	String ask(AiChatRequestDto request) throws KarthiException;

	// The same answer in pieces; the question is checked before the first piece.
	Flux<String> stream(AiChatRequestDto request) throws KarthiException;
}
