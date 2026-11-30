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
	public List<WealthAdvisorStockEntity> findStocks(String userId) {
		return jdbcTemplate.query(QueryConstants.FIND_ADVISOR_STOCKS, new BeanPropertyRowMapper<>(WealthAdvisorStockEntity.class), userId, userId);
	}

	@Override
	public WealthAdvisorStockEntity findRun(String runId, String userId) {
		try {
			return jdbcTemplate.queryForObject(QueryConstants.FIND_ADVISOR_RUN, new BeanPropertyRowMapper<>(WealthAdvisorStockEntity.class), runId, userId);
		} catch (EmptyResultDataAccessException e) {
			return null;
		}
	}

	@Override
	public List<WealthAdvisorMessageEntity> findMessages(String runId) {
		return jdbcTemplate.query(QueryConstants.FIND_ADVISOR_MESSAGES, new BeanPropertyRowMapper<>(WealthAdvisorMessageEntity.class), runId);
	}

	@Override
	public WealthAdvisorStockEntity findLatestRun(String userId, String symbol) {
		try {
			return jdbcTemplate.queryForObject(QueryConstants.FIND_ADVISOR_LATEST_RUN, new BeanPropertyRowMapper<>(WealthAdvisorStockEntity.class), userId, symbol);
		} catch (EmptyResultDataAccessException e) {
			return null;
		}
	}
}
