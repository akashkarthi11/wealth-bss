package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfStockDiscoveryServiceContract;
import com.wealth.bss.serviceinterface.IfStockDiscoveryService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.advisor.DiscoverListDto;

@RestController
public class StockDiscoveryServiceController implements IfStockDiscoveryServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(StockDiscoveryServiceController.class);

	private final IfStockDiscoveryService discoveryService;
	private final ApiResponseTemplate responseTemplate;

	public StockDiscoveryServiceController(IfStockDiscoveryService discoveryService, ApiResponseTemplate responseTemplate) {
		this.discoveryService = discoveryService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<DiscoverListDto, Void>> discover() throws KarthiException {
		LOGGER.info("Entering stock discovery list");
		return responseTemplate.apires(discoveryService.list(), BaseError.Success);
	}
}
