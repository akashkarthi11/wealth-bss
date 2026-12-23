package com.wealth.bss.common.model.dao;

import java.math.BigDecimal;
import java.util.List;

import com.wealth.bss.common.model.entity.WealthOrderBlockScanEntity;
import com.wealth.bss.config.AngelOneClient.Bar;

public interface IfWealthOrderBlockDao {

	// Saves the latest scan of one share (replaces the one before) and stamps it now.
	void upsert(WealthOrderBlockScanEntity scan);

	// Every share's latest scan, best score first.
	List<WealthOrderBlockScanEntity> findAll();

	// Saves the AI agent's verdict on one share (the scan's own columns are not touched); day is the Indian date it was made.
	void saveVerdict(String symbol, String verdict, int confidence, String rationale, String detail, String model, String day);

	// How many shares have a scan.
	long count();

	// One check of a share kept for the outcome record (one per share per day): what the AI said and the price at that moment. business and fit are the fundamentals reading, null when there was none.
	void recordCheck(String symbol, String day, String bias, String verdict, int confidence, String group, String business, String fit, BigDecimal basePrice, BigDecimal zoneLow, BigDecimal zoneHigh);

	// The checks whose result is not known yet, oldest first.
	List<OpenCheck> findOpenChecks();

	// Fills the result of one check (direction-adjusted percentages); a check already resolved is left as it is.
	void resolveCheck(String id, String day, BigDecimal endPrice, BigDecimal returnPct, BigDecimal bestPct, BigDecimal worstPct, boolean worked);

	// Stores candles of one share and timeframe (ONE_DAY, FIFTEEN_MINUTE) with the source they came from; a candle already stored is replaced only when its figures differ. Returns how many were written.
	int saveCandles(String symbol, String timeframe, String source, List<Bar> bars);

	// The stored candles of one share and timeframe from a moment on (text with its offset, e.g. 2026-12-01T00:00:00+05:30), oldest first, time written as the sources write it.
	List<Bar> findCandles(String symbol, String timeframe, String from);

	// Removes every stored candle of one share and timeframe (its history was re-priced, so it is taken again).
	void deleteCandles(String symbol, String timeframe);

	// Removes the candles of a timeframe that started before a moment; returns how many.
	int pruneCandles(String timeframe, String before);

	record OpenCheck(String id, String symbol, String checkedOn, String bias, BigDecimal basePrice, int horizonDays) {
	}
}
