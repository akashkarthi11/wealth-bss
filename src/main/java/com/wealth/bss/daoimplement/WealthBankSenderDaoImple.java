package com.wealth.bss.daoimplement;

import java.util.List;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthBankSenderDao;
import com.wealth.bss.common.model.entity.WealthBankSenderEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.QueryConstants;
import com.wealth.common.logger.KarthiLogger;

@Repository
public class WealthBankSenderDaoImple extends WealthBaseDaoImple implements IfWealthBankSenderDao {

	private static final KarthiLogger LOGGER = new KarthiLogger(WealthBankSenderDaoImple.class);

	public WealthBankSenderDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<WealthBankSenderEntity> findUsable(String userId) {
		String user = userId == null ? "" : userId;
		return jdbcTemplate.query(QueryConstants.FIND_USABLE_BANK_SENDERS, new BeanPropertyRowMapper<>(WealthBankSenderEntity.class), user, user);
	}

	@Override
	public List<WealthBankSenderEntity> findAll() {
		return jdbcTemplate.query(QueryConstants.FIND_ALL_BANK_SENDERS, new BeanPropertyRowMapper<>(WealthBankSenderEntity.class));
	}

	@Override
	public WealthBankSenderEntity findById(String id) {
		List<WealthBankSenderEntity> rows = jdbcTemplate.query(QueryConstants.FIND_BANK_SENDER_BY_ID, new BeanPropertyRowMapper<>(WealthBankSenderEntity.class), id);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	public WealthBankSenderEntity find(String bankName, String senderName) {
		List<WealthBankSenderEntity> rows = jdbcTemplate.query(QueryConstants.FIND_BANK_SENDER, new BeanPropertyRowMapper<>(WealthBankSenderEntity.class), bankName, senderName);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	@Transactional
	public String insert(String bankName, String senderName, String status, String suggestedBy) {
		LOGGER.info(WealthServiceConstants.ENTERING + "insert bank sender");
		setActor(new WealthBankSenderEntity());
		return jdbcTemplate.queryForObject(QueryConstants.INSERT_BANK_SENDER, String.class, bankName, senderName, status, suggestedBy);
	}

	@Override
	@Transactional
	public boolean decide(String id, String status, String decidedBy) {
		LOGGER.info(WealthServiceConstants.ENTERING + "decide bank sender");
		setActor(new WealthBankSenderEntity());
		return jdbcTemplate.update(QueryConstants.DECIDE_BANK_SENDER, status, decidedBy, id) > 0;
	}

	@Override
	@Transactional
	public boolean update(String id, String bankName, String senderName) {
		LOGGER.info(WealthServiceConstants.ENTERING + "update bank sender");
		setActor(new WealthBankSenderEntity());
		return jdbcTemplate.update(QueryConstants.UPDATE_BANK_SENDER, bankName, senderName, id) > 0;
	}

	@Override
	@Transactional
	public boolean delete(String id) {
		LOGGER.info(WealthServiceConstants.ENTERING + "delete bank sender");
		setActor(new WealthBankSenderEntity());
		return jdbcTemplate.update(QueryConstants.DELETE_BANK_SENDER, id) > 0;
	}
}
