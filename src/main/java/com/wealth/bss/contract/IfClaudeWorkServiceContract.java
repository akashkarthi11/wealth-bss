package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.claudework.ClaudeWorkResultDto;

// Admin only: the menu check is in the service.
public interface IfClaudeWorkServiceContract {

	@PostMapping(WealthServiceConstants.CLAUDE_WORK_LIST)
	ResponseEntity<ApiResponse<ClaudeWorkResultDto, Void>> list() throws KarthiException;
}
