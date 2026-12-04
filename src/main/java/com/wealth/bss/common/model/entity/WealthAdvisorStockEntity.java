package com.wealth.bss.common.model.entity;

import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// Not a table: a held stock with its newest Stock Advisor run and that run's report (decision and summary), or only the symbol when it was never run.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthAdvisorStockEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String symbol;
	// a holder of the stock, filled only by the query of the new stocks
	private String userId;
	private String company;
	private String runId;
	private String status;
	private Integer step;
	private Timestamp runAt;
	private String lastError;
	private String decision;
	private String summary;
	private java.math.BigDecimal confidence;
	private String biggestRisk;
	// the CIO's evidence_gate object as saved, raw JSON text (required/verified/missing evidence types); null until parsed into tags by the service.
	private String evidenceGate;

	@Override
	public String tableName() {
		return "WEALTH_STOCK_ADVISOR_RUNS";
	}

	@Override
	public String primaryKey() {
		return "id";
	}
}
