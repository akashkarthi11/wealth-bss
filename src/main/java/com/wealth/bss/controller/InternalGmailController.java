package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfInternalGmailContract;
import com.wealth.bss.serviceinterface.IfGmailSyncService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;

@RestController
public class InternalGmailController implements IfInternalGmailContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(InternalGmailController.class);

	private final IfGmailSyncService gmailSyncService;
	private final ApiResponseTemplate responseTemplate;

	public InternalGmailController(IfGmailSyncService gmailSyncService, ApiResponseTemplate responseTemplate) {
		this.gmailSyncService = gmailSyncService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<Integer, Void>> syncDue(String serviceKey) throws KarthiException {
		LOGGER.info("Entering gmail syncDue");
		return responseTemplate.apires(gmailSyncService.startDue(serviceKey), BaseError.Success);
	}
}
