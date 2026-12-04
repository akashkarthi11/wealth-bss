package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.admin.DatabaseCopyJobSettingsDto;

public interface IfDatabaseCopyService {

	// Copies the main database into the standby (full replace, one transaction). Returns the number of tables copied, 0 when nothing ran. Needs the shared service key.
	int run(String presentedKey);

	// Merges the AI agent's recent writes on the standby into the main. Returns the rows written. Needs the shared service key.
	int pullAgent(String presentedKey);

	// The saved cron for the BFF's copy tick (blank means no override). Needs the shared service key.
	DatabaseCopyJobSettingsDto pickCron(String presentedKey);
}
