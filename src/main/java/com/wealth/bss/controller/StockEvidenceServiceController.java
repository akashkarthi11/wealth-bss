package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfStockEvidenceServiceContract;
import com.wealth.bss.serviceinterface.IfStockEvidenceService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.advisor.EvidenceDto;
import com.wealth.common.model.dto.advisor.EvidenceRunDto;

@RestController
public class StockEvidenceServiceController implements IfStockEvidenceServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(StockEvidenceServiceController.class);

	private final IfStockEvidenceService evidenceService;
	private final ApiResponseTemplate responseTemplate;

	public StockEvidenceServiceController(IfStockEvidenceService evidenceService, ApiResponseTemplate responseTemplate) {
		this.evidenceService = evidenceService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<EvidenceRunDto, Void>> collect() throws KarthiException {
		LOGGER.info("Entering evidence collect");
		return responseTemplate.apires(evidenceService.collect(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<EvidenceRunDto, Void>> status() throws KarthiException {
		LOGGER.info("Entering evidence status");
		return responseTemplate.apires(evidenceService.status(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<EvidenceDto, Void>> list() throws KarthiException {
		LOGGER.info("Entering evidence list");
		return responseTemplate.apires(evidenceService.list(), BaseError.Success);
	}
}
