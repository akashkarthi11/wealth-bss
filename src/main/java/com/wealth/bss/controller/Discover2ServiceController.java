package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfDiscover2ServiceContract;
import com.wealth.bss.serviceinterface.IfDiscover2Service;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.discover2.Discover2ListDto;
import com.wealth.common.model.dto.discover2.Discover2SettingsDto;
import com.wealth.common.model.dto.discover2.Discover2SettingsRequestDto;

@RestController
public class Discover2ServiceController implements IfDiscover2ServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(Discover2ServiceController.class);

	private final IfDiscover2Service service;
	private final ApiResponseTemplate responseTemplate;

	public Discover2ServiceController(IfDiscover2Service service, ApiResponseTemplate responseTemplate) {
		this.service = service;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<Discover2ListDto, Void>> list() throws KarthiException {
		LOGGER.info("Entering AI Discover 2 list");
		return responseTemplate.apires(service.list(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<Discover2SettingsDto, Void>> settingsGet() throws KarthiException {
		LOGGER.info("Entering AI Discover 2 settings get");
		return responseTemplate.apires(service.settingsGet(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<Discover2SettingsDto, Void>> settingsUpdate(Discover2SettingsRequestDto request) throws KarthiException {
		LOGGER.info("Entering AI Discover 2 settings update");
		return responseTemplate.apires(service.settingsUpdate(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<Discover2SettingsDto, Void>> settingsReset() throws KarthiException {
		LOGGER.info("Entering AI Discover 2 settings reset");
		return responseTemplate.apires(service.settingsReset(), BaseError.Success);
	}
}
