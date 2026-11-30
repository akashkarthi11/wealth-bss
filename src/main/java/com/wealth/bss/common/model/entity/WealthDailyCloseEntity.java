package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;
import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// Not a table: one stored daily close of an instrument (asOf = when the close counts from, price in rupees).
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthDailyCloseEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private Timestamp asOf;
	private BigDecimal price;

	@Override
	public String tableName() {
		return "WEALTH_INSTRUMENT_PRICES";
	}

	@Override
	public String primaryKey() {
		return "instrument_id, as_of, source";
	}
}
