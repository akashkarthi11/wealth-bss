package com.wealth.bss.common.model.dao;

import java.sql.Date;
import java.util.List;

import com.wealth.bss.common.model.entity.WealthNetWorthSnapshotEntity;

public interface IfWealthNetWorthDao {

	// The user's days from `from` on (all when null), oldest first.
	List<WealthNetWorthSnapshotEntity> findByUser(String userId, Date from);

	// Every user that has an active account.
	List<String> findUserIds();

	// One row per user and day: a second write on the same day replaces the first (source nightly).
	void upsert(WealthNetWorthSnapshotEntity entity);
}
