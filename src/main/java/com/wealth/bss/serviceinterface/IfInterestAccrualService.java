package com.wealth.bss.serviceinterface;

import java.math.BigDecimal;
import java.util.List;

// The interest accrual: for each account set up for interest, the interest of every day through yesterday (India time), written to the ledger, and the income entries that follow from it.
// Only the nightly job writes (rules 135); a screen only previews. Running it twice changes nothing: every row has a unique key.
public interface IfInterestAccrualService {

	// What the accrual did, or would do, for one account: status (calculated, up_to_date, no_rate, stale_balance, pending_terms, paused, failed), the rows planned and written, the corrections among them and their total.
	record Outcome(String accountId, String status, int rowsPlanned, int rowsWritten, int corrections, BigDecimal interestTotal) {
	}

	// Every active linked account of the user, through yesterday. A failing account is reported as failed and does not stop the others.
	List<Outcome> accrue(String userId);

	// One account worked out as the nightly job would, with nothing written. Null when the account has no interest set up.
	Outcome preview(String userId, String accountId);

	// The users who have at least one account set up for interest.
	List<String> userIds();
}
