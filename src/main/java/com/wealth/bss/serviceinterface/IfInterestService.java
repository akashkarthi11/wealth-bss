package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.interest.InterestAccountRequestDto;
import com.wealth.common.model.dto.interest.InterestAccountResultDto;
import com.wealth.common.model.dto.interest.InterestViewDto;

// The Interest screen. Each user sees and sets up their own accounts only. Setting an account up writes its rate and how it is paid; the interest itself is written only by the nightly job.
public interface IfInterestService {

	// The accounts that earn interest (rate, how it is paid, what the ledger holds, what was credited, the open period), the accounts still to set up, the latest interest entries and the form's choices.
	InterestViewDto view();

	// Sets up or changes the interest of one of the caller's savings, current or fixed-deposit accounts, then previews what the nightly job will work out for it (nothing written by the preview).
	// INTEREST_ACCOUNT_INVALID (not a savings, current or deposit account), WEALTH_ACCOUNT_NOT_FOUND, INTEREST_FREQUENCY_INVALID, INTEREST_DATE_INVALID, INTEREST_RATE_INVALID (no rate given for a new
	// account, or not above 0 up to 100), INTEREST_RATE_FIXED (the account follows a published rate), INTEREST_RATE_START_INVALID, INTEREST_PAYOUT_INVALID, INTEREST_SETTING_INVALID, FD_TERMS_INVALID.
	InterestAccountResultDto updateAccount(InterestAccountRequestDto request);
}
