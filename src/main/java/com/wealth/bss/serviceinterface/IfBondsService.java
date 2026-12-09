package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.invest.BondDto;
import com.wealth.common.model.dto.invest.BondListDto;
import com.wealth.common.model.dto.invest.BondLookupDto;
import com.wealth.common.model.dto.invest.BondLookupRequestDto;
import com.wealth.common.model.dto.invest.BondSaveRequestDto;

// Bonds: what each one pays and when. The holding itself (how many, what was paid, the price) stays with the investments service.
public interface IfBondsService {

	// The caller's bond holdings with their terms and payout calendar. Read straight from the database.
	BondListDto list();

	// Admin only. Searches the web (Exa) for an ISIN or a name and returns the terms most pages agree on, the fields only one page states, the disagreements and the pages.
	// Saves nothing. No Exa key, Exa down or nothing found: found is false and note says why. INVALID_REQUEST for a query shorter than 3 or longer than 80 characters.
	BondLookupDto lookup(BondLookupRequestDto request);

	// Admin only. Checks the terms first: anything missing or wrong comes back in problems and nothing is saved. previewOnly returns the payout calendar the terms give and
	// saves nothing. Otherwise the holding is saved like any holding (HOLDING_INVALID, HOLDING_ACCOUNT_INVALID), then its ISIN, purchase day, terms and calendar.
	BondDto save(BondSaveRequestDto request);
}
