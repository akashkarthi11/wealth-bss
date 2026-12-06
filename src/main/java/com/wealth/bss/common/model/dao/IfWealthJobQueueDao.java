package com.wealth.bss.common.model.dao;

import java.util.List;
import java.util.Map;

import com.wealth.bss.common.model.entity.WealthJobQueueEntity;

// The job queue (wealth_job_queue), read only here: the work of the claude_agent handler for Settings > Claude work.
public interface IfWealthJobQueueDao {

	// Running and waiting items first, then the newest; at most limit rows of this handler.
	List<WealthJobQueueEntity> findByHandler(String handlerKey, int limit);

	// Counts for this handler with the keys pending, running, stalled, done, failed and doneLast24h.
	Map<String, Integer> countByHandler(String handlerKey);
}
