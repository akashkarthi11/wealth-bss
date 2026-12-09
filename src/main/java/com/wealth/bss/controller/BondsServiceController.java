package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfBondsServiceContract;
import com.wealth.bss.serviceinterface.IfBondsService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.invest.BondDto;
import com.wealth.common.model.dto.invest.BondListDto;
import com.wealth.common.model.dto.invest.BondLookupDto;
import com.wealth.common.model.dto.invest.BondLookupRequestDto;
import com.wealth.common.model.dto.invest.BondSaveRequestDto;

@RestController
public class BondsServiceController implements IfBondsServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(BondsServiceController.class);

	private final IfBondsService bondsService;
	private final ApiResponseTemplate responseTemplate;

	public BondsServiceController(IfBondsService bondsService, ApiResponseTemplate responseTemplate) {
		this.bondsService = bondsService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<BondListDto, Void>> bondList() throws KarthiException {
		LOGGER.info("Entering bondList");
		return responseTemplate.apires(bondsService.list(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<BondLookupDto, Void>> bondLookup(BondLookupRequestDto request) throws KarthiException {
		LOGGER.info("Entering bondLookup");
		return responseTemplate.apires(bondsService.lookup(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<BondDto, Void>> bondSave(BondSaveRequestDto request) throws KarthiException {
		LOGGER.info("Entering bondSave");
		return responseTemplate.apires(bondsService.save(request), BaseError.Success);
	}
}
