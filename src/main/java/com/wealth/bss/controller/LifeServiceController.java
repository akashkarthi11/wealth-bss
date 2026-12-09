package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfLifeServiceContract;
import com.wealth.bss.serviceinterface.IfLifeService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.life.LifeViewDto;

@RestController
public class LifeServiceController implements IfLifeServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(LifeServiceController.class);

	private final IfLifeService lifeService;
	private final ApiResponseTemplate responseTemplate;

	public LifeServiceController(IfLifeService lifeService, ApiResponseTemplate responseTemplate) {
		this.lifeService = lifeService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<LifeViewDto, Void>> view() throws KarthiException {
		LOGGER.info("Entering AI Life view");
		return responseTemplate.apires(lifeService.view(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<LifeViewDto, Void>> plan() throws KarthiException {
		LOGGER.info("Entering AI Life plan");
		return responseTemplate.apires(lifeService.plan(), BaseError.Success);
	}
}
