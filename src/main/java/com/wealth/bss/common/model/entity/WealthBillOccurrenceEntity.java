package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;

// One payment waiting (table wealth_payment_occurrences with its obligation): kind is card or subscription; dueDate is YYYY-MM-DD.
public class WealthBillOccurrenceEntity {

	private String id;
	private String obligationId;
	private String dueDate;
	private BigDecimal expectedAmount;
	private String kind;
	private String title;
	private String accountId;
	private String account;
	private String subscriptionId;

	public String getId() {
		return id;
	}

	public void setId(String id) {
		this.id = id;
	}

	public String getObligationId() {
		return obligationId;
	}

	public void setObligationId(String obligationId) {
		this.obligationId = obligationId;
	}

	public String getDueDate() {
		return dueDate;
	}

	public void setDueDate(String dueDate) {
		this.dueDate = dueDate;
	}

	public BigDecimal getExpectedAmount() {
		return expectedAmount;
	}

	public void setExpectedAmount(BigDecimal expectedAmount) {
		this.expectedAmount = expectedAmount;
	}

	public String getKind() {
		return kind;
	}

	public void setKind(String kind) {
		this.kind = kind;
	}

	public String getTitle() {
		return title;
	}

	public void setTitle(String title) {
		this.title = title;
	}

	public String getAccountId() {
		return accountId;
	}

	public void setAccountId(String accountId) {
		this.accountId = accountId;
	}

	public String getAccount() {
		return account;
	}

	public void setAccount(String account) {
		this.account = account;
	}

	public String getSubscriptionId() {
		return subscriptionId;
	}

	public void setSubscriptionId(String subscriptionId) {
		this.subscriptionId = subscriptionId;
	}
}
