package com.wealth.bss.serviceinterface;

import java.util.List;
import java.util.function.BooleanSupplier;

import com.wealth.common.model.dto.admin.ZerodhaSaveRequestDto;
import com.wealth.common.model.dto.admin.ZerodhaSessionRequestDto;
import com.wealth.common.model.dto.admin.ZerodhaStatusDto;

// The signed-in user's own Zerodha (Kite Connect) connection. Read-only: holdings and cash. Every call is for the caller's own keys, kept encrypted and never returned.
// Zerodha has no sign-in a server can do by itself: the user signs in at Zerodha once a day and the request token it hands back is exchanged here for that day's access.
public interface IfZerodhaService extends IfBrokerHoldingsService {

	ZerodhaStatusDto status();

	// Saves the api key and api secret of the user's own Kite Connect app (a blank one keeps the saved value). A changed key ends the day's sign-in.
	// PROVIDER_NOT_FOUND when an admin has not added Zerodha; PROVIDER_INVALID for a value that is too long or has a space or control character.
	ZerodhaStatusDto save(ZerodhaSaveRequestDto request);

	// Exchanges the request token of today's sign-in (or the address Zerodha sent the user back to) for the day's access. CREDENTIALS_INCOMPLETE without the key and secret;
	// PROVIDER_INVALID for a token that is not one; BROKER_FETCH_FAILED when Zerodha refuses it or cannot be reached.
	ZerodhaStatusDto session(ZerodhaSessionRequestDto request);

	// Fetches the user's holdings and cash now into their own Zerodha demat account; the note is kept either way. BROKER_SIGN_IN_NEEDED when today's sign-in is missing or
	// Zerodha no longer accepts it; BROKER_FETCH_FAILED when Zerodha cannot be reached.
	ZerodhaStatusDto fetch();

	// For the timed fetch: one task per user signed in today whose last fetch is older than the interval. A task is true when it worked; a failure is noted on that user only.
	List<BooleanSupplier> dueTasks(int intervalMinutes);

	// Removes the user's keys and sign-in; false when there were none. The holdings already fetched stay.
	boolean remove();
}
