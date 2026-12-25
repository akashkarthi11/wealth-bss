package com.wealth.bss.daoimplement;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthDiscoveryDao;
import com.wealth.bss.common.model.entity.WealthDiscoveryIdeaEntity;
import com.wealth.bss.common.model.entity.WealthDiscoveryProgressEntity;
import com.wealth.bss.common.model.entity.WealthDiscoveryStockEntity;
import com.wealth.bss.query.DiscoveryQueryConstants;

@Repository
public class WealthDiscoveryDaoImple extends WealthBaseDaoImple implements IfWealthDiscoveryDao {

	public WealthDiscoveryDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	@Transactional
	public int saveUniverse(List<WealthDiscoveryStockEntity> stocks) {
		if (stocks == null || stocks.isEmpty()) {
			return 0;
		}
		List<Object[]> rows = new ArrayList<>();
		List<String> symbols = new ArrayList<>();
		for (WealthDiscoveryStockEntity stock : stocks) {
			rows.add(new Object[] { stock.getSymbol(), stock.getName(), stock.getIndustry(), stock.getIsin(), stock.getClosePrice(), stock.getHigh52w(), stock.getLow52w(), stock.getScore() });
			symbols.add(stock.getSymbol());
		}
		jdbcTemplate.batchUpdate(DiscoveryQueryConstants.UPSERT_UNIVERSE, rows);
		jdbcTemplate.update(DiscoveryQueryConstants.MARK_LEFT_INDEX, String.join(",", symbols));
		return rows.size();
	}

	@Override
	public List<WealthDiscoveryStockEntity> findIndexUniverse() {
		return jdbcTemplate.query(DiscoveryQueryConstants.FIND_INDEX_UNIVERSE, new BeanPropertyRowMapper<>(WealthDiscoveryStockEntity.class));
	}

	@Override
	public List<WealthDiscoveryStockEntity> findHeldShares() {
		return jdbcTemplate.query(DiscoveryQueryConstants.FIND_HELD_SHARES, new BeanPropertyRowMapper<>(WealthDiscoveryStockEntity.class));
	}

	@Override
	public Timestamp findLastScreenedAt() {
		return jdbcTemplate.queryForObject(DiscoveryQueryConstants.FIND_LAST_SCREENED_AT, Timestamp.class);
	}

	@Override
	public List<WealthDiscoveryStockEntity> findInProgress() {
		return jdbcTemplate.query(DiscoveryQueryConstants.FIND_IN_PROGRESS, new BeanPropertyRowMapper<>(WealthDiscoveryStockEntity.class));
	}

	@Override
	public WealthDiscoveryStockEntity findNext(int recheckDays, int incompleteHours, int undecidedDays, int stoppedDays) {
		List<WealthDiscoveryStockEntity> rows = jdbcTemplate.query(DiscoveryQueryConstants.FIND_NEXT, new BeanPropertyRowMapper<>(WealthDiscoveryStockEntity.class), incompleteHours, undecidedDays, stoppedDays,
				recheckDays);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	public Timestamp findNextDueAt(int recheckDays, int incompleteHours, int undecidedDays, int stoppedDays) {
		return jdbcTemplate.queryForObject(DiscoveryQueryConstants.FIND_NEXT_DUE_AT, Timestamp.class, incompleteHours, undecidedDays, stoppedDays, recheckDays);
	}

	@Override
	public boolean markPreparing(String symbol) {
		return jdbcTemplate.update(DiscoveryQueryConstants.MARK_PREPARING, symbol) > 0;
	}

	@Override
	public void markDebating(String symbol, String runId) {
		jdbcTemplate.update(DiscoveryQueryConstants.MARK_DEBATING, runId, symbol);
	}

	@Override
	public void markExamined(String symbol, String result) {
		jdbcTemplate.update(DiscoveryQueryConstants.MARK_EXAMINED, result, symbol);
	}

	@Override
	public void release(String symbol) {
		jdbcTemplate.update(DiscoveryQueryConstants.RELEASE, symbol);
	}

	@Override
	public String ensureInstrument(String symbol, String name, String isin) {
		return jdbcTemplate.queryForObject(DiscoveryQueryConstants.ENSURE_INSTRUMENT, String.class, symbol, name, isin);
	}

	@Override
	public WealthDiscoveryStockEntity findRunResult(String runId) {
		try {
			return jdbcTemplate.queryForObject(DiscoveryQueryConstants.FIND_RUN_RESULT, new BeanPropertyRowMapper<>(WealthDiscoveryStockEntity.class), runId);
		} catch (EmptyResultDataAccessException e) {
			return null;
		}
	}

	@Override
	public BigDecimal findLatestPrice(String symbol) {
		List<BigDecimal> prices = jdbcTemplate.queryForList(DiscoveryQueryConstants.FIND_LATEST_PRICE, BigDecimal.class, symbol);
		return prices.isEmpty() ? null : prices.get(0);
	}

	@Override
	public boolean saveIdea(WealthDiscoveryIdeaEntity idea, int daysListed) {
		return jdbcTemplate.update(DiscoveryQueryConstants.INSERT_IDEA, idea.getSymbol(), idea.getName(), idea.getRunId(), idea.getConfidence(), idea.getBuyPrice(), idea.getAllocationPct(),
				idea.getReason(), idea.getRisk(), daysListed) > 0;
	}

	@Override
	public int expireIdeas() {
		return jdbcTemplate.update(DiscoveryQueryConstants.EXPIRE_IDEAS);
	}

	@Override
	public int countOpenIdeas() {
		Integer count = jdbcTemplate.queryForObject(DiscoveryQueryConstants.COUNT_OPEN_IDEAS, Integer.class);
		return count == null ? 0 : count;
	}

	@Override
	public List<WealthDiscoveryIdeaEntity> findOpenIdeas() {
		return jdbcTemplate.query(DiscoveryQueryConstants.FIND_OPEN_IDEAS, new BeanPropertyRowMapper<>(WealthDiscoveryIdeaEntity.class));
	}

	@Override
	public WealthDiscoveryProgressEntity findProgress(Timestamp dayStart) {
		return jdbcTemplate.queryForObject(DiscoveryQueryConstants.FIND_PROGRESS, new BeanPropertyRowMapper<>(WealthDiscoveryProgressEntity.class), dayStart);
	}

	@Override
	public int countDebatedSince(Timestamp since) {
		Integer count = jdbcTemplate.queryForObject(DiscoveryQueryConstants.COUNT_DEBATED_SINCE, Integer.class, since);
		return count == null ? 0 : count;
	}

	@Override
	public int countOtherActiveRuns(int minutes) {
		Integer count = jdbcTemplate.queryForObject(DiscoveryQueryConstants.COUNT_OTHER_ACTIVE_RUNS, Integer.class, minutes);
		return count == null ? 0 : count;
	}

	@Override
	public BigDecimal findPortfolioValue(String userId) {
		BigDecimal value = jdbcTemplate.queryForObject(DiscoveryQueryConstants.FIND_PORTFOLIO_VALUE, BigDecimal.class, userId);
		return value == null ? BigDecimal.ZERO : value;
	}
}
