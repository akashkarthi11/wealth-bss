package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfTaxServiceContract;
import com.wealth.bss.serviceinterface.IfTaxService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.tax.TaxInputsDto;
import com.wealth.common.model.dto.tax.TaxRequestDto;
import com.wealth.common.model.dto.tax.TaxSummaryDto;

@RestController
public class TaxServiceController implements IfTaxServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(TaxServiceController.class);

	private final IfTaxService taxService;
	private final ApiResponseTemplate responseTemplate;

	public TaxServiceController(IfTaxService taxService, ApiResponseTemplate responseTemplate) {
		this.taxService = taxService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<TaxSummaryDto, Void>> summary(TaxRequestDto request) throws KarthiException {
		LOGGER.info("Entering tax summary");
		return responseTemplate.apires(taxService.summary(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<TaxSummaryDto, Void>> saveInputs(TaxInputsDto request) throws KarthiException {
		LOGGER.info("Entering tax saveInputs");
		return responseTemplate.apires(taxService.saveInputs(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<TaxSummaryDto, Void>> saveHoldingDate(com.wealth.common.model.dto.tax.TaxHoldingDateDto request) throws KarthiException {
		LOGGER.info("Entering tax saveHoldingDate");
		return responseTemplate.apires(taxService.saveHoldingDate(request), BaseError.Success);
	}
}
