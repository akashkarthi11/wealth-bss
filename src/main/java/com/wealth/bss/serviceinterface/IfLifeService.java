package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.life.LifeViewDto;

// AI Life for the signed-in user (user id from the token context): their own transactions, balances, holdings, card dues and money lent, read together.
public interface IfLifeService {

	// The figures and findings worked out now by rule, with the newest saved plan. No AI call.
	LifeViewDto view();

	// Asks the AI agent to word a plan from the findings; the answer is checked and saved behind the request. Returns the view with the plan marked as being made (or a note when it cannot be asked).
	LifeViewDto plan();
}
