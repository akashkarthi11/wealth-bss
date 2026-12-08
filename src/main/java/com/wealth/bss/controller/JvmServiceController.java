package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfJvmServiceContract;
import com.wealth.bss.serviceinterface.IfJvmService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.admin.JvmCompactDto;
import com.wealth.common.model.dto.admin.JvmStatusDto;

@RestController
public class JvmServiceController implements IfJvmServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(JvmServiceController.class);

	private final IfJvmService jvmService;
	private final ApiResponseTemplate responseTemplate;

	public JvmServiceController(IfJvmService jvmService, ApiResponseTemplate responseTemplate) {
		this.jvmService = jvmService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<JvmStatusDto, Void>> status() throws KarthiException {
		LOGGER.info("Entering jvm status");
		return responseTemplate.apires(jvmService.status(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<JvmCompactDto, Void>> compact() throws KarthiException {
		LOGGER.info("Entering jvm compact");
		return responseTemplate.apires(jvmService.compact(), BaseError.Success);
	}
}
