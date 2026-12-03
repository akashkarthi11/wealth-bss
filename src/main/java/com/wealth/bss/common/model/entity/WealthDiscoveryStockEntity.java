package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;
import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// A share of the AI Discover list (wealth_discovery_universe): where it stands in the search (status waiting, preparing or debating; runId is its debate) and how its last look ended.
// The same class carries the result of a run (decision, evidenceGate, confidence, buyPrice, allocationPct, reason, risk); status is then the status of that run.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthDiscoveryStockEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String symbol;
	private String name;
	private String industry;
	private String isin;
	private BigDecimal closePrice;
	private BigDecimal high52w;
	private BigDecimal low52w;
	private BigDecimal score;
	private String status;
	private String runId;
	private Timestamp examinedAt;
	private String result;
	// when the row (or the run) last changed
	private Timestamp changedAt;
	private String decision;
	private String evidenceGate;
	private BigDecimal confidence;
	private BigDecimal buyPrice;
	private BigDecimal allocationPct;
	private String reason;
	private String risk;
	// the evidence types a run said were missing, comma-separated
	private String missing;

	@Override
	public String tableName() {
		return "WEALTH_DISCOVERY_UNIVERSE";
	}

	@Override
	public String primaryKey() {
		return "SYMBOL";
	}
}
