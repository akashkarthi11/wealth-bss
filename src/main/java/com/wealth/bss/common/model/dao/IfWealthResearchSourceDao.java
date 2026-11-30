package com.wealth.bss.common.model.dao;

import java.util.List;

import com.wealth.bss.common.model.entity.WealthResearchSourceEntity;

public interface IfWealthResearchSourceDao {

	// Saves evidence shared by every run (no run id), one per ticker and address: a second save of the same address updates it. actor is "owner" or "cron". Returns the id.
	String saveShared(String actor, WealthResearchSourceEntity source);

	// true when shared evidence with this ticker and address is already stored.
	boolean existsShared(String ticker, String url);

	// The newest stored financial statement filed with NSE for each ticker (the latest reporting period), by ticker.
	List<WealthResearchSourceEntity> findLatestStatements();
}
