package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfInternalInterestContract;
import com.wealth.bss.serviceinterface.IfInterestJobService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;

@RestController
public class InternalInterestController implements IfInternalInterestContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(InternalInterestController.class);

	private final IfInterestJobService jobService;
	private final ApiResponseTemplate responseTemplate;

	public InternalInterestController(IfInterestJobService jobService, ApiResponseTemplate responseTemplate) {
		this.jobService = jobService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<Integer, Void>> runDue(String serviceKey) throws KarthiException {
		LOGGER.info("Entering interest runDue");
		return responseTemplate.apires(jobService.runDue(serviceKey), BaseError.Success);
	}
}
