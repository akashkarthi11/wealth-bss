package com.wealth.bss.daoimplement;

import java.util.List;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthPasskeyDao;
import com.wealth.bss.common.model.entity.WealthPasskeyEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.PasskeyQueryConstants;

@Repository
public class WealthPasskeyDaoImple extends WealthBaseDaoImple implements IfWealthPasskeyDao {

	public WealthPasskeyDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	private List<WealthPasskeyEntity> query(String sql, String arg) {
		return jdbcTemplate.query(sql, new BeanPropertyRowMapper<>(WealthPasskeyEntity.class), arg);
	}

	@Override
	public List<WealthPasskeyEntity> findByUser(String userId) {
		return query(PasskeyQueryConstants.FIND_BY_USER, userId);
	}

	@Override
	public List<WealthPasskeyEntity> findByCredential(String credentialId) {
		return query(PasskeyQueryConstants.FIND_BY_CREDENTIAL, credentialId);
	}

	@Override
	public List<WealthPasskeyEntity> findByHandle(String userHandle) {
		return query(PasskeyQueryConstants.FIND_BY_HANDLE, userHandle);
	}

	@Override
	@Transactional
	public void insert(WealthPasskeyEntity p) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		jdbcTemplate.update(PasskeyQueryConstants.INSERT, p.getUserId(), p.getCredentialId(), p.getUserHandle(), p.getPublicKey(), p.getSignCount(), p.getLabel(), p.getRpId());
	}

	// A sign-in has no signed-in caller yet: written as the system.
	@Override
	@Transactional
	public void updateUsage(String id, long signCount) {
		setActor(WealthServiceConstants.ACTOR_CRON);
		jdbcTemplate.update(PasskeyQueryConstants.UPDATE_USAGE, signCount, id);
	}

	@Override
	@Transactional
	public boolean deleteOwn(String id, String userId) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(PasskeyQueryConstants.DELETE_OWN, id, userId) > 0;
	}
}
