package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.advisor.AdvisorListDto;
import com.wealth.common.model.dto.advisor.AdvisorRequestDto;
import com.wealth.common.model.dto.advisor.AdvisorRunDto;

// The Stock Advisor for the signed-in admin's own holdings. The debate itself runs in the AI agent (Connections, provider ai-agent), which reads the evidence and saves every step in the database;
// this service starts a run, keeps asking the agent for the next step in the background until the run ends, and reads the saved results.
public interface IfStockAdvisorService {

	// The user's held shares with the newest run of each, and whether the agent is set up and on.
	AdvisorListDto list();

	// Starts (or continues) the run of one held stock and returns where it is. Nothing is started, with a note, when the agent is off or the stock is not held.
	AdvisorRunDto run(AdvisorRequestDto request);

	// Queues a run for every stock the user holds, one after another in the background (a stock whose evidence is not complete ends at once with DATA REQUIRED, the others take a few minutes each),
	// and returns the list as it is now. A stock that is already being run, or was run to the end today, is not started again.
	AdvisorListDto runAll();

	// One run of this user with its saved messages.
	AdvisorRunDto detail(AdvisorRequestDto request);
}
