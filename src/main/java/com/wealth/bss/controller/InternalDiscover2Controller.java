package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.config.AllJobsSwitch;
import com.wealth.bss.contract.IfInternalDiscover2Contract;
import com.wealth.bss.serviceinterface.IfDiscover2JobService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;

@RestController
public class InternalDiscover2Controller implements IfInternalDiscover2Contract {

	private static final KarthiLogger LOGGER = new KarthiLogger(InternalDiscover2Controller.class);

	private final IfDiscover2JobService jobService;
	private final ApiResponseTemplate responseTemplate;
	private final AllJobsSwitch allJobs;

	public InternalDiscover2Controller(IfDiscover2JobService jobService, ApiResponseTemplate responseTemplate, AllJobsSwitch allJobs) {
		this.jobService = jobService;
		this.responseTemplate = responseTemplate;
		this.allJobs = allJobs;
	}

	@Override
	public ResponseEntity<ApiResponse<Integer, Void>> runDue(String serviceKey) throws KarthiException {
		LOGGER.info("Entering AI Discover 2 runDue");
		return responseTemplate.apires(allJobs.isOn() ? jobService.runDue(serviceKey) : 0, BaseError.Success);
	}
}
