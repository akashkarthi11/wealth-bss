package com.wealth.bss.common.model.dao;

import java.util.List;
import java.util.Map;

import com.wealth.bss.common.model.entity.WealthDiscover2StockEntity;

// AI Discover 2: the scanned shares, the scans and the lists they ranked.
public interface IfWealthDiscover2Dao {

	// Writes the list with this day's figures; a share already known keeps its status and notes. Returns how many were written.
	int saveStocks(List<WealthDiscover2StockEntity> stocks);

	// Starts a new scan: earlier notes are dropped and the best screened shares that trade at least minTurnoverLacs, at most shortlistSize, are marked for evidence collection.
	void startScan(int shortlistSize, java.math.BigDecimal minTurnoverLacs);

	WealthDiscover2StockEntity findNextToCollect();

	WealthDiscover2StockEntity findNextToResearch();

	WealthDiscover2StockEntity find(String symbol);

	List<WealthDiscover2StockEntity> findByStatus(String status);

	List<WealthDiscover2StockEntity> findShortlist();

	List<WealthDiscover2StockEntity> findAll();

	void setStatus(String symbol, String status, String note);

	void markCollected(String symbol, String note);

	void bumpAttempts(String symbol, String note);

	void putNote(String symbol, String role, String noteJson);

	void markResearched(String symbol);

	// Makes sure the share is a stored instrument (the evidence is kept under it); returns its id.
	String ensureInstrument(String symbol, String name, String isin);

	// The saved value of a setting; null when none is saved (the deployed default is used).
	Integer findSetting(String key);

	void saveSetting(String key, int value);

	// Back to the deployed default.
	void deleteSetting(String key);

	Map<String, Integer> countByStatus();

	String insertScan(int universe, int shortlisted, String note);

	Map<String, Object> findOpenScan();

	Map<String, Object> findLatestScan();

	Map<String, Object> findLatestDoneScan();

	void setScanStatus(String scanId, String status, String note);

	void finishScan(String scanId, String status, String note, String topJson);

	int countSameIndustryHeld(String userId, String industry, String symbol);

	boolean isHeld(String userId, String symbol);
}
