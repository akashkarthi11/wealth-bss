package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;

// A repeating charge in the transactions: its description, amount, how often it was seen, the last day and the account it was paid from.
public class WealthSubscriptionSuggestionEntity {

	private String name;
	private BigDecimal amount;
	private int count;
	private String lastOn;
	private String accountId;
	private String account;

	public String getName() {
		return name;
	}

	public void setName(String name) {
		this.name = name;
	}

	public BigDecimal getAmount() {
		return amount;
	}

	public void setAmount(BigDecimal amount) {
		this.amount = amount;
	}

	public int getCount() {
		return count;
	}

	public void setCount(int count) {
		this.count = count;
	}

	public String getLastOn() {
		return lastOn;
	}

	public void setLastOn(String lastOn) {
		this.lastOn = lastOn;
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
}
