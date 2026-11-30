package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;

import lombok.Data;
import lombok.EqualsAndHashCode;

// The month-to-date figures behind the one monthly interest entry: the bank's statement total (and its last day), or the sum of the ledger days.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthInterestMonthEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String periodEnd;
	private BigDecimal total;
	private BigDecimal amount;
	private String lastDay;

	@Override
	public String tableName() {
		return "WEALTH_INTEREST_STATEMENTS";
	}

	@Override
	public String primaryKey() {
		return "id";
	}
}
