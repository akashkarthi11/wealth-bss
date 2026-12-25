package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.bills.AlertConfirmRequestDto;
import com.wealth.common.model.dto.bills.AlertsDto;
import com.wealth.common.model.dto.bills.SubscriptionLinkRequestDto;
import com.wealth.common.model.dto.bills.SubscriptionPaymentsDto;
import com.wealth.common.model.dto.bills.SubscriptionRequestDto;
import com.wealth.common.model.dto.bills.SubscriptionStatusRequestDto;
import com.wealth.common.model.dto.bills.SubscriptionsDto;

// Not public: the interceptor needs a valid token, and every call acts on the caller's own alerts and subscriptions.
@RequestMapping(WealthServiceConstants.BILLS_BASE)
public interface IfBillsServiceContract {

	@PostMapping(WealthServiceConstants.BILLS_ALERTS)
	ResponseEntity<ApiResponse<AlertsDto, Void>> alerts() throws KarthiException;

	@PostMapping(WealthServiceConstants.BILLS_ALERT_CONFIRM)
	ResponseEntity<ApiResponse<AlertsDto, Void>> confirm(@RequestBody AlertConfirmRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.BILLS_ALERT_SKIP)
	ResponseEntity<ApiResponse<AlertsDto, Void>> skip(@RequestBody IdRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.BILLS_SUBSCRIPTIONS)
	ResponseEntity<ApiResponse<SubscriptionsDto, Void>> subscriptions() throws KarthiException;

	@PostMapping(WealthServiceConstants.BILLS_SUBSCRIPTION_SAVE)
	ResponseEntity<ApiResponse<SubscriptionsDto, Void>> saveSubscription(@RequestBody SubscriptionRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.BILLS_SUBSCRIPTION_STATUS)
	ResponseEntity<ApiResponse<SubscriptionsDto, Void>> setSubscriptionStatus(@RequestBody SubscriptionStatusRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.BILLS_SUBSCRIPTION_PAYMENTS)
	ResponseEntity<ApiResponse<SubscriptionPaymentsDto, Void>> subscriptionPayments(@RequestBody IdRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.BILLS_SUBSCRIPTION_LINK)
	ResponseEntity<ApiResponse<SubscriptionsDto, Void>> linkSubscriptionPayment(@RequestBody SubscriptionLinkRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.BILLS_SUBSCRIPTION_SKIP)
	ResponseEntity<ApiResponse<SubscriptionsDto, Void>> skipSubscription(@RequestBody IdRequestDto request) throws KarthiException;
}
