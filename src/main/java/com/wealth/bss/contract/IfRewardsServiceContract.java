package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.reward.OfferDto;
import com.wealth.common.model.dto.reward.OffersDto;
import com.wealth.common.model.dto.reward.RewardsViewDto;

// The signed-in user's rewards. Every call is for the caller's own data.
@RequestMapping(WealthServiceConstants.REWARDS_BASE)
public interface IfRewardsServiceContract {

	@PostMapping(WealthServiceConstants.REWARDS_VIEW)
	ResponseEntity<ApiResponse<RewardsViewDto, Void>> view() throws KarthiException;

	@PostMapping(WealthServiceConstants.REWARDS_OFFERS)
	ResponseEntity<ApiResponse<OffersDto, Void>> offers() throws KarthiException;

	@PostMapping(WealthServiceConstants.REWARDS_OFFER_SAVE)
	ResponseEntity<ApiResponse<OffersDto, Void>> saveOffer(@RequestBody OfferDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.REWARDS_OFFER_DELETE)
	ResponseEntity<ApiResponse<OffersDto, Void>> deleteOffer(@RequestBody IdRequestDto request) throws KarthiException;
}
