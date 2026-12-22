package com.wealth.bss.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.config.AllJobsSwitch;
import com.wealth.bss.contract.IfInternalJobFeedContract;
import com.wealth.bss.serviceinterface.IfJobFeedService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.jobs.JobFeedBatchDto;
import com.wealth.common.model.dto.jobs.JobFeedTargetDto;

@RestController
public class InternalJobFeedController implements IfInternalJobFeedContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(InternalJobFeedController.class);

	private final IfJobFeedService feedService;
	private final ApiResponseTemplate responseTemplate;
	private final AllJobsSwitch allJobs;

	public InternalJobFeedController(IfJobFeedService feedService, ApiResponseTemplate responseTemplate, AllJobsSwitch allJobs) {
		this.feedService = feedService;
		this.responseTemplate = responseTemplate;
		this.allJobs = allJobs;
	}

	@Override
	public ResponseEntity<ApiResponse<List<JobFeedTargetDto>, Void>> targets(String serviceKey) throws KarthiException {
		LOGGER.info("Entering job feed targets");
		return responseTemplate.apires(allJobs.isOn() ? feedService.targets(serviceKey) : List.<JobFeedTargetDto>of(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<Integer, Void>> ingest(String serviceKey, JobFeedBatchDto batch) throws KarthiException {
		LOGGER.info("Entering job feed ingest");
		return responseTemplate.apires(allJobs.isOn() ? feedService.ingest(serviceKey, batch) : 0, BaseError.Success);
	}
}
