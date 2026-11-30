package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;

import lombok.Data;
import lombok.EqualsAndHashCode;

// One interest income transaction as the Interest screen lists it.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthInterestHistoryEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String id;
	private BigDecimal amount;
	private String occurredOn;
	private String description;
	private String accountId;
	private String account;
	private String externalRef;

	@Override
	public String tableName() {
		return "WEALTH_TRANSACTIONS";
	}

	@Override
	public String primaryKey() {
		return "id";
	}
}
