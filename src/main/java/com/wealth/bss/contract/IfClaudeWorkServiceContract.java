package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.claudework.ClaudeWorkAddRequestDto;
import com.wealth.common.model.dto.claudework.ClaudeWorkResultDto;

// Admin only: the menu check is in the service.
public interface IfClaudeWorkServiceContract {

	@PostMapping(WealthServiceConstants.CLAUDE_WORK_LIST)
	ResponseEntity<ApiResponse<ClaudeWorkResultDto, Void>> list() throws KarthiException;

	@PostMapping(WealthServiceConstants.CLAUDE_WORK_ADD)
	ResponseEntity<ApiResponse<ClaudeWorkResultDto.Item, Void>> add(@RequestBody ClaudeWorkAddRequestDto request) throws KarthiException;
}
