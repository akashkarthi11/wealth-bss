package com.wealth.bss.serviceinterface;

import java.math.BigDecimal;

// AI Discover 2: the history of a share's filed results (the filings NSE lists for it, not only the newest one) turned into the figures the research roles need.
public interface IfDiscover2FinancialsService {

	// Reads the share's recent filings from NSE and stores one shared evidence row (type financial_history) with the periods and the figures computed from them. Returns a short note ("history stored,
	// 9 filings", "history up to date", "no filings"). NseFilingClient.Unavailable when NSE refuses or cannot be reached; nothing is stored then.
	String collect(String symbol, BigDecimal close);
}
