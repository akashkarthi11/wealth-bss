package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.reward.RewardsViewDto;

// The signed-in user's rewards: what cards and offers have credited, and what is still expected.
public interface IfRewardsService {

	RewardsViewDto view();
}
