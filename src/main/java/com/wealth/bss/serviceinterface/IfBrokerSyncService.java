package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.admin.BrokerHistoryResultDto;
import com.wealth.common.model.dto.admin.BrokerUserSaveRequestDto;
import com.wealth.common.model.dto.admin.BrokerUserStatusDto;
import com.wealth.common.model.dto.admin.ProviderRequestDto;
import com.wealth.common.model.dto.admin.ThirdPartyDto;

// Reads the holdings from the broker and writes them to the investment tables (instruments, holdings, prices). Only Angel One for now.
public interface IfBrokerSyncService extends IfBrokerHoldingsService {

	// Admin only. Fetches now for the provider (angel-one). CREDENTIALS_INCOMPLETE when a login value is missing, BROKER_FETCH_FAILED when the broker refuses or cannot be reached.
	// The row's last-fetch note is saved either way; the row is returned.
	ThirdPartyDto fetchNow(ProviderRequestDto request);

	// The signed-in user's own Angel One connection. The login is kept encrypted in the user's own connection row and never returned. A login saved earlier as the shared one is moved to its owner on first use.
	BrokerUserStatusDto userStatus();

	// The caller's own saved login values in plain text, for the show buttons on the Connections screen. Never logged, never cached.
	BrokerUserSaveRequestDto userValuesShown();

	// Saves the entered login values (a blank one keeps the saved value) and the daily-fetch switch. PROVIDER_NOT_FOUND when an admin has not added Angel One; PROVIDER_INVALID
	// for a value that is too long or has a control character.
	BrokerUserStatusDto userSave(BrokerUserSaveRequestDto request);

	// Signs in once with the user's login to check it; the result is kept. CREDENTIALS_INCOMPLETE when a value is missing.
	BrokerUserStatusDto userTest();

	// Fetches the user's own holdings and cash now into their own demat account; the note is kept either way. CREDENTIALS_INCOMPLETE, BROKER_FETCH_FAILED.
	BrokerUserStatusDto userFetch();

	// Admin only. Starts fetching about 420 days of daily closes from Angel One for every Indian share that anyone holds, in the background, and returns where it is. The prices are market data,
	// not a user's: one set for everyone, stored once per share (the closes already stored are kept), so the technical figures can be worked out. It signs in with the admin's own Angel One login
	// (the tokens come from its holdings, or from Angel One's search for a share it does not hold). Only the days that are missing are asked for; one call a second; a share that fails is counted and
	// the others go on. When a fetch is already running nothing new starts and its progress is returned. PROVIDER_NOT_FOUND, CREDENTIALS_INCOMPLETE; a sign-in failure shows in the note of the end result.
	default BrokerHistoryResultDto priceHistoryStart() {
		return priceHistoryStart(null);
	}

	// The same, from a chosen first day (yyyy-MM-dd, within the last 1825 days and before today); null or empty keeps the automatic window. HISTORY_FROM_INVALID for any other date.
	BrokerHistoryResultDto priceHistoryStart(String fromDate);

	// The same start, for the daily stock evidence job: it signs in with this user's own saved login (the admin who owns the Angel One connection) and has no caller check, because the job
	// is started only from the BSS's own service-key route. PROVIDER_NOT_FOUND, CREDENTIALS_INCOMPLETE as for the button.
	BrokerHistoryResultDto priceHistoryStartAs(String userId);

	// Where the price history fetch is, with no caller check (for the daily job that waits for it).
	BrokerHistoryResultDto priceHistoryProgress();

	// Admin only. Where the price history fetch is: running with its progress, how the last one ended, or idle (with the days already stored).
	BrokerHistoryResultDto priceHistoryStatus();

	// Removes the user's login; false when there was none.
	boolean userRemove();

	// Service to service: the BFF calls this once a minute with the shared service key. Fetches the holdings of every user who is due now: auto-fetch on, inside the market window
	// (weekdays 09:15-15:30 IST), their own interval (1 to 60 minutes) passed since the last fetch, and not paused as a holiday (the same holdings over 30 minutes). Does nothing outside the window.
	// A failure is noted on that user's connection and never stops the next user. Returns how many users were fetched. SERVICE_KEY_REJECTED without the key.
	int syncDue(String serviceKey);
}
