package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfOrderBlockServiceContract;
import com.wealth.bss.serviceinterface.IfOrderBlockService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.invest.OrderBlockBoardDto;
import com.wealth.common.model.dto.invest.OrderBlockRequestDto;
import com.wealth.common.model.dto.invest.OrderBlockResultDto;

@RestController
public class OrderBlockServiceController implements IfOrderBlockServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(OrderBlockServiceController.class);

	private final IfOrderBlockService orderBlockService;
	private final ApiResponseTemplate responseTemplate;

	public OrderBlockServiceController(IfOrderBlockService orderBlockService, ApiResponseTemplate responseTemplate) {
		this.orderBlockService = orderBlockService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<OrderBlockResultDto, Void>> scan(OrderBlockRequestDto request) throws KarthiException {
		LOGGER.info("Entering order block scan");
		return responseTemplate.apires(orderBlockService.scan(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<OrderBlockBoardDto, Void>> board() throws KarthiException {
		LOGGER.info("Entering order block board");
		return responseTemplate.apires(orderBlockService.board(), BaseError.Success);
	}
}
