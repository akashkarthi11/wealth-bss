package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.config.AllJobsSwitch;
import com.wealth.bss.contract.IfInternalVideoIdeaContract;
import com.wealth.bss.serviceinterface.IfRenderCloudService;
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
	private final IfRenderCloudService renderCloudService;

	public InternalVideoIdeaController(IfVideoIdeaService videoIdeaService, ApiResponseTemplate responseTemplate, AllJobsSwitch allJobs, IfRenderCloudService renderCloudService) {
		this.renderCloudService = renderCloudService;
		this.videoIdeaService = videoIdeaService;
		this.responseTemplate = responseTemplate;
		this.allJobs = allJobs;
	}

	@Override
	public ResponseEntity<ApiResponse<Integer, Void>> runDue(String serviceKey) throws KarthiException {
		LOGGER.debug("Entering Video ideas runDue");
		if (!allJobs.isOn()) {
			return responseTemplate.apires(0, BaseError.Success);
		}
		// runDue refuses a wrong service key, so the online graphics check runs only for the BFF.
		int started = videoIdeaService.runDue(serviceKey);
		renderCloudService.tick();
		return responseTemplate.apires(started, BaseError.Success);
	}
}
