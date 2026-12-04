package com.wealth.bss.serviceinterface;

public interface IfDatabaseCopyService {

	// Copies the main database into the standby (full replace, one transaction). Returns the number of tables copied, 0 when nothing ran. Needs the shared service key.
	int run(String presentedKey);
}
