package com.wealth.bss.serviceinterface;

// The scan of the shares held and the Nifty Total Market list for order blocks, run by the BFF's once-a-minute tick (shared service key, no user token).
public interface IfOrderBlockJobService {

	// 1 when this tick started a scan, otherwise 0 (outside market hours, this 15-minute slot already taken, or nothing due). A wrong key is refused.
	int runDue(String serviceKey);
}
