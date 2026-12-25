package com.wealth.bss.common.model.dao;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;

import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthDailyCloseEntity;
import com.wealth.bss.common.model.entity.WealthInstrumentEntity;
import com.wealth.bss.common.model.entity.WealthPriceHistoryRowEntity;
import com.wealth.bss.common.model.entity.WealthPriceHistorySummaryEntity;
import com.wealth.bss.common.model.entity.WealthAccountBalanceEntity;
import com.wealth.bss.common.model.entity.WealthHoldingDetailEntity;
import com.wealth.bss.common.model.entity.WealthBrokerTradeEntity;
import com.wealth.bss.common.model.entity.WealthHoldingEntity;

public interface IfWealthInvestmentDao {

	// userId is the caller. Every active holding of that user with its account, instrument and latest price, largest value first.
	List<WealthHoldingDetailEntity> findHoldingDetailsByUser(PaginationDto paginationDto);

	// userId is the caller. One row per account that has priced active holdings: accountId, balance (the market value in rupees) and asOf (the newest price used).
	List<WealthAccountBalanceEntity> findHoldingValuesByUser(PaginationDto paginationDto);

	// actor is "owner" (a person pressed Fetch) or "cron" (the daily run). One transaction for the account (accountId): each share is added to wealth_instruments if new (an existing one is left as it is), its holding is set active
	// with the quantity, invested value and time, and its price is added to wealth_instrument_prices under priceSource. Holdings of the account that are not in the
	// list and are not closed are closed with quantity 0. Returns {saved, closed}.
	// userId is the caller. The latest rupee balance of each of that user's active accounts valued by holdings (the broker cash): accountId, balance, asOf.
	List<WealthAccountBalanceEntity> findHoldingAccountCashByUser(PaginationDto paginationDto);

	// One holding added or corrected by hand, in one transaction: the instrument is added if new, the holding is set active with the quantity, invested value and time, and the
	// price (when more than 0) is added under priceSource. actor is "owner". Returns the instrument id.
	String saveHolding(String actor, String accountId, String priceSource, WealthHoldingEntity holding);

	// Soft close: the active holding of the account and instrument becomes closed with quantity 0 (the row stays). actor is "owner". Returns the rows changed (0 when none was active).
	int closeHolding(String actor, String accountId, String instrumentId);

	// The price source of the instrument (for example manual), or null when there is no such instrument.
	String findInstrumentPriceSource(String instrumentId);

	int[] saveBrokerHoldings(String actor, String accountId, String priceSource, List<WealthHoldingEntity> holdings);

	// Saves trades a broker reported; a trade already saved (same user, broker and trade id) is only updated when its quantity or price changed. Returns how many rows changed.
	int saveBrokerTrades(String actor, String userId, String broker, List<WealthBrokerTradeEntity> trades);

	// The id of the instrument with this asset class and symbol, or null when there is none.
	String findInstrumentId(String assetClass, String symbol);

	// The ISIN stored for that instrument, or null when there is none.
	String findInstrumentIsin(String assetClass, String symbol);

	// Every mutual fund that anyone holds and that has an ISIN: id and isin only.
	List<WealthInstrumentEntity> findHeldFunds();

	// The ids of the users who hold a mutual fund.
	List<String> findFundHolders();

	// Adds prices of one instrument under one source (asOf and prices are the same length, price above 0). A price already stored for the same time and source is left as it is.
	// Returns how many were newly stored.
	int saveInstrumentPrices(String actor, String instrumentId, String source, List<Timestamp> asOf, List<BigDecimal> prices);

	// The full history of one instrument under one source again, after the source re-priced it (a split or bonus): a stored day gets the new price, a stored day that is not in the new history is set
	// aside as rejected. Returns how many rows were written.
	int replaceInstrumentPrices(String actor, String instrumentId, String source, List<Timestamp> asOf, List<BigDecimal> prices);

	// The same, with the USD (or other foreign currency) to INR rate of the same day stored alongside each price (asOf, prices and fxToInr are the same length), for an
	// instrument whose own currency is not INR, so net worth can convert it. fxToInr is null for a currency that needs none.
	int saveInstrumentPricesWithFx(String actor, String instrumentId, String source, List<Timestamp> asOf, List<BigDecimal> prices, List<BigDecimal> fxToInr);

	// Every Indian share that is an active holding of anyone, with the daily closes stored under source (days, firstAsOf, lastAsOf) and the other prices stored (otherRows, otherLastAsOf), by symbol.
	List<WealthPriceHistoryRowEntity> findPriceHistoryAll(String source);

	// The same, only for the stocks that are an active holding of this user.
	List<WealthPriceHistoryRowEntity> findPriceHistoryByUser(String userId, String source);

	// The stocks the price history is fetched for: every Indian share that is an active holding of anyone (id, symbol and exchange filled in), by symbol.
	List<WealthInstrumentEntity> findHeldInstruments();

	// Every US share, US ETF or precious metal that is an active holding of anyone (id, symbol, name, assetClass and currency filled in), by symbol: what the
	// manual-asset price job prices from Yahoo, since none of these come from a broker.
	List<WealthInstrumentEntity> findManualPriceInstruments();

	// Every daily close stored under source for one instrument, oldest first (asOf and price).
	List<WealthDailyCloseEntity> findDailyCloses(String instrumentId, String source);

	// The five newest prices stored for one instrument under any source (asOf, price, source, fetchedAt), newest first; a rejected price is left out.
	List<WealthDailyCloseEntity> findLatestPrices(String instrumentId);

	// The daily closes stored under source for one instrument: days (how many), firstAsOf and lastAsOf (null when none).
	WealthPriceHistorySummaryEntity findPriceHistoryByInstrument(String instrumentId, String source);

}
