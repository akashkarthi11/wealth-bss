package com.wealth.bss.serviceinterface;

// What every broker offers in the same way, for the one call that fetches them all. Always for the signed-in user's own connection. A new broker implements this and is included by itself.
public interface IfBrokerHoldingsService {

	// The provider key, for example angel-one.
	String brokerProvider();

	// The provider is switched on and the user has saved what a fetch needs.
	boolean brokerConnected();

	// Fetches the user's holdings now and saves them. BROKER_SIGN_IN_NEEDED or BROKER_FETCH_FAILED when it could not; the reason is then in brokerNote.
	void fetchHoldings();

	// How the last fetch ended, for example "12 holdings, 1 closed"; it begins with "Failed" when it failed. Null before the first fetch.
	String brokerNote();
}
