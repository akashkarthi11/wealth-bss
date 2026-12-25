package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.config.AllJobsSwitch;
import com.wealth.bss.contract.IfInternalVideoIdeaContract;
import com.wealth.bss.serviceinterface.IfVideoIdeaService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;

@RestController
public class InternalVideoIdeaController implements IfInternalVideoIdeaContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(InternalVideoIdeaController.class);

	private final IfVideoIdeaService videoIdeaService;
	private final ApiResponseTemplate responseTemplate;
	private final AllJobsSwitch allJobs;

	public InternalVideoIdeaController(IfVideoIdeaService videoIdeaService, ApiResponseTemplate responseTemplate, AllJobsSwitch allJobs) {
		this.videoIdeaService = videoIdeaService;
		this.responseTemplate = responseTemplate;
		this.allJobs = allJobs;
	}

	@Override
	public ResponseEntity<ApiResponse<Integer, Void>> runDue(String serviceKey) throws KarthiException {
		LOGGER.debug("Entering Video ideas runDue");
		return responseTemplate.apires(allJobs.isOn() ? videoIdeaService.runDue(serviceKey) : 0, BaseError.Success);
	}
}
