package com.wealth.bss.serviceinterface;

// The nightly interest job. The BFF ticks once a minute; once a day, after 02:00 India time, the BSS accrues the interest of every user's accounts through yesterday and writes the ledger and the income entries.
public interface IfInterestJobService {

	// Service to service: the BFF's tick, with the shared service key. Starts today's run in the background when 02:00 has passed and today's run has not been taken (a lock that lasts the day, in Redis, or in
	// memory when Redis is down). Returns 1 when a run was started, otherwise 0. SERVICE_KEY_REJECTED without the key.
	int runDue(String serviceKey);
}
