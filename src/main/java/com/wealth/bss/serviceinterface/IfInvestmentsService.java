package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.invest.HoldingCloseRequestDto;
import com.wealth.common.model.dto.invest.HoldingDto;
import com.wealth.common.model.dto.invest.HoldingSaveRequestDto;
import com.wealth.common.model.dto.invest.InvestmentsDto;
import com.wealth.common.model.dto.invest.PriceHistoryDto;

// Reads only the signed-in user's holdings (user id from the token context).
public interface IfInvestmentsService {

	// Every active holding with its instrument, latest price, current value and gain, largest value first, plus totals in rupees over the priced rupee holdings.
	InvestmentsDto list();

	// The Refresh button: asks for a fresh read at once (at most every few seconds per user) and returns what is cached now; fetchedAt tells when it was read.
	InvestmentsDto refresh();

	// Every active holding of the caller with the daily closes stored for it (how many, the oldest and the newest day) and the other prices stored. Read straight from the database, not cached: it is what the
	// Price history screen shows right after a price history fetch.
	PriceHistoryDto priceHistory();

	// The stored daily closes of one stock on the Price history list (an admin: any stock anyone holds; another user: only their own), oldest first.
	com.wealth.common.model.dto.invest.PriceChartDto priceCloses(com.wealth.common.model.dto.invest.PriceChartRequestDto request);

	// Closes (soft, quantity 0) one active manual holding of the caller's own active investment account and returns the refreshed list. HOLDING_ACCOUNT_INVALID for an account that is not
	// the caller's, active and valued by holdings; HOLDING_INVALID for a holding that is not active there or is priced by a broker; INVALID_REQUEST for a bad id.
	InvestmentsDto closeHolding(HoldingCloseRequestDto request);

	// Any signed-in user, for their own accounts. Adds or corrects one holding of the caller's investment account (valued by holdings) by hand: a mutual fund, digital gold or silver, a broker account that cannot be
	// fetched. HOLDING_ACCOUNT_INVALID when the account is not the caller's, not active, not valued by holdings or the asset class does not fit its type; HOLDING_INVALID for a bad
	// name, symbol, unit, quantity, value, price or date. The price is saved as a manual price on that day and the lists are dropped from the cache.
	HoldingDto saveHolding(HoldingSaveRequestDto request);
}
