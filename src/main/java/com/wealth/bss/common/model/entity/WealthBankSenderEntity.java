package com.wealth.bss.common.model.entity;

import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// A shared SMS sender name for a bank (table wealth_bank_senders): "a sender id containing SENDER_NAME is the bank whose name contains BANK_NAME".
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthBankSenderEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String id;
	private String bankName;
	private String senderName;
	private String status;
	private String suggestedBy;
	private String suggestedByEmail;
	private Timestamp createdAt;

	@Override
	public String tableName() {
		return "WEALTH_BANK_SENDERS";
	}

	@Override
	public String primaryKey() {
		return "id";
	}
}
