package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;
import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// A share AI Discover listed (wealth_discovery_ideas): its debate (runId) ended in BUY with complete evidence. allocationPct is the share of a portfolio the decision suggests.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthDiscoveryIdeaEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String symbol;
	private String name;
	private String runId;
	private Timestamp foundAt;
	private Timestamp expiresAt;
	private Integer confidence;
	private BigDecimal buyPrice;
	private BigDecimal allocationPct;
	private String reason;
	private String risk;

	@Override
	public String tableName() {
		return "WEALTH_DISCOVERY_IDEAS";
	}

	@Override
	public String primaryKey() {
		return "ID";
	}
}
