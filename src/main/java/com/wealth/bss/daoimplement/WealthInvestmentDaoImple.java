package com.wealth.bss.daoimplement;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthInvestmentDao;
import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthAccountBalanceEntity;
import com.wealth.bss.common.model.entity.WealthHoldingDetailEntity;
import com.wealth.bss.common.model.entity.WealthBrokerTradeEntity;
import com.wealth.bss.common.model.entity.WealthHoldingEntity;
import com.wealth.bss.common.model.entity.WealthDailyCloseEntity;
import com.wealth.bss.common.model.entity.WealthInstrumentEntity;
import com.wealth.bss.common.model.entity.WealthPriceHistoryRowEntity;
import com.wealth.bss.common.model.entity.WealthPriceHistorySummaryEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.InvestmentQueryConstants;
import com.wealth.bss.query.QueryConstants;
import com.wealth.common.logger.KarthiLogger;

@Repository
public class WealthInvestmentDaoImple extends WealthBaseDaoImple implements IfWealthInvestmentDao {

	private static final KarthiLogger LOGGER = new KarthiLogger(WealthInvestmentDaoImple.class);

	public WealthInvestmentDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<WealthHoldingDetailEntity> findHoldingDetailsByUser(PaginationDto paginationDto) {
		String methodName = "findHoldingDetailsByUser";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		List<WealthHoldingDetailEntity> rows = jdbcTemplate.query(QueryConstants.FIND_HOLDING_DETAILS_BY_USER, new BeanPropertyRowMapper<>(WealthHoldingDetailEntity.class),
				paginationDto.getUserId());
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rows=" + rows.size());
		return rows;
	}

	@Override
	public List<WealthAccountBalanceEntity> findHoldingValuesByUser(PaginationDto paginationDto) {
		String methodName = "findHoldingValuesByUser";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		List<WealthAccountBalanceEntity> rows = jdbcTemplate.query(QueryConstants.FIND_HOLDING_VALUES_BY_USER, new BeanPropertyRowMapper<>(WealthAccountBalanceEntity.class),
				paginationDto.getUserId());
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rows=" + rows.size());
		return rows;
	}

	@Override
	public List<WealthAccountBalanceEntity> findHoldingAccountCashByUser(PaginationDto paginationDto) {
		String methodName = "findHoldingAccountCashByUser";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		List<WealthAccountBalanceEntity> rows = jdbcTemplate.query(QueryConstants.FIND_HOLDING_ACCOUNT_CASH_BY_USER, new BeanPropertyRowMapper<>(WealthAccountBalanceEntity.class),
				paginationDto.getUserId());
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rows=" + rows.size());
		return rows;
	}

	@Override
	@Transactional
	public String saveHolding(String actor, String accountId, String priceSource, WealthHoldingEntity holding) {
		String methodName = "saveHolding";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		WealthHoldingEntity who = new WealthHoldingEntity();
		who.setActor(actor);
		setActor(who);
		String instrumentId = saveOne(accountId, priceSource, holding);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return instrumentId;
	}

	// The instrument, the holding and its price: the same three statements for a fetched holding and one entered by hand.
	private String saveOne(String accountId, String priceSource, WealthHoldingEntity holding) {
		WealthInstrumentEntity share = holding.getInstrument();
		String instrumentId = jdbcTemplate.queryForObject(QueryConstants.UPSERT_INSTRUMENT, String.class, share.getAssetClass(), share.getSymbol(), share.getName(),
				share.getCurrency(), share.getUnit(), share.getPriceSource(), share.getPriceSourceSymbol(), share.getIsin(), share.getExchange());
		jdbcTemplate.update(QueryConstants.UPSERT_HOLDING, accountId, instrumentId, holding.getQuantity(), holding.getInvestedValue(), holding.getAsOf(), holding.getProduct(), holding.getT1Quantity(),
				holding.getCollateralQuantity(), holding.getHaircut(), holding.getBrokerClose(), holding.getBrokerPnl(), holding.getBrokerPnlPercent());
		if (holding.getLastPrice() != null && holding.getLastPrice().signum() > 0) {
			jdbcTemplate.update(QueryConstants.INSERT_INSTRUMENT_PRICE, instrumentId, holding.getAsOf(), priceSource, holding.getLastPrice());
		}
		return instrumentId;
	}

	@Override
	@Transactional
	public int closeHolding(String actor, String accountId, String instrumentId) {
		String methodName = "closeHolding";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		setActor(actor);
		int closed = jdbcTemplate.update(InvestmentQueryConstants.CLOSE_HOLDING, accountId, instrumentId);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | closed=" + closed);
		return closed;
	}

	@Override
	public String findInstrumentPriceSource(String instrumentId) {
		List<String> sources = jdbcTemplate.queryForList(InvestmentQueryConstants.FIND_INSTRUMENT_PRICE_SOURCE, String.class, instrumentId);
		return sources.isEmpty() ? null : sources.get(0);
	}

	@Override
	@Transactional
	public int[] saveBrokerHoldings(String actor, String accountId, String priceSource, List<WealthHoldingEntity> holdings) {
		String methodName = "saveBrokerHoldings";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		WealthHoldingEntity who = new WealthHoldingEntity();
		who.setActor(actor);
		setActor(who);
		List<String> kept = new ArrayList<>();
		for (WealthHoldingEntity holding : holdings) {
			kept.add(saveOne(accountId, priceSource, holding));
		}
		int closed = jdbcTemplate.update(QueryConstants.CLOSE_MISSING_HOLDINGS, accountId, String.join(",", kept));
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | saved=" + kept.size() + " closed=" + closed);
		return new int[] { kept.size(), closed };
	}

	@Override
	@Transactional
	public int saveBrokerTrades(String actor, String userId, String broker, List<WealthBrokerTradeEntity> trades) {
		setActor(actor);
		int added = 0;
		for (WealthBrokerTradeEntity t : trades) {
			added += jdbcTemplate.update(QueryConstants.INSERT_BROKER_TRADE, userId, broker, t.getTradeId(), t.getSymbol(), t.getIsin(), t.getExchange(), t.getSide(), t.getQuantity(), t.getPrice(),
					java.sql.Date.valueOf(t.getTradeDate()));
		}
		return added;
	}

	@Override
	public String findInstrumentId(String assetClass, String symbol) {
		List<String> ids = jdbcTemplate.queryForList(QueryConstants.FIND_INSTRUMENT_ID, String.class, assetClass, symbol);
		return ids.isEmpty() ? null : ids.get(0);
	}

	@Override
	public String findInstrumentIsin(String assetClass, String symbol) {
		List<String> isins = jdbcTemplate.queryForList(QueryConstants.FIND_INSTRUMENT_ISIN, String.class, assetClass, symbol);
		return isins.isEmpty() ? null : isins.get(0).trim();
	}

	@Override
	public List<WealthInstrumentEntity> findHeldFunds() {
		return jdbcTemplate.query(QueryConstants.FIND_HELD_FUNDS, new BeanPropertyRowMapper<>(WealthInstrumentEntity.class));
	}

	@Override
	public List<String> findFundHolders() {
		return jdbcTemplate.queryForList(QueryConstants.FIND_FUND_HOLDERS, String.class);
	}

	@Override
	@Transactional
	public int saveInstrumentPrices(String actor, String instrumentId, String source, List<Timestamp> asOf, List<BigDecimal> prices) {
		return writeInstrumentPrices(actor, instrumentId, source, asOf, prices, QueryConstants.INSERT_INSTRUMENT_PRICES_TAIL);
	}

	@Override
	@Transactional
	public int replaceInstrumentPrices(String actor, String instrumentId, String source, List<Timestamp> asOf, List<BigDecimal> prices) {
		int written = writeInstrumentPrices(actor, instrumentId, source, asOf, prices, QueryConstants.REPLACE_INSTRUMENT_PRICES_TAIL);
		String days = "{" + String.join(",", asOf.stream().map(day -> "\"" + day.toInstant() + "\"").toList()) + "}";
		return written + jdbcTemplate.update(QueryConstants.REJECT_OTHER_INSTRUMENT_PRICES, WealthServiceConstants.PRICE_REPRICED_REASON, instrumentId, source, days);
	}

	private int writeInstrumentPrices(String actor, String instrumentId, String source, List<Timestamp> asOf, List<BigDecimal> prices, String tail) {
		String methodName = "saveInstrumentPrices";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		WealthHoldingEntity who = new WealthHoldingEntity();
		who.setActor(actor);
		setActor(who);
		int stored = 0;
		for (int from = 0; from < asOf.size(); from += WealthServiceConstants.PRICE_INSERT_CHUNK) {
			int to = Math.min(asOf.size(), from + WealthServiceConstants.PRICE_INSERT_CHUNK);
			List<String> rows = new ArrayList<>();
			List<Object> args = new ArrayList<>();
			for (int i = from; i < to; i++) {
				rows.add(QueryConstants.INSERT_INSTRUMENT_PRICES_ROW);
				args.add(instrumentId);
				args.add(asOf.get(i));
				args.add(source);
				args.add(prices.get(i));
			}
			stored += jdbcTemplate.update(QueryConstants.INSERT_INSTRUMENT_PRICES_HEAD + String.join(", ", rows) + tail, args.toArray());
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | stored=" + stored);
		return stored;
	}

	@Override
	@Transactional
	public int saveInstrumentPricesWithFx(String actor, String instrumentId, String source, List<Timestamp> asOf, List<BigDecimal> prices, List<BigDecimal> fxToInr) {
		String methodName = "saveInstrumentPricesWithFx";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		WealthHoldingEntity who = new WealthHoldingEntity();
		who.setActor(actor);
		setActor(who);
		int stored = 0;
		for (int from = 0; from < asOf.size(); from += WealthServiceConstants.PRICE_INSERT_CHUNK) {
			int to = Math.min(asOf.size(), from + WealthServiceConstants.PRICE_INSERT_CHUNK);
			List<String> rows = new ArrayList<>();
			List<Object> args = new ArrayList<>();
			for (int i = from; i < to; i++) {
				rows.add(QueryConstants.INSERT_INSTRUMENT_PRICES_FX_ROW);
				args.add(instrumentId);
				args.add(asOf.get(i));
				args.add(source);
				args.add(prices.get(i));
				args.add(fxToInr.get(i));
			}
			stored += jdbcTemplate.update(QueryConstants.INSERT_INSTRUMENT_PRICES_FX_HEAD + String.join(", ", rows) + QueryConstants.INSERT_INSTRUMENT_PRICES_FX_TAIL, args.toArray());
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | stored=" + stored);
		return stored;
	}

	@Override
	public List<WealthPriceHistoryRowEntity> findPriceHistoryAll(String source) {
		return jdbcTemplate.query(QueryConstants.FIND_PRICE_HISTORY_HEAD + QueryConstants.FIND_PRICE_HISTORY_HELD_BY_ANYONE + QueryConstants.FIND_PRICE_HISTORY_TAIL,
				new BeanPropertyRowMapper<>(WealthPriceHistoryRowEntity.class), source, source, source, source, source);
	}

	@Override
	public List<WealthPriceHistoryRowEntity> findPriceHistoryByUser(String userId, String source) {
		return jdbcTemplate.query(QueryConstants.FIND_PRICE_HISTORY_HEAD + QueryConstants.FIND_PRICE_HISTORY_HELD_BY_USER + QueryConstants.FIND_PRICE_HISTORY_TAIL,
				new BeanPropertyRowMapper<>(WealthPriceHistoryRowEntity.class), source, source, source, source, source, userId);
	}

	@Override
	public List<WealthInstrumentEntity> findHeldInstruments() {
		return jdbcTemplate.query(QueryConstants.FIND_HELD_INSTRUMENTS, new BeanPropertyRowMapper<>(WealthInstrumentEntity.class));
	}

	@Override
	public List<WealthInstrumentEntity> findManualPriceInstruments() {
		return jdbcTemplate.query(QueryConstants.FIND_MANUAL_PRICE_INSTRUMENTS, new BeanPropertyRowMapper<>(WealthInstrumentEntity.class));
	}

	@Override
	public List<WealthDailyCloseEntity> findLatestPrices(String instrumentId) {
		return jdbcTemplate.query(QueryConstants.FIND_LATEST_PRICES, new BeanPropertyRowMapper<>(WealthDailyCloseEntity.class), instrumentId);
	}

	@Override
	public List<WealthDailyCloseEntity> findDailyCloses(String instrumentId, String source) {
		return jdbcTemplate.query(QueryConstants.FIND_DAILY_CLOSES, new BeanPropertyRowMapper<>(WealthDailyCloseEntity.class), instrumentId, source);
	}

	@Override
	public WealthPriceHistorySummaryEntity findPriceHistoryByInstrument(String instrumentId, String source) {
		return jdbcTemplate.queryForObject(QueryConstants.FIND_PRICE_HISTORY_BY_INSTRUMENT, new BeanPropertyRowMapper<>(WealthPriceHistorySummaryEntity.class), instrumentId, source);
	}

}
