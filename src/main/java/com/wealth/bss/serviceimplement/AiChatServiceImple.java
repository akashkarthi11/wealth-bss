package com.wealth.bss.serviceimplement;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfAiChatService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;

import reactor.core.publisher.Flux;

@Service
public class AiChatServiceImple implements IfAiChatService {

	private static final KarthiLogger LOGGER = new KarthiLogger(AiChatServiceImple.class);

	private final ChatClient chatClient;

	public AiChatServiceImple(ChatClient.Builder chatClientBuilder) {
		this.chatClient = chatClientBuilder.build();
	}

	@Override
	public String ask(String prompt) throws KarthiException {
		check(prompt);
		LOGGER.info("Start ai chat ask");
		return chatClient.prompt().user(prompt).call().content();
	}

	@Override
	public Flux<String> stream(String prompt) throws KarthiException {
		check(prompt);
		LOGGER.info("Start ai chat stream");
		return chatClient.prompt().user(prompt).stream().content();
	}

	private static void check(String prompt) {
		if (prompt == null || prompt.isBlank() || prompt.length() > WealthServiceConstants.AI_CHAT_PROMPT_MAX) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
	}
}
