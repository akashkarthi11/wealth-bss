package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.bills.AlertConfirmRequestDto;
import com.wealth.common.model.dto.bills.AlertsDto;
import com.wealth.common.model.dto.bills.SubscriptionLinkRequestDto;
import com.wealth.common.model.dto.bills.SubscriptionPaymentsDto;
import com.wealth.common.model.dto.bills.SubscriptionRequestDto;
import com.wealth.common.model.dto.bills.SubscriptionStatusRequestDto;
import com.wealth.common.model.dto.bills.SubscriptionsDto;

// The caller's own Alerts and Subscriptions. An alert shows 5 days before a card's payment due date or a subscription's bill date and stays until it is paid. A payment found in the transactions is linked
// to the alert and clears it; a subscription's next payment date then moves one period on.
public interface IfBillsService {

	// The alerts. Waiting payments are made for the dates now inside the 5 days, each is looked for in the transactions, and a sure match (exactly one) is linked at once. Several possible matches
	// leave the alert with state check and its candidates.
	AlertsDto alerts();

	// The user says which transaction paid an alert. BILL_ALERT_NOT_FOUND when the alert is not waiting or not theirs; TRANSACTION_INVALID for a transaction that is not theirs. Returns the alerts after.
	AlertsDto confirm(AlertConfirmRequestDto request);

	// The owner says a waiting payment needs no payment (paid another way, or no longer due): it is closed as skipped and its subscription moves to the next date.
	AlertsDto skip(IdRequestDto request);

	// The subscriptions and, from the transactions, the repeating charges that are not one yet.
	SubscriptionsDto subscriptions();

	// Adds a subscription (no id) or changes one. BILL_SUBSCRIPTION_INVALID for a bad name, amount, how often, date or account; BILL_SUBSCRIPTION_EXISTS when the name is already one;
	// BILL_SUBSCRIPTION_NOT_FOUND for an id that is not theirs. Returns the screen after.
	SubscriptionsDto saveSubscription(SubscriptionRequestDto request);

	// Pauses, resumes or cancels one. Returns the screen after.
	SubscriptionsDto setSubscriptionStatus(SubscriptionStatusRequestDto request);

	// Recent money out the user can pick from to say a subscription was paid. BILL_SUBSCRIPTION_NOT_FOUND when it is not theirs.
	SubscriptionPaymentsDto subscriptionPayments(IdRequestDto request);

	// The user says a transaction paid the subscription's next payment: it is linked and the next date moves one period on. BILL_SUBSCRIPTION_NOT_FOUND when it is not theirs or has no next date;
	// TRANSACTION_INVALID for a transaction that is not theirs. Returns the screen after.
	SubscriptionsDto linkSubscriptionPayment(SubscriptionLinkRequestDto request);

	// Closes the next payment without a transaction and moves the next date one period on. BILL_SUBSCRIPTION_NOT_FOUND when it is not theirs, not active or has no next date.
	SubscriptionsDto skipSubscription(IdRequestDto request);
}
