package com.wealth.bss.serviceinterface;

import java.util.List;
import java.util.function.BooleanSupplier;

import com.wealth.common.model.dto.admin.UpstoxSaveRequestDto;
import com.wealth.common.model.dto.admin.UpstoxSessionRequestDto;
import com.wealth.common.model.dto.admin.UpstoxStatusDto;

// The signed-in user's own Upstox connection. Read-only: holdings and cash. Every call is for the caller's own keys, kept encrypted and never returned.
// Upstox has no sign-in a server can do by itself: the user signs in at Upstox once a day and the code it hands back is exchanged here for that day's access.
public interface IfUpstoxService extends IfBrokerHoldingsService {

	UpstoxStatusDto status();

	// Saves the api key, api secret and the registered redirect address of the user's own Upstox app (a blank one keeps the saved value). A changed key ends the day's sign-in.
	// PROVIDER_NOT_FOUND when an admin has not added Upstox; PROVIDER_INVALID for a value that is too long or has a space or control character.
	UpstoxStatusDto save(UpstoxSaveRequestDto request);

	// Exchanges the code of today's sign-in (or the address Upstox sent the user back to) for the day's access. CREDENTIALS_INCOMPLETE without the key and secret;
	// PROVIDER_INVALID for a token that is not one; BROKER_FETCH_FAILED when Upstox refuses it or cannot be reached.
	UpstoxStatusDto session(UpstoxSessionRequestDto request);

	// Fetches the user's holdings and cash now into their own Upstox demat account; the note is kept either way. BROKER_SIGN_IN_NEEDED when today's sign-in is missing or
	// Upstox no longer accepts it; BROKER_FETCH_FAILED when Upstox cannot be reached.
	UpstoxStatusDto fetch();

	// For the timed fetch: one task per user signed in today whose last fetch is older than the interval. A task is true when it worked; a failure is noted on that user only.
	List<BooleanSupplier> dueTasks(int intervalMinutes);

	// Removes the user's keys and sign-in; false when there were none. The holdings already fetched stay.
	boolean remove();
}
