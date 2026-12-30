package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfGrowwServiceContract;
import com.wealth.bss.serviceinterface.IfGrowwService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.admin.GrowwSaveRequestDto;
import com.wealth.common.model.dto.admin.GrowwStatusDto;

@RestController
public class GrowwServiceController implements IfGrowwServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(GrowwServiceController.class);

	private final IfGrowwService growwService;
	private final ApiResponseTemplate responseTemplate;

	public GrowwServiceController(IfGrowwService growwService, ApiResponseTemplate responseTemplate) {
		this.growwService = growwService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<GrowwStatusDto, Void>> status() throws KarthiException {
		LOGGER.info("Entering groww status");
		return responseTemplate.apires(growwService.status(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<GrowwStatusDto, Void>> save(GrowwSaveRequestDto request) throws KarthiException {
		LOGGER.info("Entering groww save");
		return responseTemplate.apires(growwService.save(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<GrowwStatusDto, Void>> test() throws KarthiException {
		LOGGER.info("Entering groww test");
		return responseTemplate.apires(growwService.test(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<Boolean, Void>> remove() throws KarthiException {
		LOGGER.info("Entering groww remove");
		return responseTemplate.apires(growwService.remove(), BaseError.Success);
	}
}
