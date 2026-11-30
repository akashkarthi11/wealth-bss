package com.wealth.bss.common.model.entity;

import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// One piece of evidence about a stock (table wealth_stock_advisor_research_sources). runId is null for evidence shared by every run (a stored financial statement); evidence is the JSON text.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthResearchSourceEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String id;
	private String runId;
	private String ticker;
	private String sourceType;
	private String title;
	private String url;
	private String publisher;
	private Timestamp publishedAt;
	private Timestamp retrievedAt;
	private String excerpt;
	private String evidence;
	private String verificationStatus;

	@Override
	public String tableName() {
		return "WEALTH_STOCK_ADVISOR_RESEARCH_SOURCES";
	}

	@Override
	public String primaryKey() {
		return "id";
	}
}
