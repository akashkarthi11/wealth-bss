package com.wealth.bss.common.model.dao;

import java.util.List;

import com.wealth.bss.common.model.entity.WealthOrderBlockScanEntity;

public interface IfWealthOrderBlockDao {

	// Saves the latest scan of one share (replaces the one before) and stamps it now.
	void upsert(WealthOrderBlockScanEntity scan);

	// Every share's latest scan, best score first.
	List<WealthOrderBlockScanEntity> findAll();

	// How many shares have a scan.
	long count();
}
