package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfRenderKeyServiceContract;
import com.wealth.bss.serviceinterface.IfRenderService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;

@RestController
public class RenderKeyServiceController implements IfRenderKeyServiceContract {

	private final IfRenderService renderService;
	private final ApiResponseTemplate responseTemplate;

	public RenderKeyServiceController(IfRenderService renderService, ApiResponseTemplate responseTemplate) {
		this.renderService = renderService;
		this.responseTemplate = responseTemplate;
	}

	// The key is never logged.
	@Override
	public ResponseEntity<ApiResponse<AiCallResultDto, Void>> call(AiCallRequestDto request) throws KarthiException {
		return responseTemplate.apires(renderService.call(request), BaseError.Success);
	}
}
