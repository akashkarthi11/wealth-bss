package com.wealth.bss.common.model.entity;

import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// One SMS waiting for, or handled by, the owner's phone (table wealth_sms_outbox). queued is only filled by the latest-per-person read (how many of the person's messages are still waiting) and sentToday by the per-phone read.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthSmsOutboxEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String id;
	private String userId;
	private String personId;
	private String toNumber;
	private String body;
	private String kind;
	private String status;
	private String deviceId;
	private int attempts;
	private Timestamp prevRemindedAt;
	private Timestamp takenAt;
	private Timestamp sentAt;
	private String error;
	private Timestamp createdAt;
	private java.sql.Date sendOn;
	private int queued;
	private int sentToday;

	@Override
	public String tableName() {
		return "WEALTH_SMS_OUTBOX";
	}

	@Override
	public String primaryKey() {
		return "id";
	}
}
