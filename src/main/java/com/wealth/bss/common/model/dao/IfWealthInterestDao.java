package com.wealth.bss.common.model.dao;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;

import com.wealth.bss.common.model.entity.WealthAccountBalanceEntity;
import com.wealth.bss.common.model.entity.WealthAccountEntity;
import com.wealth.bss.common.model.entity.WealthBankRateEntity;
import com.wealth.bss.common.model.entity.WealthInterestDayEntity;
import com.wealth.bss.common.model.entity.WealthInterestHistoryEntity;
import com.wealth.bss.common.model.entity.WealthInterestLedgerEntity;
import com.wealth.bss.common.model.entity.WealthInterestLinkEntity;
import com.wealth.bss.common.model.entity.WealthInterestMonthEntity;
import com.wealth.bss.common.model.entity.WealthInterestRateAccountEntity;
import com.wealth.bss.common.model.entity.WealthInterestRateEntity;
import com.wealth.bss.common.model.entity.WealthInterestSetupEntity;
import com.wealth.common.model.dto.open.OpenBankRateDto;

// The interest module's data: the accounts set up for interest, their rates, the day-by-day ledger and the income entries the nightly job writes.
// Every write takes the actor (owner for a set-up, cron for the nightly job) and runs in one transaction.
public interface IfWealthInterestDao {

	// The user's active linked accounts for the accrual; accountId null = all of them.
	List<WealthInterestLinkEntity> findLinks(String userId, String accountId);

	// The Interest screen's rows for the user (month = YYYY-MM).
	List<WealthInterestLinkEntity> findOverview(String userId, String month);

	// Savings, current and deposit accounts of the user with no interest set up.
	List<WealthAccountEntity> findUnlinked(String userId);

	List<WealthInterestRateEntity> findRates(String productId, String productKey);

	// The product's open rate period (no end date), or null.
	WealthInterestRateEntity findOpenRate(String productKey);

	// The account's link with its product (productId, partitionKey, productKey, productOwner), or null when the account has none. A product of the user's own wins over a shared one.
	WealthInterestLinkEntity findLinkOf(String accountId);

	List<WealthAccountBalanceEntity> findBalancesSince(String accountId, Timestamp since);

	List<WealthInterestLedgerEntity> findLedger(String userId, String accountKey, String productKey, String partitionKey);

	// The ledger's interest of one account and product from a day through a day (both YYYY-MM-DD).
	BigDecimal sumLedger(String userId, String accountId, String productKey, String fromDay, String toDay);

	// The latest interest statement of the product that starts in the month, or null.
	WealthInterestMonthEntity findMonthStatement(String userId, String productKey, String month);

	// The ledger's interest of the month, after afterDay when given (null = the whole month).
	WealthInterestMonthEntity sumLedgerMonth(String userId, String accountKey, String productKey, String month, String afterDay);

	// The latest 200 interest income entries (duplicates left out).
	List<WealthInterestHistoryEntity> findHistory(String userId);

	// The ledger summed per day and account from a day (YYYY-MM-DD) on, oldest first: the data of the Interest by day chart and list.
	List<WealthInterestDayEntity> findDays(String userId, String fromDay);

	// The net move of the account's other transactions per day from a day (YYYY-MM-DD) on, oldest first (WealthInterestDayEntity.accountId is empty).
	List<WealthInterestDayEntity> findDayMoves(String userId, String accountId, String fromDay);

	// The same moves one row per transaction, with createdAt (UTC ISO) set; WealthInterestDayEntity.accountId is empty.
	List<WealthInterestDayEntity> findDayTxns(String userId, String accountId, String fromDay);

	List<String> findUserIdsWithLinks();

	// True when the account is the user's own active savings or current account (a deposit's payout can go there).
	boolean isPayoutAccount(String userId, String accountId);

	// Appends the rows; a row that already exists (same key and revision) is skipped. Returns how many were written.
	int insertLedger(String actor, String userId, List<WealthInterestLedgerEntity> rows);

	// Writes the income entries (accountId, amount, occurredOn, description, externalRef of each). mode: once (a repeat changes nothing), amount (a repeat updates the amount)
	// or month (a repeat updates amount, day and text). Returns how many were written or changed.
	int saveEntries(String actor, String userId, List<WealthInterestHistoryEntity> entries, String mode);

	// Switches a product's daily entries between one-per-month and one-per-day: the way not in use is marked as duplicates for the given months (YYYY-MM).
	void settleRecordMode(String actor, String userId, String productKey, String accountKey, List<String> months, boolean day);

	// A new own product with its first rate and its link, and the deposit terms when the setup carries them, all or nothing. Returns false when the product key is taken by someone else.
	boolean createSource(WealthInterestSetupEntity setup);

	// A change to an existing link: how it is paid, the product's frequency when it is the user's own, a new rate period (closing the open one), and the deposit terms.
	void updateSource(WealthInterestSetupEntity setup);

	// A new rate period of the user's own product, closing the open one (setup.openRateId) the day before; the link is left as it is. All or nothing.
	void changeRate(WealthInterestSetupEntity setup);

	// ---- the savings rate each bank publishes (wealth_bank_rates) ----

	// Every open period, a bank's slabs from the lowest balance up.
	List<WealthBankRateEntity> findOpenBankRates();

	// A rate read from a bank's page (bankName, annualRate, creditFrequency, effectiveFrom, sourceUrl, evidence), one slab for every balance. The open period (openId, null when the bank
	// has none) ends the day before. All or nothing.
	void saveBankRate(String openId, WealthBankRateEntity rate);

	// The page was read again and says the same: the time it was checked moves on.
	void touchBankRate(String id);

	// A bank kept only for the public rates page: its page and the exact words that page must still say.
	record RatePage(String bank, String url, List<String> words) {
	}

	// The published rates for the public page. Never one a person typed in.
	List<OpenBankRateDto> findOpenPageRates();

	List<RatePage> findPublicRatePages();

	// The page was read: true = it still says the words (shown, checked now), false = it does not (hidden from the public page until it does again).
	void markPublicRate(String bank, boolean stated);

	// Every active savings account of every user, with its latest balance and its interest set-up when it has one.
	List<WealthInterestRateAccountEntity> findSavingsForRates();
}
