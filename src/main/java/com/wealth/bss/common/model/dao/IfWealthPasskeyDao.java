package com.wealth.bss.common.model.dao;

import java.util.List;

import com.wealth.bss.common.model.entity.WealthPasskeyEntity;

// The passkeys kept for sign-in.
public interface IfWealthPasskeyDao {

	// A user's passkeys, newest first.
	List<WealthPasskeyEntity> findByUser(String userId);

	List<WealthPasskeyEntity> findByCredential(String credentialId);

	List<WealthPasskeyEntity> findByHandle(String userHandle);

	void insert(WealthPasskeyEntity passkey);

	void updateUsage(String id, long signCount);

	// Only the user's own; false when there was none.
	boolean deleteOwn(String id, String userId);
}
