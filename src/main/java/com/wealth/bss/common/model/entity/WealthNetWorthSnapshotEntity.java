package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;
import java.sql.Date;

import lombok.Data;
import lombok.EqualsAndHashCode;

// One user's net worth on one day (primary key user_id + snap_date).
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthNetWorthSnapshotEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String userId;
	private Date snapDate;
	private BigDecimal casa;
	private BigDecimal investment;
	private BigDecimal liability;
	private BigDecimal netWorth;
	private Integer accountsCounted;
	private String source;

	@Override
	public String tableName() {
		return "WEALTH_NET_WORTH_SNAPSHOTS";
	}

	@Override
	public String primaryKey() {
		return "user_id, snap_date";
	}
}
