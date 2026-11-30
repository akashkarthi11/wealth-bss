package com.wealth.bss.common.model.dao;

import java.util.List;

import com.wealth.bss.common.model.entity.WealthAdvisorMessageEntity;
import com.wealth.bss.common.model.entity.WealthAdvisorStockEntity;

public interface IfWealthAdvisorDao {

	// Every Indian share the user holds (active holding) with the user's newest run of it and that run's report, by symbol.
	List<WealthAdvisorStockEntity> findStocks(String userId);

	// One run of this user with its report; null when the run is not this user's.
	WealthAdvisorStockEntity findRun(String runId, String userId);

	// The saved messages of a run, in order.
	List<WealthAdvisorMessageEntity> findMessages(String runId);

	// The newest run of this user for the symbol; null when never run.
	WealthAdvisorStockEntity findLatestRun(String userId, String symbol);
}
