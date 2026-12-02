package com.wealth.bss.daoimplement;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.wealth.bss.common.model.dao.IfWealthRewardDao;
import com.wealth.bss.query.QueryConstants;
import com.wealth.common.model.dto.reward.RewardItemDto;
import com.wealth.common.model.dto.reward.RewardLineDto;

@Repository
public class WealthRewardDaoImple extends WealthBaseDaoImple implements IfWealthRewardDao {

	public WealthRewardDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	private List<RewardLineDto> lines(String sql, String userId) {
		return jdbcTemplate.query(sql, new BeanPropertyRowMapper<>(RewardLineDto.class), userId);
	}

	private List<RewardItemDto> items(String sql, String userId) {
		return jdbcTemplate.query(sql, new BeanPropertyRowMapper<>(RewardItemDto.class), userId);
	}

	@Override
	public List<RewardLineDto> findCreditByAccount(String userId) {
		return lines(QueryConstants.FIND_REWARD_CREDIT_BY_ACCOUNT, userId);
	}

	@Override
	public List<RewardLineDto> findCreditByMonth(String userId) {
		return lines(QueryConstants.FIND_REWARD_CREDIT_BY_MONTH, userId);
	}

	@Override
	public List<RewardItemDto> findCredits(String userId) {
		return items(QueryConstants.FIND_REWARD_CREDITS, userId);
	}

	@Override
	public List<RewardLineDto> findExpectedByAccount(String userId) {
		return lines(QueryConstants.FIND_REWARD_EXPECTED_BY_ACCOUNT, userId);
	}

	@Override
	public List<RewardLineDto> findExpectedByMonth(String userId) {
		return lines(QueryConstants.FIND_REWARD_EXPECTED_BY_MONTH, userId);
	}

	@Override
	public BigDecimal findExpectedPoints(String userId) {
		BigDecimal units = jdbcTemplate.queryForObject(QueryConstants.FIND_REWARD_EXPECTED_POINTS, BigDecimal.class, userId);
		return units == null ? BigDecimal.ZERO : units;
	}

	@Override
	public List<RewardItemDto> findExpectedItems(String userId) {
		return items(QueryConstants.FIND_REWARD_EXPECTED_ITEMS, userId);
	}
}
