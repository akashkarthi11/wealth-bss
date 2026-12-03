package com.wealth.bss.common.model.entity;

import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// Not a table: how far the AI Discover search is (shares in the index, looked at in all and today, when the last one finished) and how many shares wait for data (their evidence was not
// complete; they are tried again and are not counted as looked at).
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthDiscoveryProgressEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private int universe;
	private int examinedTotal;
	private int examinedToday;
	private int waitingForData;
	private Timestamp lastExaminedAt;

	@Override
	public String tableName() {
		return "WEALTH_DISCOVERY_UNIVERSE";
	}

	@Override
	public String primaryKey() {
		return "SYMBOL";
	}
}
