package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.tax.TaxInputsDto;
import com.wealth.common.model.dto.tax.TaxRequestDto;
import com.wealth.common.model.dto.tax.TaxSummaryDto;

// The signed-in user's income tax estimate for one tax year: income found in their transactions, what they typed in, and both regimes.
public interface IfTaxService {

	TaxSummaryDto summary(TaxRequestDto request);

	// Saves the caller's own figures for the year (a box left empty is cleared) and returns the new summary. INVALID_REQUEST for a bad year or amount.
	TaxSummaryDto saveInputs(TaxInputsDto request);

	// Sets the buy day of one holding (empty clears it) and returns the new summary.
	TaxSummaryDto saveHoldingDate(com.wealth.common.model.dto.tax.TaxHoldingDateDto request);
}
