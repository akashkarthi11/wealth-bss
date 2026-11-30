package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfInternalEvidenceContract;
import com.wealth.bss.serviceinterface.IfStockEvidenceJobService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;

@RestController
public class InternalEvidenceController implements IfInternalEvidenceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(InternalEvidenceController.class);

	private final IfStockEvidenceJobService jobService;
	private final ApiResponseTemplate responseTemplate;

	public InternalEvidenceController(IfStockEvidenceJobService jobService, ApiResponseTemplate responseTemplate) {
		this.jobService = jobService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<Integer, Void>> runDue(String serviceKey) throws KarthiException {
		LOGGER.info("Entering evidence runDue");
		return responseTemplate.apires(jobService.runDue(serviceKey), BaseError.Success);
	}
}
