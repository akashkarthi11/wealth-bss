package com.wealth.bss.serviceinterface;

import com.wealth.common.generic.KarthiException;

import reactor.core.publisher.Flux;

public interface IfAiChatService {

	String ask(String prompt) throws KarthiException;

	// The same answer in pieces; the question is checked before the first piece.
	Flux<String> stream(String prompt) throws KarthiException;
}
