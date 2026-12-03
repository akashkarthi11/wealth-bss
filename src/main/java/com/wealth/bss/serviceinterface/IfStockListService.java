package com.wealth.bss.serviceinterface;

import java.util.List;
import java.util.function.BooleanSupplier;

import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.invest.StockListDto;
import com.wealth.common.model.dto.invest.StockSearchRequestDto;

// The list of every listed share (NSE and BSE), kept from Angel One instrument master and refreshed once a day.
public interface IfStockListService {

	// The best matches for the text (symbol or the start of a word in the name); an empty text lists the first shares. Any signed-in user.
	StockListDto search(StockSearchRequestDto request) throws KarthiException;

	// Downloads the master and replaces the list. True when the list was replaced; a failure is logged and leaves the old list as it was.
	boolean refresh();

	// The refresh, as a task for the timed job, when the stored list is older than a day (empty otherwise; checked at most once an hour).
	List<BooleanSupplier> dueTasks();
}
