package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;
import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// Not a table: one stored price of an instrument (asOf = when the price counts from, price in rupees); source and fetchedAt are filled only where a query asks for them.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthDailyCloseEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private Timestamp asOf;
	private BigDecimal price;
	private String source;
	private Timestamp fetchedAt;

	@Override
	public String tableName() {
		return "WEALTH_INSTRUMENT_PRICES";
	}

	@Override
	public String primaryKey() {
		return "instrument_id, as_of, source";
	}
}
