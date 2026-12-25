package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.admin.BrokerFetchAllDto;

// The one call for all holdings of the signed-in user.
public interface IfBrokerAllService {

	// Fetches every connected broker at the same time, then returns how each one ended and all holdings of the user. A broker that fails never stops the others.
	BrokerFetchAllDto fetchAll();
}
