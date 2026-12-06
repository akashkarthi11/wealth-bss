package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.advisor.AdvisorListDto;
import com.wealth.common.model.dto.advisor.AdvisorRequestDto;
import com.wealth.common.model.dto.advisor.AdvisorRunDto;
import com.wealth.common.model.dto.advisor.AdvisorScorecardDto;

// The Stock Advisor for the stocks anyone holds, the same list and the same results for every user. The debate itself runs in the AI agent (Connections, provider ai-agent), which reads the evidence and
// saves every step in the database; this service starts a run, keeps asking the agent for the next step in the background until the run ends, and reads the saved results. The agent starts a run only for
// a user who holds the stock, so every run is started with one of the stock's holders.
public interface IfStockAdvisorService {

	// The stocks anyone holds with the newest run of each, whether the agent is set up and on, and whether the caller may start a run (an admin).
	AdvisorListDto list();

	// Admin: starts (or continues) the run of one held stock and returns where it is. Nothing is started, with a note, when the agent is off or nobody holds the stock.
	AdvisorRunDto run(AdvisorRequestDto request);

	// Admin: queues a run for every held stock, one after another in the background (a stock whose evidence is not complete ends at once with DATA REQUIRED, the others take a few minutes each),
	// and returns the list as it is now. A stock that is already being run, or was run to the end today, is not started again.
	AdvisorListDto runAll();

	// One run with its saved messages, for any signed-in user.
	AdvisorRunDto detail(AdvisorRequestDto request);

	// How many held stocks have no run at all yet (the stocks that were just added).
	int newStockCount();

	// The job's call, with no signed-in user: runs, one after another, the stocks that have no run yet. Returns how many were run; 0 when the agent is not set up.
	int runNewStocks();

	// The job's daily call, with no signed-in user: a fresh debate, one after another, for every held stock whose newest run did not finish today (same staleness rule as runAll), so a HOLD or SELL
	// from an earlier day gets re-tested against whatever fresh evidence and news have landed since. Returns how many were run; 0 when the agent is not set up.
	int redebateStale();

	// The job's 3 hourly call: the agent researches the news of every held stock and saves the fresh headlines as unverified evidence. Returns how many headlines were stored; -1 when the agent is not set up.
	int researchHeldStocks();

	// The tick's call, with no signed-in user: a run whose driver stopped (this server restarted in the middle of it) is driven again from its saved step. Returns how many were taken up; 0 when the
	// agent is not set up or nothing has stalled.
	int resumeStalledRuns();

	// The job's daily call, with no signed-in user: judges every prediction whose horizon has passed against the stored price (no index price is stored, so against the stock's own move) and
	// writes its evaluation. A prediction still unmatched after its grace period is marked invalid rather than retried forever. Returns how many were judged (evaluated or marked invalid).
	int evaluatePredictions();

	// Whether the AI agent is set up and on.
	boolean agentReady();

	// AI Discover's call, with no signed-in user: starts the debate of a share nobody holds (the search has picked it) and keeps it going in the background like any other run; userId only owns the
	// run. Returns the run id; null when the agent is not set up or did not start it.
	String startDiscovery(String userId, String symbol);

	// How the Stock Advisor's past BUY/HOLD/SELL calls have turned out: totals, by decision, by debate length, and the calls themselves. The same for every signed-in user.
	AdvisorScorecardDto scorecard();
}
