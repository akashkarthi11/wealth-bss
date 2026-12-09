package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.life.LifePlannerAnswersDto;
import com.wealth.common.model.dto.life.LifePlannerDto;
import com.wealth.common.model.dto.life.LifePlannerResultDto;
import com.wealth.common.model.dto.life.LifeViewDto;

// AI Life for the signed-in user (user id from the token context): their own transactions, balances, holdings, card dues and money lent, read together.
public interface IfLifeService {

	// The figures and findings worked out now by rule, with the newest saved plan. No AI call.
	LifeViewDto view();

	// Asks the AI agent to word a plan from the findings; the answer is checked and saved behind the request. Returns the view with the plan marked as being made (or a note when it cannot be asked).
	LifeViewDto plan();

	// The planner's start: the figures read from the user's own data as answers to confirm, their saved answers and the result for them. No AI.
	LifePlannerDto plannerView();

	// The result for these answers, by rule; nothing is stored.
	LifePlannerResultDto plannerCalc(LifePlannerAnswersDto answers);

	// Stores these answers for the user (replacing the old ones) and returns their result; an invalid set stores nothing and returns the error.
	LifePlannerResultDto plannerSave(LifePlannerAnswersDto answers);

	// Deletes the user's saved answers and returns the start state.
	LifePlannerDto plannerDelete();
}
