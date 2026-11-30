package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfInterestServiceContract;
import com.wealth.bss.serviceinterface.IfInterestService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.interest.InterestAccountRequestDto;
import com.wealth.common.model.dto.interest.InterestAccountResultDto;
import com.wealth.common.model.dto.interest.InterestViewDto;

@RestController
public class InterestServiceController implements IfInterestServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(InterestServiceController.class);

	private final IfInterestService interestService;
	private final ApiResponseTemplate responseTemplate;

	public InterestServiceController(IfInterestService interestService, ApiResponseTemplate responseTemplate) {
		this.interestService = interestService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<InterestViewDto, Void>> view() throws KarthiException {
		LOGGER.info("Entering interest view");
		return responseTemplate.apires(interestService.view(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<InterestAccountResultDto, Void>> updateAccount(InterestAccountRequestDto request) throws KarthiException {
		LOGGER.info("Entering interest updateAccount");
		return responseTemplate.apires(interestService.updateAccount(request), BaseError.Success);
	}
}
