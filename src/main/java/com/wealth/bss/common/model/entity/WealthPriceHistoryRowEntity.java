package com.wealth.bss.common.model.entity;

import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// Not a table: one held stock with the daily closes stored for it (days, firstAsOf, lastAsOf) and the other prices stored (otherRows, otherLastAsOf).
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthPriceHistoryRowEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String symbol;
	private String name;
	private String exchange;
	private int days;
	private Timestamp firstAsOf;
	private Timestamp lastAsOf;
	private int otherRows;
	private Timestamp otherLastAsOf;

	@Override
	public String tableName() {
		return "WEALTH_INSTRUMENT_PRICES";
	}

	@Override
	public String primaryKey() {
		return "instrument_id, as_of, source";
	}
}
