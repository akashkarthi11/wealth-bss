package com.wealth.bss.common.model.dao;

import java.math.BigDecimal;
import java.util.List;

import com.wealth.bss.common.model.entity.WealthBillCandidateEntity;
import com.wealth.bss.common.model.entity.WealthBillOccurrenceEntity;
import com.wealth.bss.common.model.entity.WealthSubscriptionEntity;
import com.wealth.bss.common.model.entity.WealthSubscriptionSuggestionEntity;

// Subscriptions, the payments waiting for them and for the cards, and the transactions that may have paid them. Every call is for one user.
public interface IfWealthBillDao {

	// The user's subscriptions, those still running first, soonest date first.
	List<WealthSubscriptionEntity> findSubscriptions(String userId);

	// null when it is not the user's.
	WealthSubscriptionEntity findSubscription(String userId, String id);

	// entity.userId, providerKey, providerName, amount, frequency, sourceAccountId (may be null) and nextDueDate. Returns the new id, or null when the user already has that provider key.
	String insertSubscription(WealthSubscriptionEntity entity);

	// Name, amount, frequency, paying account and next date of one subscription. Returns false when it is not the user's.
	boolean updateSubscription(WealthSubscriptionEntity entity);

	// status is active, paused or cancelled. Returns false when it is not the user's.
	boolean setSubscriptionStatus(String userId, String id, String status);

	// The next payment date of one subscription.
	void advanceSubscription(String userId, String id, String nextDueDate);

	// The id of the obligation a card's payment dates hang on, made when it is missing.
	String ensureCardObligation(String userId, String accountId, String title);

	// The id of a subscription's obligation (made by the database when the subscription was saved); null when there is none.
	String findObligationId(String userId, String key);

	// One waiting payment for the obligation and day (nothing happens when it is already there).
	void ensureOccurrence(String userId, String obligationId, String dueDate, BigDecimal expectedAmount);

	// The payments still waiting on or before that day (YYYY-MM-DD), oldest first.
	List<WealthBillOccurrenceEntity> findOpenOccurrences(String userId, String lastDay);

	// null when it is not the user's.
	WealthBillOccurrenceEntity findOccurrence(String userId, String id);

	// Transfers on the card that say payment, on or after that day, not yet linked to a payment.
	List<WealthBillCandidateEntity> findCardPayments(String userId, String accountId, String fromDay);

	// Money out between the two days (accountId may be null: any account) for that amount or with that text in it, or with the same text as a transaction already linked to the subscription; not yet linked.
	List<WealthBillCandidateEntity> findSubscriptionPayments(String userId, String accountId, String fromDay, String toDay, BigDecimal amount, String name, String subscriptionId);

	// Money out since that day (any account) not yet linked to a payment (or linked to a bill of that obligation, with linkedOn set), newest first, those for the amount (may be null) first.
	List<WealthBillCandidateEntity> findRecentPayments(String userId, String fromDay, BigDecimal amount, String obligationId);

	// Frees the payment linked to a bill of that obligation (the bill is closed as skipped). Returns false when it was not linked.
	boolean releasePayment(String userId, String obligationId, String transactionId);

	// Opens a paid or skipped bill of that date again. Returns false when there was none.
	boolean reopenOccurrence(String userId, String obligationId, String dueDate);

	// True when the bill of that date is already paid or skipped.
	boolean isClosed(String userId, String obligationId, String dueDate);

	// Marks the waiting payment paid and links the transaction. Returns false when it was not waiting.
	boolean markPaid(String userId, String occurrenceId, String transactionId, BigDecimal amount);

	// Closes the waiting payment as skipped. Returns false when it was not waiting.
	boolean skipOccurrence(String userId, String occurrenceId);

	// Closes the obligation's payments still waiting for a date before the given day. Returns how many.
	int skipWaitingBefore(String userId, String obligationId, String day);

	// Repeating charges since that day whose last one is on or after the second day.
	List<WealthSubscriptionSuggestionEntity> findSuggestions(String userId, String sinceDay, String recentDay);
}
