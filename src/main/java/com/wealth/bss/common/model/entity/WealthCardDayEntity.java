package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;

import lombok.Data;
import lombok.EqualsAndHashCode;

// What one day did to a credit card: spent (spends and investments on it) and paid (payments to the card and refunds).
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthCardDayEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String day;
	private BigDecimal spent;
	private BigDecimal paid;

	@Override
	public String tableName() {
		return "WEALTH_TRANSACTIONS";
	}

	@Override
	public String primaryKey() {
		return "occurred_on";
	}
}
