package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfInternalOrderBlockContract;
import com.wealth.bss.serviceinterface.IfOrderBlockJobService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;

@RestController
public class InternalOrderBlockController implements IfInternalOrderBlockContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(InternalOrderBlockController.class);

	private final IfOrderBlockJobService jobService;
	private final ApiResponseTemplate responseTemplate;

	public InternalOrderBlockController(IfOrderBlockJobService jobService, ApiResponseTemplate responseTemplate) {
		this.jobService = jobService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<Integer, Void>> runDue(String serviceKey) throws KarthiException {
		LOGGER.info("Entering order block runDue");
		return responseTemplate.apires(jobService.runDue(serviceKey), BaseError.Success);
	}
}
