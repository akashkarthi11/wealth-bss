package com.wealth.bss.common.model.entity;

import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// Not a table: what is stored for one ticker as NSE announcements and news. total = how many, newestAt and newestCategory = the newest one's time and NSE category.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthAnnouncementSummaryEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String ticker;
	private int total;
	private Timestamp newestAt;
	private String newestCategory;

	@Override
	public String tableName() {
		return "WEALTH_STOCK_ADVISOR_RESEARCH_SOURCES";
	}

	@Override
	public String primaryKey() {
		return "ticker";
	}
}
