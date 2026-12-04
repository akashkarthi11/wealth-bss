package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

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

	public InternalDatabaseController(IfDatabaseCopyService copyService, ApiResponseTemplate responseTemplate) {
		this.copyService = copyService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<Integer, Void>> copy(String serviceKey) throws KarthiException {
		LOGGER.info("Entering database copy");
		return responseTemplate.apires(copyService.run(serviceKey), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<Integer, Void>> pullAgent(String serviceKey) throws KarthiException {
		return responseTemplate.apires(copyService.pullAgent(serviceKey), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<DatabaseCopyJobSettingsDto, Void>> copyCron(String serviceKey) throws KarthiException {
		return responseTemplate.apires(copyService.pickCron(serviceKey), BaseError.Success);
	}
}
