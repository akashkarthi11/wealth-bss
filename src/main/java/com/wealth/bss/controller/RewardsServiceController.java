package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfRewardsServiceContract;
import com.wealth.bss.serviceinterface.IfRewardsService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.reward.OfferDto;
import com.wealth.common.model.dto.reward.OffersDto;
import com.wealth.common.model.dto.reward.RewardsViewDto;

@RestController
public class RewardsServiceController implements IfRewardsServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(RewardsServiceController.class);

	private final IfRewardsService rewardsService;
	private final ApiResponseTemplate responseTemplate;

	public RewardsServiceController(IfRewardsService rewardsService, ApiResponseTemplate responseTemplate) {
		this.rewardsService = rewardsService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<RewardsViewDto, Void>> view() throws KarthiException {
		LOGGER.info("Entering rewards view");
		return responseTemplate.apires(rewardsService.view(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<OffersDto, Void>> offers() throws KarthiException {
		LOGGER.info("Entering rewards offers");
		return responseTemplate.apires(rewardsService.offers(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<OffersDto, Void>> saveOffer(OfferDto request) throws KarthiException {
		LOGGER.info("Entering rewards saveOffer");
		return responseTemplate.apires(rewardsService.saveOffer(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<OffersDto, Void>> deleteOffer(IdRequestDto request) throws KarthiException {
		LOGGER.info("Entering rewards deleteOffer");
		return responseTemplate.apires(rewardsService.deleteOffer(request), BaseError.Success);
	}
}
