package com.wealth.bss.daoimplement;

import java.util.List;

import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.wealth.bss.common.model.dao.IfWealthAdvisorDao;
import com.wealth.bss.common.model.entity.WealthAdvisorMessageEntity;
import com.wealth.bss.common.model.entity.WealthAdvisorStockEntity;
import com.wealth.bss.query.QueryConstants;

@Repository
public class WealthAdvisorDaoImple extends WealthBaseDaoImple implements IfWealthAdvisorDao {

	public WealthAdvisorDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<WealthAdvisorStockEntity> findStocks() {
		return jdbcTemplate.query(QueryConstants.FIND_ADVISOR_STOCKS, new BeanPropertyRowMapper<>(WealthAdvisorStockEntity.class));
	}

	@Override
	public WealthAdvisorStockEntity findRun(String runId) {
		try {
			return jdbcTemplate.queryForObject(QueryConstants.FIND_ADVISOR_RUN, new BeanPropertyRowMapper<>(WealthAdvisorStockEntity.class), runId);
		} catch (EmptyResultDataAccessException e) {
			return null;
		}
	}

	@Override
	public List<WealthAdvisorMessageEntity> findMessages(String runId) {
		return jdbcTemplate.query(QueryConstants.FIND_ADVISOR_MESSAGES, new BeanPropertyRowMapper<>(WealthAdvisorMessageEntity.class), runId);
	}

	@Override
	public WealthAdvisorStockEntity findLatestRun(String symbol) {
		try {
			return jdbcTemplate.queryForObject(QueryConstants.FIND_ADVISOR_LATEST_RUN, new BeanPropertyRowMapper<>(WealthAdvisorStockEntity.class), symbol);
		} catch (EmptyResultDataAccessException e) {
			return null;
		}
	}

	@Override
	public String findHolder(String symbol, String preferredUserId) {
		List<String> holders = jdbcTemplate.queryForList(QueryConstants.FIND_ADVISOR_HOLDER, String.class, symbol, preferredUserId);
		return holders.isEmpty() ? null : holders.get(0);
	}

	@Override
	public List<WealthAdvisorStockEntity> findNewStocks() {
		return jdbcTemplate.query(QueryConstants.FIND_ADVISOR_NEW_STOCKS, new BeanPropertyRowMapper<>(WealthAdvisorStockEntity.class));
	}

	@Override
	public List<WealthAdvisorStockEntity> findStalledRuns(int minutes) {
		return jdbcTemplate.query(QueryConstants.FIND_ADVISOR_STALLED_RUNS, new BeanPropertyRowMapper<>(WealthAdvisorStockEntity.class), minutes);
	}
}
