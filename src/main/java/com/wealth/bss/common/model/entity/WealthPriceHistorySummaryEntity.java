package com.wealth.bss.common.model.entity;

import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// Not a table: what the stored daily closes of one source look like, for a user's active holdings or for one instrument. days = the most closes any one stock has (or the count for one instrument); firstAsOf and lastAsOf = the oldest and newest close (null when none).
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthPriceHistorySummaryEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private int days;
	private Timestamp firstAsOf;
	private Timestamp lastAsOf;

	@Override
	public String tableName() {
		return "WEALTH_INSTRUMENT_PRICES";
	}

	@Override
	public String primaryKey() {
		return "instrument_id, as_of, source";
	}
}
