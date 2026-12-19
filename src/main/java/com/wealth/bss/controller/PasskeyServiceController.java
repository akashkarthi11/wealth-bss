package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfPasskeyServiceContract;
import com.wealth.bss.serviceinterface.IfPasskeyService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.customer.LoginResponseDto;
import com.wealth.common.model.dto.passkey.PasskeyFinishRequestDto;
import com.wealth.common.model.dto.passkey.PasskeyListDto;
import com.wealth.common.model.dto.passkey.PasskeyStartDto;
import com.wealth.common.model.dto.passkey.PasskeyStartRequestDto;

@RestController
public class PasskeyServiceController implements IfPasskeyServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(PasskeyServiceController.class);

	private final IfPasskeyService passkeyService;
	private final ApiResponseTemplate responseTemplate;

	public PasskeyServiceController(IfPasskeyService passkeyService, ApiResponseTemplate responseTemplate) {
		this.passkeyService = passkeyService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<PasskeyStartDto, Void>> registerStart(PasskeyStartRequestDto request) throws KarthiException {
		LOGGER.info("Entering passkey registerStart");
		return responseTemplate.apires(passkeyService.registerStart(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<PasskeyListDto, Void>> registerFinish(PasskeyFinishRequestDto request) throws KarthiException {
		LOGGER.info("Entering passkey registerFinish");
		return responseTemplate.apires(passkeyService.registerFinish(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<PasskeyStartDto, Void>> loginStart(PasskeyStartRequestDto request) throws KarthiException {
		LOGGER.info("Entering passkey loginStart");
		return responseTemplate.apires(passkeyService.loginStart(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<LoginResponseDto, Void>> loginFinish(PasskeyFinishRequestDto request) throws KarthiException {
		LOGGER.info("Entering passkey loginFinish");
		return responseTemplate.apires(passkeyService.loginFinish(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<PasskeyListDto, Void>> list() throws KarthiException {
		LOGGER.info("Entering passkey list");
		return responseTemplate.apires(passkeyService.list(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<PasskeyListDto, Void>> remove(IdRequestDto request) throws KarthiException {
		LOGGER.info("Entering passkey remove");
		return responseTemplate.apires(passkeyService.remove(request), BaseError.Success);
	}
}
