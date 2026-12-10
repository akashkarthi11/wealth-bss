package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;

import lombok.Data;
import lombok.EqualsAndHashCode;

// One day of interest for one account, summed over its ledger rows (a correction row is added to the day it corrects).
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthInterestDayEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String day;
	private String accountId;
	private BigDecimal amount;
	private String createdAt;

	@Override
	public String tableName() {
		return "WEALTH_INTEREST_LEDGER";
	}

	@Override
	public String primaryKey() {
		return "accrual_date, account_key";
	}
}
