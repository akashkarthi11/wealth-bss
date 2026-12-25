package com.wealth.bss.daoimplement;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.wealth.bss.common.model.dao.IfWealthRewardDao;
import com.wealth.bss.query.QueryConstants;
import com.wealth.common.model.dto.reward.OfferDto;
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
	public List<Map.Entry<String, String>> findCashbackMatches(String userId, int days) {
		return jdbcTemplate.query(QueryConstants.FIND_CASHBACK_MATCHES, (rs, row) -> Map.entry(rs.getString("USE_ID"), rs.getString("CREDIT_ID")), days, userId);
	}

	@Override
	public boolean linkCashback(String userId, String useId, String creditId) {
		return jdbcTemplate.update(QueryConstants.LINK_CASHBACK, userId, useId, creditId) == 1;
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

	@Override
	public List<OfferDto> findOffers(String userId) {
		return jdbcTemplate.query(QueryConstants.FIND_OFFERS, new BeanPropertyRowMapper<>(OfferDto.class), userId);
	}

	// The columns an offer writes, in the order of the placeholders of INSERT_OFFER and UPDATE_OFFER.
	private static Object[] columns(OfferDto o) {
		return new Object[] { o.getTitle(), o.getMerchants(), o.getPaymentMode(), o.getWeekdays(), o.getBenefitType(), o.getBenefitValue(), o.getBlockAmount(), o.getMaxBenefit(), o.getMinSpend(),
				o.getMaxSpend(), o.getRewardUnit(), o.getFrequency(), o.getMaxUses(), o.getPeriod(), o.getCycleDay(), o.getPeriodMaxUses(), o.getPeriodMaxBenefit(), o.getValidFrom(), o.getValidTo(),
				o.isActive(), o.getVerifyStatus(), o.getApplyMode(), o.getExclusiveGroup(), o.getNotes() };
	}

	@Override
	public boolean insertOffer(String userId, OfferDto offer) {
		Object[] columns = columns(offer);
		Object[] args = new Object[columns.length + 3];
		args[0] = userId;
		System.arraycopy(columns, 0, args, 1, columns.length);
		args[columns.length + 1] = offer.getAccountId();
		args[columns.length + 2] = userId;
		return jdbcTemplate.update(QueryConstants.INSERT_OFFER, args) == 1;
	}

	@Override
	public boolean updateOffer(String userId, OfferDto offer) {
		Object[] columns = columns(offer);
		Object[] args = new Object[columns.length + 4];
		System.arraycopy(columns, 0, args, 0, columns.length);
		args[columns.length] = offer.getId();
		args[columns.length + 1] = userId;
		args[columns.length + 2] = offer.getAccountId();
		args[columns.length + 3] = userId;
		return jdbcTemplate.update(QueryConstants.UPDATE_OFFER, args) == 1;
	}

	@Override
	public boolean deleteOffer(String userId, String offerId) {
		return jdbcTemplate.update(QueryConstants.DELETE_OFFER, offerId, userId) == 1;
	}
}
