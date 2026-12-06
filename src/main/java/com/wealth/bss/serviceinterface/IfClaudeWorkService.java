package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.claudework.ClaudeWorkAddRequestDto;
import com.wealth.common.model.dto.claudework.ClaudeWorkResultDto;

public interface IfClaudeWorkService {

	// Admin: adds a waiting item for the agents. CLAUDE_WORK_INVALID (empty or over 1000 characters), CLAUDE_WORK_QUEUE_FULL (20 waiting or running already). ADMIN_ONLY_ACTION.
	ClaudeWorkResultDto.Item add(ClaudeWorkAddRequestDto request);

	// Admin, read only: the counts, the agents working now and the newest work items of the claude_agent handler. ADMIN_ONLY_ACTION.
	ClaudeWorkResultDto list();
}
