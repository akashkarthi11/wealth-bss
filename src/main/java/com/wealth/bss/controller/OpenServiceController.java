package com.wealth.bss.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfOpenServiceContract;
import com.wealth.bss.serviceinterface.IfOpenService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.open.OpenBankRateDto;
import com.wealth.common.model.dto.open.OpenMenuDto;

@RestController
public class OpenServiceController implements IfOpenServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(OpenServiceController.class);

	private final IfOpenService openService;
	private final ApiResponseTemplate responseTemplate;

	public OpenServiceController(IfOpenService openService, ApiResponseTemplate responseTemplate) {
		this.openService = openService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<List<OpenMenuDto>, Void>> menu() throws KarthiException {
		LOGGER.info("Entering open menu");
		return responseTemplate.apires(openService.menu(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<List<OpenBankRateDto>, Void>> bankRates() throws KarthiException {
		LOGGER.info("Entering open bank rates");
		return responseTemplate.apires(openService.bankRates(), BaseError.Success);
	}
}
