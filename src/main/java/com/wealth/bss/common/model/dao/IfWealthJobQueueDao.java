package com.wealth.bss.common.model.dao;

import java.util.List;
import java.util.Map;

import com.wealth.bss.common.model.entity.WealthJobQueueEntity;

// The job queue (wealth_job_queue): the work of the claude_agent handler for Settings > Claude work, read and added here.
public interface IfWealthJobQueueDao {

	// One item by id, or null.
	WealthJobQueueEntity findById(String id);

	// Adds a waiting item of this handler with the instruction and the asker's id; returns its id.
	String insertClaudeWork(String handlerKey, String instruction, String userId);


	// Running and waiting items first, then the newest; at most limit rows of this handler.
	List<WealthJobQueueEntity> findByHandler(String handlerKey, int limit);

	// Counts for this handler with the keys pending, running, stalled, done, failed and doneLast24h.
	Map<String, Integer> countByHandler(String handlerKey);
}
