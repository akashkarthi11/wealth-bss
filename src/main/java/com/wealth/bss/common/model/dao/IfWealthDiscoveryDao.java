package com.wealth.bss.common.model.dao;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;

import com.wealth.bss.common.model.entity.WealthDiscoveryIdeaEntity;
import com.wealth.bss.common.model.entity.WealthDiscoveryProgressEntity;
import com.wealth.bss.common.model.entity.WealthDiscoveryStockEntity;

public interface IfWealthDiscoveryDao {

	// Saves the index list with its ranking figures (symbol, name, industry, isin, closePrice, high52w, low52w, score) and marks every other share as no longer in the index. Returns how many were saved.
	int saveUniverse(List<WealthDiscoveryStockEntity> stocks);

	// The shares in the index list now (symbol, name, industry), by symbol.
	List<WealthDiscoveryStockEntity> findIndexUniverse();

	// The Indian shares held now by anyone (symbol, name, industry; the industry is empty when the index list does not have the share).
	List<WealthDiscoveryStockEntity> findHeldShares();

	// When the list was last ranked; null when never.
	Timestamp findLastScreenedAt();

	// The shares being prepared or debated now (symbol, status, runId, changedAt).
	List<WealthDiscoveryStockEntity> findInProgress();

	// The next share to look at: the best ranked one not looked at in the last recheckDays (incompleteHours for one whose evidence was not complete, undecidedDays for one whose debate still asked for more data, stoppedDays for one whose debate stopped or was lost: none is written off), held by nobody and not listed; null when there is none.
	WealthDiscoveryStockEntity findNext(int recheckDays, int incompleteHours, int undecidedDays, int stoppedDays);

	// When the next share is due, by the same waits; in the past when one is due now, null when there is no share to search.
	Timestamp findNextDueAt(int recheckDays, int incompleteHours, int undecidedDays, int stoppedDays);

	// Takes a waiting share for preparation; false when it was not waiting any more.
	boolean markPreparing(String symbol);

	void markDebating(String symbol, String runId);

	// The look at a share is over: back to waiting, with the time and how it ended.
	void markExamined(String symbol, String result);

	// Back to waiting without counting as looked at.
	void release(String symbol);

	// Adds the share to wealth_instruments when it is not there yet; returns the instrument id.
	String ensureInstrument(String symbol, String name, String isin);

	// A run with what its report decided (status is the status of the run); null when there is no such run.
	WealthDiscoveryStockEntity findRunResult(String runId);

	// The newest stored price of the share; null when none.
	BigDecimal findLatestPrice(String symbol);

	// Lists a share that passed; false when its run or the share itself is already listed.
	boolean saveIdea(WealthDiscoveryIdeaEntity idea, int daysListed);

	// Closes the listed shares whose time is over; returns how many.
	int expireIdeas();

	int countOpenIdeas();

	// The listed shares, newest first.
	List<WealthDiscoveryIdeaEntity> findOpenIdeas();

	// How far the search is; dayStart is the first moment of today.
	WealthDiscoveryProgressEntity findProgress(Timestamp dayStart);

	// The debates since a moment that used the AI model.
	int countDebatedSince(Timestamp since);

	// The Stock Advisor runs of held shares that moved in the last minutes and are not finished.
	int countOtherActiveRuns(int minutes);

	// The priced holdings of one user in rupees; 0 when none.
	BigDecimal findPortfolioValue(String userId);
}
