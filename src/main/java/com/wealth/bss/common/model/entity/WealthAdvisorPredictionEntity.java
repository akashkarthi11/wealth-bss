package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;
import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// Not a table: one Stock Advisor prediction, read either to be judged (id, instrumentId, ticker, action, asOf, referencePrice, horizonDays) or already judged and shown on the scorecard
// (company and totalSteps from its run; outcome, observedPrice, stockReturnPct and evaluatedAt from its evaluation, null while still pending).
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthAdvisorPredictionEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String id;
	private String instrumentId;
	private String ticker;
	private String company;
	private String action;
	private Timestamp asOf;
	private BigDecimal referencePrice;
	private Integer horizonDays;
	private Integer totalSteps;
	private String outcome;
	private BigDecimal observedPrice;
	private BigDecimal stockReturnPct;
	private Timestamp evaluatedAt;

	@Override
	public String tableName() {
		return "WEALTH_STOCK_ADVISOR_PREDICTIONS";
	}

	@Override
	public String primaryKey() {
		return "id";
	}
}
