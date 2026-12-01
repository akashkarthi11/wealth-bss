package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfZerodhaServiceContract;
import com.wealth.bss.serviceinterface.IfZerodhaService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.admin.ZerodhaSaveRequestDto;
import com.wealth.common.model.dto.admin.ZerodhaSessionRequestDto;
import com.wealth.common.model.dto.admin.ZerodhaStatusDto;

@RestController
public class ZerodhaServiceController implements IfZerodhaServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(ZerodhaServiceController.class);

	private final IfZerodhaService zerodhaService;
	private final ApiResponseTemplate responseTemplate;

	public ZerodhaServiceController(IfZerodhaService zerodhaService, ApiResponseTemplate responseTemplate) {
		this.zerodhaService = zerodhaService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<ZerodhaStatusDto, Void>> status() throws KarthiException {
		LOGGER.info("Entering zerodha status");
		return responseTemplate.apires(zerodhaService.status(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ZerodhaStatusDto, Void>> save(ZerodhaSaveRequestDto request) throws KarthiException {
		LOGGER.info("Entering zerodha save");
		return responseTemplate.apires(zerodhaService.save(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ZerodhaStatusDto, Void>> session(ZerodhaSessionRequestDto request) throws KarthiException {
		LOGGER.info("Entering zerodha session");
		return responseTemplate.apires(zerodhaService.session(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ZerodhaStatusDto, Void>> fetch() throws KarthiException {
		LOGGER.info("Entering zerodha fetch");
		return responseTemplate.apires(zerodhaService.fetch(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<Boolean, Void>> remove() throws KarthiException {
		LOGGER.info("Entering zerodha remove");
		return responseTemplate.apires(zerodhaService.remove(), BaseError.Success);
	}
}
