package com.wealth.bss.common.model.dao;

import java.sql.Timestamp;
import java.util.List;

import com.wealth.common.model.dto.invest.StockDto;

// The stock list (table wealth_stock_list): every listed share, shared by all users, replaced by the daily refresh.
public interface IfWealthStockListDao {

	// Saves the shares (adds new, updates changed) stamped with refreshedAt, then removes the rows an older refresh left that this one no longer lists. Returns the number saved.
	int replaceAll(List<StockDto> stocks, Timestamp refreshedAt);

	// The best matches: exchange empty for both; prefix is the upper-case text to find at the start of a symbol or name, wordPrefix the text at the start of a later word. Exact symbol first.
	List<StockDto> search(String exchange, String prefix, String wordPrefix, String exact, int limit);

	long count();

	// When the list was last refreshed; null while it is empty.
	Timestamp latestRefresh();
}
