package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.sql.Date;

import lombok.Data;
import lombok.EqualsAndHashCode;

// A share of the AI Discover 2 scan (wealth_discover2_stock): its figures from NSE's daily files, where it stands, and the notes of the research roles (JSON text, role to note).
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthDiscover2StockEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String symbol;
	private String name;
	private String industry;
	private String isin;
	private BigDecimal closePrice;
	private BigDecimal high52w;
	private BigDecimal low52w;
	private BigDecimal turnoverLacs;
	private BigDecimal deliveryPct;
	private Date tradedOn;
	private BigDecimal screenScore;
	private String status;
	private String note;
	private String notes;
	private int attempts;
	private Timestamp collectedAt;
	private Timestamp researchedAt;
	private Timestamp changedAt;

	@Override
	public String tableName() {
		return "WEALTH_DISCOVER2_STOCK";
	}

	@Override
	public String primaryKey() {
		return "SYMBOL";
	}
}
