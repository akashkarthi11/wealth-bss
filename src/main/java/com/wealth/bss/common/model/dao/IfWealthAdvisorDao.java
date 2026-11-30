package com.wealth.bss.common.model.dao;

import java.util.List;

import com.wealth.bss.common.model.entity.WealthAdvisorMessageEntity;
import com.wealth.bss.common.model.entity.WealthAdvisorStockEntity;

public interface IfWealthAdvisorDao {

	// Every Indian share anyone holds (active holding) with the newest run of it (by anyone) and that run's report, by symbol. The same for every user.
	List<WealthAdvisorStockEntity> findStocks();

	// One run with its report; null when there is no such run.
	WealthAdvisorStockEntity findRun(String runId);

	// The saved messages of a run, in order.
	List<WealthAdvisorMessageEntity> findMessages(String runId);

	// The newest run of the symbol, by anyone; null when never run.
	WealthAdvisorStockEntity findLatestRun(String symbol);

	// A user who holds the stock (the preferred user when they hold it); null when nobody does. The AI agent starts a run only for a holder.
	String findHolder(String symbol, String preferredUserId);

	// The stocks someone holds that have no run at all yet (symbol and one holder), by symbol.
	List<WealthAdvisorStockEntity> findNewStocks();
}
