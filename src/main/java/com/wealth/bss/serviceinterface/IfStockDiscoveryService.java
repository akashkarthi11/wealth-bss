package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.advisor.DiscoverListDto;

// AI Discover: in free time the server goes through NSE's Nifty Total Market (about 750 shares) for shares nobody holds, best ranked first, collects the evidence of one share at a time and has the Stock Advisor debate it.
// A share is listed only when its evidence is complete and the debate ends in BUY with enough confidence; the search goes on until three are listed and starts again when one leaves the list.
public interface IfStockDiscoveryService {

	// The screen, for any signed-in user: the listed shares (the quantity of each worked out from the caller's own holdings) and where the search stands.
	DiscoverListDto list();

	// The job's call, with no signed-in user: closes what has finished (a debate that ended, a listed share whose time is over), reads and ranks the index list when that is a day old, and, when a
	// share should be looked at now, takes it and returns its symbol. null when nothing is to be looked at now.
	String prepareNext();

	// The job's call once the prices and the evidence of the share prepareNext returned are stored: starts its debate, owned by userId. Returns the run id; null when it could not start (the share
	// is then tried again later).
	String startDebate(String symbol, String userId);

	// The job's call when the broker or NSE refused (or could not be reached) while the prices or the filings of the picked share were fetched. That is not about the share: it goes back in the
	// queue, never written off, and the search waits before its next step, longer for each refusal in a row, so a refusal is not answered with more requests.
	void waitAfterRefusedFetch(String symbol, String reason);
}
