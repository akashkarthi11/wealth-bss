package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;
import java.sql.Date;

import lombok.Data;
import lombok.EqualsAndHashCode;

// One part of a bond's principal repaid on a day (table wealth_bond_repayments): the percent of the face value.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthBondPartEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String id;
	private String instrumentId;
	private Date dueOn;
	private BigDecimal percent;

	@Override
	public String tableName() {
		return "WEALTH_BOND_REPAYMENTS";
	}

	@Override
	public String primaryKey() {
		return "id";
	}
}
