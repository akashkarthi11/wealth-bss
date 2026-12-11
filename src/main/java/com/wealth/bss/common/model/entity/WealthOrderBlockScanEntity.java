package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;
import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// The latest order block scan of one share (wealth_order_block_scan): price, the direction of its daily and 15-minute structure, the label and score, the nearest block and the support and resistance blocks.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthOrderBlockScanEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String symbol;
	private String name;
	private String industry;
	private BigDecimal lastPrice;
	private BigDecimal changePct;
	private String biasDay;
	private String bias15m;
	private String label;
	private int score;
	private String zoneType;
	private String zoneState;
	private BigDecimal zoneLow;
	private BigDecimal zoneHigh;
	private BigDecimal zoneDistancePct;
	private BigDecimal atrPct;
	private String weekBias;
	private BigDecimal weekSupportLow;
	private BigDecimal weekSupportHigh;
	private String weekSupportState;
	private BigDecimal weekSupportDistancePct;
	private BigDecimal weekResistanceLow;
	private BigDecimal weekResistanceHigh;
	private String weekResistanceState;
	private BigDecimal weekResistanceDistancePct;
	private BigDecimal supportLow;
	private BigDecimal supportHigh;
	private BigDecimal resistanceLow;
	private BigDecimal resistanceHigh;
	private Timestamp scannedAt;

	@Override
	public String tableName() {
		return "WEALTH_ORDER_BLOCK_SCAN";
	}

	@Override
	public String primaryKey() {
		return "SYMBOL";
	}
}
