package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfClaudeWorkServiceContract;
import com.wealth.bss.serviceinterface.IfClaudeWorkService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.claudework.ClaudeWorkAddRequestDto;
import com.wealth.common.model.dto.claudework.ClaudeWorkResultDto;

@RestController
public class ClaudeWorkServiceController implements IfClaudeWorkServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(ClaudeWorkServiceController.class);

	private final IfClaudeWorkService claudeWorkService;
	private final ApiResponseTemplate responseTemplate;

	public ClaudeWorkServiceController(IfClaudeWorkService claudeWorkService, ApiResponseTemplate responseTemplate) {
		this.claudeWorkService = claudeWorkService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<ClaudeWorkResultDto, Void>> list() throws KarthiException {
		LOGGER.info("Entering claude work list");
		return responseTemplate.apires(claudeWorkService.list(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ClaudeWorkResultDto.Item, Void>> add(ClaudeWorkAddRequestDto request) throws KarthiException {
		LOGGER.info("Entering claude work add");
		return responseTemplate.apires(claudeWorkService.add(request), BaseError.Success);
	}
}
