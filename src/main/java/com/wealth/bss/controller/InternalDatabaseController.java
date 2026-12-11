package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.config.AllJobsSwitch;
import com.wealth.bss.contract.IfInternalDatabaseContract;
import com.wealth.bss.serviceinterface.IfDatabaseCopyService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.admin.DatabaseCopyJobSettingsDto;

@RestController
public class InternalDatabaseController implements IfInternalDatabaseContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(InternalDatabaseController.class);

	private final IfDatabaseCopyService copyService;
	private final ApiResponseTemplate responseTemplate;
	private final AllJobsSwitch allJobs;

	public InternalDatabaseController(IfDatabaseCopyService copyService, ApiResponseTemplate responseTemplate, AllJobsSwitch allJobs) {
		this.copyService = copyService;
		this.responseTemplate = responseTemplate;
		this.allJobs = allJobs;
	}

	@Override
	public ResponseEntity<ApiResponse<Integer, Void>> copy(String serviceKey) throws KarthiException {
		LOGGER.info("Entering database copy");
		return responseTemplate.apires(allJobs.isOn() ? copyService.run(serviceKey) : 0, BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<Integer, Void>> pullAgent(String serviceKey) throws KarthiException {
		return responseTemplate.apires(allJobs.isOn() ? copyService.pullAgent(serviceKey) : 0, BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<DatabaseCopyJobSettingsDto, Void>> copyCron(String serviceKey) throws KarthiException {
		return responseTemplate.apires(copyService.pickCron(serviceKey), BaseError.Success);
	}
}
