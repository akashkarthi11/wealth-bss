package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfUpstoxServiceContract;
import com.wealth.bss.serviceinterface.IfUpstoxService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.admin.UpstoxSaveRequestDto;
import com.wealth.common.model.dto.admin.UpstoxSessionRequestDto;
import com.wealth.common.model.dto.admin.UpstoxStatusDto;

@RestController
public class UpstoxServiceController implements IfUpstoxServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(UpstoxServiceController.class);

	private final IfUpstoxService upstoxService;
	private final ApiResponseTemplate responseTemplate;

	public UpstoxServiceController(IfUpstoxService upstoxService, ApiResponseTemplate responseTemplate) {
		this.upstoxService = upstoxService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<UpstoxStatusDto, Void>> status() throws KarthiException {
		LOGGER.info("Entering upstox status");
		return responseTemplate.apires(upstoxService.status(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<UpstoxStatusDto, Void>> save(UpstoxSaveRequestDto request) throws KarthiException {
		LOGGER.info("Entering upstox save");
		return responseTemplate.apires(upstoxService.save(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<UpstoxStatusDto, Void>> session(UpstoxSessionRequestDto request) throws KarthiException {
		LOGGER.info("Entering upstox session");
		return responseTemplate.apires(upstoxService.session(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<UpstoxStatusDto, Void>> fetch() throws KarthiException {
		LOGGER.info("Entering upstox fetch");
		return responseTemplate.apires(upstoxService.fetch(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<Boolean, Void>> remove() throws KarthiException {
		LOGGER.info("Entering upstox remove");
		return responseTemplate.apires(upstoxService.remove(), BaseError.Success);
	}
}
