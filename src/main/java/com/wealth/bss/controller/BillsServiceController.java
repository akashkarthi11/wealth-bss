package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfBillsServiceContract;
import com.wealth.bss.serviceinterface.IfBillsService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.bills.AlertConfirmRequestDto;
import com.wealth.common.model.dto.bills.AlertsDto;
import com.wealth.common.model.dto.bills.SubscriptionLinkRequestDto;
import com.wealth.common.model.dto.bills.SubscriptionPaymentsDto;
import com.wealth.common.model.dto.bills.SubscriptionRequestDto;
import com.wealth.common.model.dto.bills.SubscriptionStatusRequestDto;
import com.wealth.common.model.dto.bills.SubscriptionsDto;

@RestController
public class BillsServiceController implements IfBillsServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(BillsServiceController.class);

	private final IfBillsService billsService;
	private final ApiResponseTemplate responseTemplate;

	public BillsServiceController(IfBillsService billsService, ApiResponseTemplate responseTemplate) {
		this.billsService = billsService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<AlertsDto, Void>> alerts() throws KarthiException {
		LOGGER.info("Entering bills alerts");
		return responseTemplate.apires(billsService.alerts(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<AlertsDto, Void>> confirm(AlertConfirmRequestDto request) throws KarthiException {
		LOGGER.info("Entering bills confirm");
		return responseTemplate.apires(billsService.confirm(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<AlertsDto, Void>> skip(IdRequestDto request) throws KarthiException {
		LOGGER.info("Entering bills skip");
		return responseTemplate.apires(billsService.skip(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<SubscriptionsDto, Void>> subscriptions() throws KarthiException {
		LOGGER.info("Entering bills subscriptions");
		return responseTemplate.apires(billsService.subscriptions(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<SubscriptionsDto, Void>> saveSubscription(SubscriptionRequestDto request) throws KarthiException {
		LOGGER.info("Entering bills saveSubscription");
		return responseTemplate.apires(billsService.saveSubscription(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<SubscriptionsDto, Void>> setSubscriptionStatus(SubscriptionStatusRequestDto request) throws KarthiException {
		LOGGER.info("Entering bills setSubscriptionStatus");
		return responseTemplate.apires(billsService.setSubscriptionStatus(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<SubscriptionPaymentsDto, Void>> subscriptionPayments(IdRequestDto request) throws KarthiException {
		LOGGER.info("Entering bills subscriptionPayments");
		return responseTemplate.apires(billsService.subscriptionPayments(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<SubscriptionsDto, Void>> linkSubscriptionPayment(SubscriptionLinkRequestDto request) throws KarthiException {
		LOGGER.info("Entering bills linkSubscriptionPayment");
		return responseTemplate.apires(billsService.linkSubscriptionPayment(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<SubscriptionsDto, Void>> skipSubscription(IdRequestDto request) throws KarthiException {
		LOGGER.info("Entering bills skipSubscription");
		return responseTemplate.apires(billsService.skipSubscription(request), BaseError.Success);
	}
}
