package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.claudework.ClaudeWorkResultDto;

public interface IfClaudeWorkService {

	// Admin, read only: the counts, the agents working now and the newest work items of the claude_agent handler. ADMIN_ONLY_ACTION.
	ClaudeWorkResultDto list();
}
