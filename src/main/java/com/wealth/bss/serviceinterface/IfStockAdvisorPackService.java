package com.wealth.bss.serviceinterface;

import java.util.Map;

import com.wealth.bss.common.model.entity.WealthInstrumentEntity;

public interface IfStockAdvisorPackService {

	// The evidence pack of one stock as the AI agent reads it, and the decision gate: the stored shared evidence that is still fresh, the latest stored prices, which required evidence types are
	// verified and which are missing, and "action_gate" = EVIDENCE_READY only when none is missing, otherwise DATA_REQUIRED. No quantity, value or account figure is ever in it.
	Map<String, Object> build(WealthInstrumentEntity instrument);
}
