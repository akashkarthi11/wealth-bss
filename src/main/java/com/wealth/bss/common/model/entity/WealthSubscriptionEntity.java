package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;

// A subscription (table wealth_subscriptions): nextDueDate is YYYY-MM-DD; account is the paying account's name and last digits.
public class WealthSubscriptionEntity extends GenericEntity {

	private String id;
	private String userId;
	private String providerKey;
	private String providerName;
	private String mandateKey;
	private BigDecimal amount;
	private String frequency;
	private String status;
	private String nextDueDate;
	private String sourceAccountId;
	private String account;
	private String obligationId;

	public String getId() {
		return id;
	}

	public void setId(String id) {
		this.id = id;
	}

	public String getUserId() {
		return userId;
	}

	public void setUserId(String userId) {
		this.userId = userId;
	}

	public String getProviderKey() {
		return providerKey;
	}

	public void setProviderKey(String providerKey) {
		this.providerKey = providerKey;
	}

	public String getProviderName() {
		return providerName;
	}

	public void setProviderName(String providerName) {
		this.providerName = providerName;
	}

	public String getMandateKey() {
		return mandateKey;
	}

	public void setMandateKey(String mandateKey) {
		this.mandateKey = mandateKey;
	}

	public BigDecimal getAmount() {
		return amount;
	}

	public void setAmount(BigDecimal amount) {
		this.amount = amount;
	}

	public String getFrequency() {
		return frequency;
	}

	public void setFrequency(String frequency) {
		this.frequency = frequency;
	}

	public String getStatus() {
		return status;
	}

	public void setStatus(String status) {
		this.status = status;
	}

	public String getNextDueDate() {
		return nextDueDate;
	}

	public void setNextDueDate(String nextDueDate) {
		this.nextDueDate = nextDueDate;
	}

	public String getSourceAccountId() {
		return sourceAccountId;
	}

	public void setSourceAccountId(String sourceAccountId) {
		this.sourceAccountId = sourceAccountId;
	}

	public String getAccount() {
		return account;
	}

	public void setAccount(String account) {
		this.account = account;
	}

	public String getObligationId() {
		return obligationId;
	}

	public void setObligationId(String obligationId) {
		this.obligationId = obligationId;
	}

	@Override
	public String tableName() {
		return "wealth_subscriptions";
	}

	@Override
	public String primaryKey() {
		return "id";
	}
}
