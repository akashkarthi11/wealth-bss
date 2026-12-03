package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.reward.OfferDto;
import com.wealth.common.model.dto.reward.OffersDto;
import com.wealth.common.model.dto.reward.RewardsViewDto;

// The signed-in user's rewards: what cards and offers have credited, and what is still expected.
public interface IfRewardsService {

	RewardsViewDto view();

	OffersDto offers();

	// Adds an offer (no id) or changes the caller's own; checks every field and that the paying account is theirs.
	OffersDto saveOffer(OfferDto request);

	OffersDto deleteOffer(IdRequestDto request);
}
