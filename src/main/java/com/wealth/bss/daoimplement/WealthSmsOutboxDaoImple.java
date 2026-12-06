package com.wealth.bss.daoimplement;

import java.sql.Timestamp;
import java.util.List;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthSmsOutboxDao;
import com.wealth.bss.common.model.entity.WealthSmsOutboxEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.QueryConstants;
import com.wealth.common.logger.KarthiLogger;

// The phone-side calls (take, sent, failed, stale) are made without a signed-in user, so they carry the phone as the actor.
@Repository
public class WealthSmsOutboxDaoImple extends WealthBaseDaoImple implements IfWealthSmsOutboxDao {

	private static final KarthiLogger LOGGER = new KarthiLogger(WealthSmsOutboxDaoImple.class);

	public WealthSmsOutboxDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	private static BeanPropertyRowMapper<WealthSmsOutboxEntity> mapper() {
		return new BeanPropertyRowMapper<>(WealthSmsOutboxEntity.class);
	}

	private void asPhone() {
		WealthSmsOutboxEntity actor = new WealthSmsOutboxEntity();
		actor.setActor(WealthServiceConstants.ACTOR_SMS_DEVICE);
		setActor(actor);
	}

	@Override
	@Transactional
	public String insert(String userId, String personId, String toNumber, String body, String kind, Timestamp prevRemindedAt, java.sql.Date sendOn) {
		LOGGER.info(WealthServiceConstants.ENTERING + "insert sms outbox");
		setActor(new WealthSmsOutboxEntity());
		return jdbcTemplate.queryForObject(QueryConstants.INSERT_SMS_OUTBOX, String.class, userId, personId, toNumber, body, kind, prevRemindedAt, sendOn);
	}

	@Override
	public int countSince(String userId, Timestamp dayStart) {
		Integer count = jdbcTemplate.queryForObject(QueryConstants.COUNT_SMS_OUTBOX_SINCE, Integer.class, userId, dayStart);
		return count == null ? 0 : count;
	}

	@Override
	public int countSendingPhones(String userId, Timestamp since) {
		Integer count = jdbcTemplate.queryForObject(QueryConstants.COUNT_SMS_SENDING_PHONES, Integer.class, userId, since);
		return count == null ? 0 : count;
	}

	@Override
	@Transactional
	public void setCanSend(String deviceId, Boolean canSend) {
		asPhone();
		jdbcTemplate.update(QueryConstants.SET_SMS_CAN_SEND, canSend, deviceId);
	}

	@Override
	public int countWaiting(String userId, String personId) {
		Integer count = jdbcTemplate.queryForObject(QueryConstants.COUNT_SMS_OUTBOX_WAITING, Integer.class, userId, personId);
		return count == null ? 0 : count;
	}

	@Override
	public List<WealthSmsOutboxEntity> findDue(String userId, java.sql.Date today) {
		return jdbcTemplate.query(QueryConstants.FIND_SMS_OUTBOX_DUE, mapper(), userId, today);
	}

	@Override
	@Transactional
	public boolean ready(String userId, String id, String toNumber, String body, Timestamp prevRemindedAt) {
		asPhone();
		return jdbcTemplate.update(QueryConstants.READY_SMS_OUTBOX, toNumber, body, prevRemindedAt, id, userId) == 1;
	}

	@Override
	@Transactional
	public boolean drop(String userId, String id, String reason) {
		asPhone();
		return jdbcTemplate.update(QueryConstants.DROP_SMS_OUTBOX, reason, id, userId) == 1;
	}

	@Override
	@Transactional
	public List<WealthSmsOutboxEntity> take(String userId, String deviceId, int limit) {
		LOGGER.info(WealthServiceConstants.ENTERING + "take sms outbox");
		asPhone();
		List<WealthSmsOutboxEntity> rows = jdbcTemplate.query(QueryConstants.TAKE_SMS_OUTBOX, mapper(), deviceId, userId, limit);
		LOGGER.info(WealthServiceConstants.EXITING + "take sms outbox | taken=" + rows.size());
		return rows;
	}

	@Override
	@Transactional
	public boolean markSent(String userId, String deviceId, String id) {
		asPhone();
		return jdbcTemplate.update(QueryConstants.MARK_SMS_OUTBOX_SENT, id, userId, deviceId) == 1;
	}

	@Override
	@Transactional
	public WealthSmsOutboxEntity markFailed(String userId, String deviceId, String id, String error) {
		asPhone();
		List<WealthSmsOutboxEntity> rows = jdbcTemplate.query(QueryConstants.MARK_SMS_OUTBOX_FAILED, mapper(), error, id, userId, deviceId);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	@Transactional
	public WealthSmsOutboxEntity cancel(String userId, String id) {
		setActor(new WealthSmsOutboxEntity());
		List<WealthSmsOutboxEntity> rows = jdbcTemplate.query(QueryConstants.CANCEL_SMS_OUTBOX, mapper(), id, userId);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	@Transactional
	public List<WealthSmsOutboxEntity> reapStale(String userId, Timestamp before) {
		asPhone();
		List<WealthSmsOutboxEntity> failed = jdbcTemplate.query(QueryConstants.REAP_SMS_OUTBOX_FAIL, mapper(), userId, before);
		int again = jdbcTemplate.update(QueryConstants.REAP_SMS_OUTBOX_REQUEUE, userId, before);
		if (!failed.isEmpty() || again > 0) {
			LOGGER.info("sms outbox reaped | failed=" + failed.size() + " | queued again=" + again);
		}
		return failed;
	}

	@Override
	public List<WealthSmsOutboxEntity> findLatestPerPerson(String userId) {
		return jdbcTemplate.query(QueryConstants.FIND_SMS_OUTBOX_LATEST, mapper(), userId);
	}

	@Override
	public List<WealthSmsOutboxEntity> findSendStats(String userId, Timestamp dayStart) {
		return jdbcTemplate.query(QueryConstants.FIND_SMS_SEND_STATS, mapper(), dayStart, userId);
	}
}
