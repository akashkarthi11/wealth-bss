package com.wealth.bss.serviceinterface;

// The daily stock evidence job. The BFF ticks once a minute; once a weekday, after the time an admin set (Settings > Environment > Jobs, default 17:00 IST), the BSS runs the evidence steps in order
// as the admin who owns the Angel One connection: the price history of every held share, then the evidence collection (NSE statements, announcements, technical figures), waiting for each to finish.
public interface IfStockEvidenceJobService {

	// Service to service: the BFF's tick, with the shared service key. Starts today's run in the background when the job is on, it is a weekday, the start time has passed and today's run has not
	// been taken (a lock that lasts the day, in Redis, or in memory when Redis is down). Returns 1 when a run was started, otherwise 0. SERVICE_KEY_REJECTED without the key.
	int runDue(String serviceKey);
}
