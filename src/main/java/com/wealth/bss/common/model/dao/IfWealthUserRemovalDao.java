package com.wealth.bss.common.model.dao;

import com.wealth.bss.common.model.entity.WealthRemovedUserEntity;

public interface IfWealthUserRemovalDao {

	// request.removedUser and request.removedBy. In one transaction: copies the user's rows to the backup tables, deletes them, deletes the user.
	// Returns the saved removal with its counts, or null when the user is unknown. Any failure rolls everything back and is thrown.
	WealthRemovedUserEntity remove(WealthRemovedUserEntity request);
}
