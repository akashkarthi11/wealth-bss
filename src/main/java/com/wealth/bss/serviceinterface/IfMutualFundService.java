package com.wealth.bss.serviceinterface;

import java.util.List;

// Mutual funds: the holdings come from the statement (CAS) that CAMS and KFintech mail, and the value is kept current with the daily NAV from AMFI.
public interface IfMutualFundService {

	// Whether the text of an opened PDF is a mutual fund statement (so it is not read as a bank statement).
	boolean isStatement(String text);

	// Saves the funds of a statement as the user's holdings in their Mutual funds account (made on the first import): a fund no longer in the statement is closed, and the
	// newest NAVs are fetched after. Returns lines for the screen (how many funds, then each fund with its units and value); empty when no fund could be read, and nothing is changed then.
	List<String> importStatement(String userId, String text);

	// Fetches today's NAV list once and stores the NAV of every fund anyone holds (a NAV already stored for that day is left). Returns how many funds got a NAV; 0 when
	// nobody holds a fund or the list could not be fetched. Never throws.
	int refreshNavs();
}
