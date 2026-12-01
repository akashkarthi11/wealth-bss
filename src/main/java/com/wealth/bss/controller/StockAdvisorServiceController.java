package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfStockAdvisorServiceContract;
import com.wealth.bss.serviceinterface.IfStockAdvisorService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.advisor.AdvisorListDto;
import com.wealth.common.model.dto.advisor.AdvisorRequestDto;
import com.wealth.common.model.dto.advisor.AdvisorRunDto;
import com.wealth.common.model.dto.advisor.AdvisorScorecardDto;

@RestController
public class StockAdvisorServiceController implements IfStockAdvisorServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(StockAdvisorServiceController.class);

	private final IfStockAdvisorService advisorService;
	private final ApiResponseTemplate responseTemplate;

	public StockAdvisorServiceController(IfStockAdvisorService advisorService, ApiResponseTemplate responseTemplate) {
		this.advisorService = advisorService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<AdvisorListDto, Void>> list() throws KarthiException {
		LOGGER.info("Entering stock advisor list");
		return responseTemplate.apires(advisorService.list(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<AdvisorRunDto, Void>> run(AdvisorRequestDto request) throws KarthiException {
		LOGGER.info("Entering stock advisor run");
		return responseTemplate.apires(advisorService.run(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<AdvisorListDto, Void>> runAll() throws KarthiException {
		LOGGER.info("Entering stock advisor run all");
		return responseTemplate.apires(advisorService.runAll(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<AdvisorRunDto, Void>> detail(AdvisorRequestDto request) throws KarthiException {
		LOGGER.info("Entering stock advisor detail");
		return responseTemplate.apires(advisorService.detail(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<AdvisorScorecardDto, Void>> scorecard() throws KarthiException {
		LOGGER.info("Entering stock advisor scorecard");
		return responseTemplate.apires(advisorService.scorecard(), BaseError.Success);
	}
}
