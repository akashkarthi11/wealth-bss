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

	// One run of this user with its saved messages.
	AdvisorRunDto detail(AdvisorRequestDto request);
}
