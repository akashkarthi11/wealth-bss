package com.wealth.bss.daoimplement;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthStockListDao;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.QueryConstants;
import com.wealth.common.model.dto.invest.StockDto;

@Repository
public class WealthStockListDaoImple extends WealthBaseDaoImple implements IfWealthStockListDao {

	public WealthStockListDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	@Transactional
	public int replaceAll(List<StockDto> stocks, Timestamp refreshedAt) {
		setActor(WealthServiceConstants.ACTOR_CRON);
		for (int from = 0; from < stocks.size(); from += WealthServiceConstants.STOCK_BATCH) {
			List<StockDto> chunk = stocks.subList(from, Math.min(stocks.size(), from + WealthServiceConstants.STOCK_BATCH));
			List<Object[]> rows = new ArrayList<>();
			for (StockDto s : chunk) {
				rows.add(new Object[] { s.getExchange(), s.getToken(), s.getSymbol(), s.getName(), s.getLotSize(), s.getTickSize(), refreshedAt });
			}
			jdbcTemplate.batchUpdate(QueryConstants.UPSERT_STOCK, rows);
		}
		jdbcTemplate.update(QueryConstants.DELETE_STOCKS_OLDER, refreshedAt);
		return stocks.size();
	}

	@Override
	public List<StockDto> search(String exchange, String prefix, String wordPrefix, String exact, int limit) {
		return jdbcTemplate.query(QueryConstants.FIND_STOCKS, new BeanPropertyRowMapper<>(StockDto.class), exchange, exchange, prefix, prefix, wordPrefix, exact, prefix, limit);
	}

	@Override
	public long count() {
		Long total = jdbcTemplate.queryForObject(QueryConstants.COUNT_STOCKS, Long.class);
		return total == null ? 0L : total;
	}

	@Override
	public Timestamp latestRefresh() {
		return jdbcTemplate.queryForObject(QueryConstants.FIND_STOCKS_REFRESHED, Timestamp.class);
	}
}
