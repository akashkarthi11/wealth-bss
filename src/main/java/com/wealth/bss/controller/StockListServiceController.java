package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfStockListServiceContract;
import com.wealth.bss.serviceinterface.IfStockListService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.invest.StockListDto;
import com.wealth.common.model.dto.invest.StockSearchRequestDto;

@RestController
public class StockListServiceController implements IfStockListServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(StockListServiceController.class);

	private final IfStockListService stockListService;
	private final ApiResponseTemplate responseTemplate;

	public StockListServiceController(IfStockListService stockListService, ApiResponseTemplate responseTemplate) {
		this.stockListService = stockListService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<StockListDto, Void>> search(StockSearchRequestDto request) throws KarthiException {
		LOGGER.info("Entering stocks search");
		return responseTemplate.apires(stockListService.search(request), BaseError.Success);
	}
}
