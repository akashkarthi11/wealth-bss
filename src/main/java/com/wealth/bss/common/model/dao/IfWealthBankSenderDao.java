package com.wealth.bss.common.model.dao;

import java.util.List;

import com.wealth.bss.common.model.entity.WealthBankSenderEntity;

// Shared SMS sender names per bank (wealth_bank_senders).
public interface IfWealthBankSenderDao {

	// Every approved row, plus the pending rows this user suggested (null user: approved only).
	List<WealthBankSenderEntity> findUsable(String userId);

	// Every row with its suggester's email, pending first then by bank and name (the admin screen).
	List<WealthBankSenderEntity> findAll();

	// One row by id, or null.
	WealthBankSenderEntity findById(String id);

	// A row with this bank word and sender name whatever its status, or null.
	WealthBankSenderEntity find(String bankName, String senderName);

	// Inserts a row; returns its id. status is approved or pending; suggestedBy may be null.
	String insert(String bankName, String senderName, String status, String suggestedBy);

	// Sets a pending row approved or rejected; false when it is not pending any more.
	boolean decide(String id, String status, String decidedBy);

	// Changes the bank word and sender name of a row whatever its status; false when there is no such row.
	boolean update(String id, String bankName, String senderName);

	// Removes a row; false when there is no such row.
	boolean delete(String id);
}
