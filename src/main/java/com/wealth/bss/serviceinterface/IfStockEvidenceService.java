package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.advisor.EvidenceDto;
import com.wealth.common.model.dto.advisor.EvidenceRunDto;

// The evidence the Stock Advisor reasons from, collected once for every stock anyone holds (common, not a user's). Admin only. Nothing is written to a user's data and nothing is ever guessed: a
// figure is stored only when it was read from the statement NSE filed.
public interface IfStockEvidenceService {

	// Starts collecting the newest financial statement of every Indian share anyone holds, in the background, and returns where it is. NSE's index is asked for each stock; the filed XBRL document is
	// downloaded only when that statement is not stored yet. When a collection is already running nothing new starts and its progress is returned.
	EvidenceRunDto collect();

	// The same start, for the daily job: it runs as this user (the admin who owns the Angel One connection) with no caller check, because the job is started only from the BSS's own service-key route.
	EvidenceRunDto collectAs(String userId);

	// Where the collection is, with no caller check (for the daily job that waits for it): running, how the last one ended, or idle.
	EvidenceRunDto progress();

	// Where the collection is: running with its progress, how the last one ended, or idle.
	EvidenceRunDto status();

	// Every stock anyone holds with its newest stored statement (status "none" when there is none), and where the collection is.
	EvidenceDto list();
}
