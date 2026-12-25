package com.wealth.bss.daoimplement;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthBillDao;
import com.wealth.bss.common.model.entity.WealthBillCandidateEntity;
import com.wealth.bss.common.model.entity.WealthBillOccurrenceEntity;
import com.wealth.bss.common.model.entity.WealthSubscriptionEntity;
import com.wealth.bss.common.model.entity.WealthSubscriptionSuggestionEntity;
import com.wealth.bss.query.BillQueryConstants;

@Repository
public class WealthBillDaoImple extends WealthBaseDaoImple implements IfWealthBillDao {

	public WealthBillDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<WealthSubscriptionEntity> findSubscriptions(String userId) {
		return jdbcTemplate.query(BillQueryConstants.FIND_SUBSCRIPTIONS, new BeanPropertyRowMapper<>(WealthSubscriptionEntity.class), userId);
	}

	@Override
	public WealthSubscriptionEntity findSubscription(String userId, String id) {
		List<WealthSubscriptionEntity> rows = jdbcTemplate.query(BillQueryConstants.FIND_SUBSCRIPTION, new BeanPropertyRowMapper<>(WealthSubscriptionEntity.class), userId, id);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	@Transactional
	public String insertSubscription(WealthSubscriptionEntity entity) {
		setActor(entity);
		List<String> ids = jdbcTemplate.queryForList(BillQueryConstants.INSERT_SUBSCRIPTION, String.class, entity.getUserId(), entity.getProviderKey(), entity.getProviderName(), entity.getMandateKey(), entity.getAmount(),
				entity.getAmount(), entity.getFrequency(), entity.getSourceAccountId(), entity.getNextDueDate());
		return ids.isEmpty() ? null : ids.get(0);
	}

	@Override
	@Transactional
	public boolean updateSubscription(WealthSubscriptionEntity entity) {
		setActor(entity);
		return jdbcTemplate.update(BillQueryConstants.UPDATE_SUBSCRIPTION, entity.getProviderName(), entity.getAmount(), entity.getAmount(), entity.getFrequency(), entity.getSourceAccountId(), entity.getNextDueDate(),
				entity.getUserId(), entity.getId()) == 1;
	}

	@Override
	@Transactional
	public boolean setSubscriptionStatus(String userId, String id, String status) {
		setActor(new WealthSubscriptionEntity());
		return jdbcTemplate.update(BillQueryConstants.UPDATE_SUBSCRIPTION_STATUS, status, userId, id) == 1;
	}

	@Override
	@Transactional
	public void advanceSubscription(String userId, String id, String nextDueDate) {
		setActor(new WealthSubscriptionEntity());
		jdbcTemplate.update(BillQueryConstants.ADVANCE_SUBSCRIPTION, nextDueDate, userId, id);
	}

	@Override
	@Transactional
	public String ensureCardObligation(String userId, String accountId, String title) {
		setActor(new WealthSubscriptionEntity());
		String key = "card-due:" + accountId;
		jdbcTemplate.update(BillQueryConstants.ENSURE_CARD_OBLIGATION, userId, key, title, accountId);
		return findObligationId(userId, key);
	}

	@Override
	public String findObligationId(String userId, String key) {
		List<String> ids = jdbcTemplate.queryForList(BillQueryConstants.FIND_OBLIGATION_ID, String.class, userId, key);
		return ids.isEmpty() ? null : ids.get(0);
	}

	@Override
	@Transactional
	public void ensureOccurrence(String userId, String obligationId, String dueDate, BigDecimal expectedAmount) {
		setActor(new WealthSubscriptionEntity());
		jdbcTemplate.update(BillQueryConstants.INSERT_OCCURRENCE, userId, obligationId, dueDate, expectedAmount);
	}

	@Override
	public List<WealthBillOccurrenceEntity> findOpenOccurrences(String userId, String lastDay) {
		return jdbcTemplate.query(BillQueryConstants.FIND_OPEN_OCCURRENCES, new BeanPropertyRowMapper<>(WealthBillOccurrenceEntity.class), userId, lastDay);
	}

	@Override
	public WealthBillOccurrenceEntity findOccurrence(String userId, String id) {
		List<WealthBillOccurrenceEntity> rows = jdbcTemplate.query(BillQueryConstants.FIND_OCCURRENCE, new BeanPropertyRowMapper<>(WealthBillOccurrenceEntity.class), userId, id);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	public List<WealthBillCandidateEntity> findCardPayments(String userId, String accountId, String fromDay) {
		return jdbcTemplate.query(BillQueryConstants.FIND_CARD_PAYMENTS, new BeanPropertyRowMapper<>(WealthBillCandidateEntity.class), userId, accountId, fromDay);
	}

	// The name is matched as text: the characters LIKE treats as wildcards are escaped.
	@Override
	public List<WealthBillCandidateEntity> findSubscriptionPayments(String userId, String accountId, String fromDay, String toDay, BigDecimal amount, String name,
			String subscriptionId) {
		String like = "%" + name.toLowerCase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
		return jdbcTemplate.query(BillQueryConstants.FIND_SUBSCRIPTION_PAYMENTS, new BeanPropertyRowMapper<>(WealthBillCandidateEntity.class), userId, fromDay, toDay, accountId, accountId, amount, like, subscriptionId);
	}

	@Override
	public List<WealthBillCandidateEntity> findRecentPayments(String userId, String fromDay, BigDecimal amount, String obligationId) {
		return jdbcTemplate.query(BillQueryConstants.FIND_RECENT_PAYMENTS, new BeanPropertyRowMapper<>(WealthBillCandidateEntity.class), obligationId, userId, obligationId, fromDay, amount);
	}

	@Override
	@Transactional
	public boolean releasePayment(String userId, String obligationId, String transactionId) {
		setActor(new WealthSubscriptionEntity());
		return jdbcTemplate.update(BillQueryConstants.RELEASE_PAYMENT, userId, obligationId, transactionId) == 1;
	}

	@Override
	@Transactional
	public boolean reopenOccurrence(String userId, String obligationId, String dueDate) {
		setActor(new WealthSubscriptionEntity());
		return jdbcTemplate.update(BillQueryConstants.REOPEN_OCCURRENCE, userId, obligationId, dueDate) == 1;
	}

	@Override
	public boolean isClosed(String userId, String obligationId, String dueDate) {
		Integer rows = jdbcTemplate.queryForObject(BillQueryConstants.COUNT_CLOSED_OCCURRENCE, Integer.class, userId, obligationId, dueDate);
		return rows != null && rows > 0;
	}

	@Override
	@Transactional
	public boolean markPaid(String userId, String occurrenceId, String transactionId, BigDecimal amount) {
		setActor(new WealthSubscriptionEntity());
		return jdbcTemplate.update(BillQueryConstants.MARK_PAID, transactionId, amount, userId, occurrenceId) == 1;
	}

	@Override
	@Transactional
	public boolean skipOccurrence(String userId, String occurrenceId) {
		setActor(new WealthSubscriptionEntity());
		return jdbcTemplate.update(BillQueryConstants.SKIP_OCCURRENCE, userId, occurrenceId) == 1;
	}

	@Override
	@Transactional
	public int skipWaitingBefore(String userId, String obligationId, String day) {
		setActor(new WealthSubscriptionEntity());
		return jdbcTemplate.update(BillQueryConstants.SKIP_WAITING_BEFORE, userId, obligationId, day);
	}

	@Override
	public List<WealthSubscriptionSuggestionEntity> findSuggestions(String userId, String sinceDay, String recentDay) {
		return jdbcTemplate.query(BillQueryConstants.FIND_SUGGESTIONS, new BeanPropertyRowMapper<>(WealthSubscriptionSuggestionEntity.class), userId, sinceDay, recentDay);
	}
}
