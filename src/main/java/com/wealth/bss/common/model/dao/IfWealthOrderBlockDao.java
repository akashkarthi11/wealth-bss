package com.wealth.bss.common.model.dao;

import java.util.List;

import com.wealth.bss.common.model.entity.WealthOrderBlockScanEntity;

public interface IfWealthOrderBlockDao {

	// Saves the latest scan of one share (replaces the one before) and stamps it now.
	void upsert(WealthOrderBlockScanEntity scan);

	// Every share's latest scan, best score first.
	List<WealthOrderBlockScanEntity> findAll();

	// Saves the AI agent's verdict on one share (the scan's own columns are not touched); day is the Indian date it was made.
	void saveVerdict(String symbol, String verdict, int confidence, String rationale, String detail, String model, String day);

	// How many shares have a scan.
	long count();
}
