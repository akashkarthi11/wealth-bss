package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfJobServiceContract;
import com.wealth.bss.serviceinterface.IfJobService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.jobs.JobProfileDto;
import com.wealth.common.model.dto.jobs.JobResumeRequestDto;
import com.wealth.common.model.dto.jobs.JobResumeSuggestionDto;
import com.wealth.common.model.dto.jobs.JobSearchDto;

@RestController
public class JobServiceController implements IfJobServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(JobServiceController.class);

	private final IfJobService jobService;
	private final ApiResponseTemplate responseTemplate;

	public JobServiceController(IfJobService jobService, ApiResponseTemplate responseTemplate) {
		this.jobService = jobService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<JobSearchDto, Void>> get() throws KarthiException {
		LOGGER.info("Entering jobs get");
		return responseTemplate.apires(jobService.get(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<JobSearchDto, Void>> save(JobProfileDto request) throws KarthiException {
		LOGGER.info("Entering jobs save");
		return responseTemplate.apires(jobService.save(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<JobSearchDto, Void>> clear() throws KarthiException {
		LOGGER.info("Entering jobs clear");
		return responseTemplate.apires(jobService.clear(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<com.wealth.common.model.dto.jobs.JobAlertResultDto, Void>> fetchAlerts() throws KarthiException {
		LOGGER.info("Entering jobs alerts fetch");
		return responseTemplate.apires(jobService.fetchAlerts(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<JobSearchDto, Void>> hide(IdRequestDto request) throws KarthiException {
		LOGGER.info("Entering jobs hide");
		return responseTemplate.apires(jobService.hide(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<JobResumeSuggestionDto, Void>> parseResume(JobResumeRequestDto request) throws KarthiException {
		LOGGER.info("Entering jobs resume parse");
		return responseTemplate.apires(jobService.parseResume(request), BaseError.Success);
	}
}
