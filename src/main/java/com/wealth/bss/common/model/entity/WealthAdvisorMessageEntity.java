package com.wealth.bss.common.model.entity;

import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// Not a table: one saved debate message of a run (content is the saved answer, a JSON text whose "message" is the readable part); position and model come from its metadata.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthAdvisorMessageEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private int sequenceNo;
	private int roundNo;
	private String speaker;
	private String messageType;
	private String summary;
	private String content;
	private String position;
	private String model;
	private Timestamp createdAt;

	@Override
	public String tableName() {
		return "WEALTH_STOCK_ADVISOR_MESSAGES";
	}

	@Override
	public String primaryKey() {
		return "run_id, sequence_no";
	}
}
