package com.wealth.bss.common.model.entity;

import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// One work item of the job queue (table wealth_job_queue) as Settings > Claude work reads it; the payload and result fields are picked out of the JSON.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthJobQueueEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String id;
	private String instruction;
	private String requestedBy;
	private String worker;
	private String status;
	private int attempts;
	private boolean stalled;
	private String resultText;
	private String error;
	private Timestamp createdAt;
	private Timestamp startedAt;
	private Timestamp finishedAt;

	@Override
	public String tableName() {
		return "WEALTH_JOB_QUEUE";
	}

	@Override
	public String primaryKey() {
		return "id";
	}
}
