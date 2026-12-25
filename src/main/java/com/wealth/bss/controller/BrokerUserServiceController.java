package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfBrokerUserServiceContract;
import com.wealth.bss.serviceinterface.IfBrokerAllService;
import com.wealth.bss.serviceinterface.IfBrokerSyncService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.admin.BrokerFetchAllDto;
import com.wealth.common.model.dto.admin.BrokerHistoryRequestDto;
import com.wealth.common.model.dto.admin.BrokerHistoryResultDto;
import com.wealth.common.model.dto.admin.BrokerUserSaveRequestDto;
import com.wealth.common.model.dto.admin.BrokerUserStatusDto;

@RestController
public class BrokerUserServiceController implements IfBrokerUserServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(BrokerUserServiceController.class);

	private final IfBrokerSyncService brokerService;
	private final IfBrokerAllService allService;
	private final ApiResponseTemplate responseTemplate;

	public BrokerUserServiceController(IfBrokerSyncService brokerService, IfBrokerAllService allService, ApiResponseTemplate responseTemplate) {
		this.brokerService = brokerService;
		this.allService = allService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<BrokerUserStatusDto, Void>> status() throws KarthiException {
		LOGGER.info("Entering broker status");
		return responseTemplate.apires(brokerService.userStatus(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<BrokerUserStatusDto, Void>> save(BrokerUserSaveRequestDto request) throws KarthiException {
		LOGGER.info("Entering broker save");
		return responseTemplate.apires(brokerService.userSave(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<BrokerUserStatusDto, Void>> test() throws KarthiException {
		LOGGER.info("Entering broker test");
		return responseTemplate.apires(brokerService.userTest(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<BrokerUserStatusDto, Void>> fetch() throws KarthiException {
		LOGGER.info("Entering broker fetch");
		return responseTemplate.apires(brokerService.userFetch(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<BrokerFetchAllDto, Void>> fetchAll() throws KarthiException {
		LOGGER.info("Entering broker fetch all");
		return responseTemplate.apires(allService.fetchAll(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<BrokerHistoryResultDto, Void>> historyStatus() throws KarthiException {
		LOGGER.info("Entering broker history status");
		return responseTemplate.apires(brokerService.priceHistoryStatus(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<BrokerHistoryResultDto, Void>> history(BrokerHistoryRequestDto request) throws KarthiException {
		LOGGER.info("Entering broker history");
		return responseTemplate.apires(brokerService.priceHistoryStart(request == null ? null : request.getFromDate()), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<BrokerUserSaveRequestDto, Void>> values() throws KarthiException {
		LOGGER.info("Entering broker values");
		return responseTemplate.apires(brokerService.userValuesShown(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<Boolean, Void>> remove() throws KarthiException {
		LOGGER.info("Entering broker remove");
		return responseTemplate.apires(brokerService.userRemove(), BaseError.Success);
	}
}
