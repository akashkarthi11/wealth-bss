package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.config.AllJobsSwitch;
import com.wealth.bss.contract.IfInternalBrokerContract;
import com.wealth.bss.serviceinterface.IfBrokerSyncService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;

@RestController
public class InternalBrokerController implements IfInternalBrokerContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(InternalBrokerController.class);

	private final IfBrokerSyncService brokerSyncService;
	private final ApiResponseTemplate responseTemplate;
	private final AllJobsSwitch allJobs;

	public InternalBrokerController(IfBrokerSyncService brokerSyncService, ApiResponseTemplate responseTemplate, AllJobsSwitch allJobs) {
		this.brokerSyncService = brokerSyncService;
		this.responseTemplate = responseTemplate;
		this.allJobs = allJobs;
	}

	@Override
	public ResponseEntity<ApiResponse<Integer, Void>> syncDue(String serviceKey) throws KarthiException {
		LOGGER.info("Entering syncDue");
		return responseTemplate.apires(allJobs.isOn() ? brokerSyncService.syncDue(serviceKey) : 0, BaseError.Success);
	}
}
