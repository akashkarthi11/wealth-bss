package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfNetWorthServiceContract;
import com.wealth.bss.serviceinterface.IfNetWorthService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.account.NetWorthHistoryDto;
import com.wealth.common.model.dto.account.NetWorthHistoryRequestDto;

@RestController
public class NetWorthServiceController implements IfNetWorthServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(NetWorthServiceController.class);

	private final IfNetWorthService netWorthService;
	private final ApiResponseTemplate responseTemplate;

	public NetWorthServiceController(IfNetWorthService netWorthService, ApiResponseTemplate responseTemplate) {
		this.netWorthService = netWorthService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<NetWorthHistoryDto, Void>> history(NetWorthHistoryRequestDto request) throws KarthiException {
		LOGGER.info("Entering history");
		return responseTemplate.apires(netWorthService.history(request), BaseError.Success);
	}
}
