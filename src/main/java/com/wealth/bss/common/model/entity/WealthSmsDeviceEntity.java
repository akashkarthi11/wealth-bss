package com.wealth.bss.common.model.entity;

import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// A phone linked to a user for reading bank SMS (table wealth_sms_devices). Only the SHA-256 of its token is kept.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthSmsDeviceEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String id;
	private String userId;
	private String label;
	private String tokenHash;
	private Timestamp createdAt;
	private Timestamp lastSeenAt;
	private int lastRead;
	private int lastSaved;
	private String appVersion;
	private String autoSending;
	private Integer syncMinutes;
	private String lastSmsSeen;
	private String lastCatchUp;
	private Timestamp statusAt;
	private Boolean canSend;

	@Override
	public String tableName() {
		return "WEALTH_SMS_DEVICES";
	}

	@Override
	public String primaryKey() {
		return "id";
	}

	public Boolean getCanSend() {
		return canSend;
	}

	public void setCanSend(Boolean canSend) {
		this.canSend = canSend;
	}

	public String getAppVersion() {
		return appVersion;
	}

	public void setAppVersion(String appVersion) {
		this.appVersion = appVersion;
	}

	public String getAutoSending() {
		return autoSending;
	}

	public void setAutoSending(String autoSending) {
		this.autoSending = autoSending;
	}

	public Integer getSyncMinutes() {
		return syncMinutes;
	}

	public void setSyncMinutes(Integer syncMinutes) {
		this.syncMinutes = syncMinutes;
	}

	public String getLastSmsSeen() {
		return lastSmsSeen;
	}

	public void setLastSmsSeen(String lastSmsSeen) {
		this.lastSmsSeen = lastSmsSeen;
	}

	public String getLastCatchUp() {
		return lastCatchUp;
	}

	public void setLastCatchUp(String lastCatchUp) {
		this.lastCatchUp = lastCatchUp;
	}

	public Timestamp getStatusAt() {
		return statusAt;
	}

	public void setStatusAt(Timestamp statusAt) {
		this.statusAt = statusAt;
	}
}
