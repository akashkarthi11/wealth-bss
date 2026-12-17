package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;

public interface IfAiChatServiceContract {

	@PostMapping(WealthServiceConstants.AI_CHAT_ASK)
	ResponseEntity<ApiResponse<String, Void>> ask(@RequestBody String prompt) throws KarthiException;
}
