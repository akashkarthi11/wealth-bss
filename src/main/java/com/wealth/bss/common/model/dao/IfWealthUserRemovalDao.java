package com.wealth.bss.common.model.dao;

import com.wealth.bss.common.model.entity.WealthRemovedUserEntity;

public interface IfWealthUserRemovalDao {

	// request.removedUser and request.removedBy. In one transaction: copies the user's rows to the backup tables, deletes them, deletes the user.
	// Returns the saved removal with its counts, or null when the user is unknown. Any failure rolls everything back and is thrown.
	// request.forGood: no copy and no email are kept, and the audit trail of the user's rows and of what they changed is deleted too.
	WealthRemovedUserEntity remove(WealthRemovedUserEntity request);
}
