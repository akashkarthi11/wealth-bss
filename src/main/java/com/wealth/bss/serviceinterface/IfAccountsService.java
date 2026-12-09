package com.wealth.bss.serviceinterface;

import java.util.List;

import com.wealth.common.model.dto.AccountIdRequestDto;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.account.AccountBillingRequestDto;
import com.wealth.common.model.dto.account.AccountCardRequestDto;
import com.wealth.common.model.dto.account.AccountCreateRequestDto;
import com.wealth.common.model.dto.account.AccountUpdateRequestDto;
import com.wealth.common.model.dto.account.BalanceRecordRequestDto;
import com.wealth.common.model.dto.account.BalanceRecordResultDto;
import com.wealth.common.model.dto.account.FdTermsRequestDto;
import com.wealth.common.model.dto.account.AccountDetailDto;
import com.wealth.common.model.dto.account.AccountDto;
import com.wealth.common.model.dto.account.AccountSplitDto;
import com.wealth.common.model.dto.account.AccountSubtypeDto;
import com.wealth.common.model.dto.account.AccountsOverviewDto;

// Every call reads only the signed-in user's rows (user id from the token context).
public interface IfAccountsService {

	// Active accounts grouped by bank, each with its latest balance, plus totals for the user and for each bank.
	AccountsOverviewDto overview();

	// The dashboard Refresh button: asks for a fresh read at once (at most every few seconds per user) and returns what is cached now; fetchedAt tells when it was read.
	AccountsOverviewDto refresh();

	// The same figures worked out for one user with no request behind it (the nightly net worth job); never cached.
	AccountsOverviewDto overviewOf(String userId);

	// Adds an account for the caller (the bank is the institution text, so a bank exists once it has an account). A fixed deposit may carry its terms. Admin only, except an investment account
	// (a type valued by holdings), which any signed-in user may add.
	// ACCOUNT_TYPE_INVALID, ACCOUNT_DETAILS_INVALID, ACCOUNT_CURRENCY_INVALID, FD_TERMS_INVALID, ACCOUNT_EXISTS (same institution, type and name).
	AccountDto create(AccountCreateRequestDto request);

	// Any signed-in user, for their own active investment account (type valued by holdings) only: changes its institution, name and masked identifier (blank clears it).
	// ACCOUNT_DETAILS_INVALID for bad text, WEALTH_ACCOUNT_NOT_FOUND for another user's or a non-investment or inactive account.
	AccountDto update(AccountUpdateRequestDto request);

	// Admin only. Records a balance for one of the caller's active accounts that is valued by balance (not by holdings). status is verified (from the bank) or reported (an
	// estimate); pending_reconciliation is never used. asOf defaults to now and must not be in the future. A second balance at the same moment is not stored (stored = false).
	// A verified, newer balance of a savings or current account is also copied onto the account row. dryRun stores nothing.
	BalanceRecordResultDto recordBalance(BalanceRecordRequestDto request);

	// Admin only. Changes the terms of one of the caller's fixed deposits; a term that is not sent keeps its value. FD_TERMS_INVALID for another type or terms that do not fit.
	AccountDto updateFdTerms(FdTermsRequestDto request);

	// Admin only. Closes one of the caller's active accounts: it leaves the totals, interest stops and it is listed under closed accounts; its history stays. Closing a closed account
	// changes nothing. WEALTH_ACCOUNT_NOT_FOUND for another user's account, INVALID_REQUEST for an account that is neither active nor closed.
	AccountDto closeAccount(AccountIdRequestDto request);

	// Admin only. The reverse of closeAccount: a closed account becomes active again.
	AccountDto reopenAccount(AccountIdRequestDto request);

	// The caller sets the bill day and the payment due day (each 1 to 31, a day left out clears it) of one of their own active card or loan accounts. ACCOUNT_BILLING_INVALID for a day outside 1 to 31 or
	// an account that is not a card or loan, WEALTH_ACCOUNT_NOT_FOUND for another user's account. The account then carries both days and the next date of each.
	AccountDto updateBilling(AccountBillingRequestDto request);

	// The caller sets the credit limit, the billed amount and the unbilled amount (each 0 or more, one left out is cleared) of one of their own active credit cards. ACCOUNT_CARD_INVALID for a negative or
	// too large amount or an account that is not a credit card, WEALTH_ACCOUNT_NOT_FOUND for another user's account.
	AccountDto updateCard(AccountCardRequestDto request);

	// One account with its balance history and splits; WEALTH_ACCOUNT_NOT_FOUND when it is not the caller's.
	AccountDetailDto detail(IdRequestDto request);

	// The account types, for forms and uploads.
	List<AccountSubtypeDto> subtypes();

	// The active splits of one account with their estimated balances.
	List<AccountSplitDto> splits(AccountIdRequestDto request);
}
