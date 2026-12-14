package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;

// A transaction that may be the payment of a bill; day is YYYY-MM-DD.
public class WealthBillCandidateEntity {

	private String transactionId;
	private String day;
	private String description;
	private BigDecimal amount;
	private String account;
	private String linkedOn;

	public String getLinkedOn() {
		return linkedOn;
	}

	public void setLinkedOn(String linkedOn) {
		this.linkedOn = linkedOn;
	}

	public String getTransactionId() {
		return transactionId;
	}

	public void setTransactionId(String transactionId) {
		this.transactionId = transactionId;
	}

	public String getDay() {
		return day;
	}

	public void setDay(String day) {
		this.day = day;
	}

	public String getDescription() {
		return description;
	}

	public void setDescription(String description) {
		this.description = description;
	}

	public BigDecimal getAmount() {
		return amount;
	}

	public void setAmount(BigDecimal amount) {
		this.amount = amount;
	}

	public String getAccount() {
		return account;
	}

	public void setAccount(String account) {
		this.account = account;
	}
}
