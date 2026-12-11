package com.wealth.bss.serviceinterface;

// AI Discover 2's tick, run by the BFF's once-a-minute job (shared service key, no user token): one round of the scan, as much as fits in under a minute.
public interface IfDiscover2JobService {

	// 1 when this tick started a round of work, otherwise 0. KarthiException (service key rejected) when the key is wrong.
	int runDue(String serviceKey);
}
