package com.wealth.bss.daoimplement;

import java.sql.Date;
import java.util.List;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthLifeDao;
import com.wealth.bss.common.model.entity.WealthLifeAnswersEntity;
import com.wealth.bss.common.model.entity.WealthLifePlanEntity;
import com.wealth.bss.common.model.entity.WealthTransactionEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.QueryConstants;
import com.wealth.common.logger.KarthiLogger;

@Repository
public class WealthLifeDaoImple extends WealthBaseDaoImple implements IfWealthLifeDao {

	private static final KarthiLogger LOGGER = new KarthiLogger(WealthLifeDaoImple.class);

	public WealthLifeDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<WealthTransactionEntity> findRows(String userId, Date from, int limit) {
		String methodName = "findRows";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		List<WealthTransactionEntity> rows = jdbcTemplate.query(QueryConstants.FIND_LIFE_ROWS, new BeanPropertyRowMapper<>(WealthTransactionEntity.class), userId, from, limit);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rows=" + rows.size());
		return rows;
	}

	@Override
	public WealthLifePlanEntity findLatest(String userId) {
		List<WealthLifePlanEntity> rows = jdbcTemplate.query(QueryConstants.FIND_LIFE_PLAN_LATEST, new BeanPropertyRowMapper<>(WealthLifePlanEntity.class), userId);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	@Transactional
	public void expire(String userId, int seconds, String note) {
		setActor(WealthServiceConstants.ACTOR_CRON);
		jdbcTemplate.update(QueryConstants.EXPIRE_LIFE_PLANS, note, userId, seconds);
	}

	@Override
	@Transactional
	public String start(String userId, String facts) {
		String methodName = "start";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		setActor(WealthServiceConstants.ACTOR_OWNER);
		List<String> ids = jdbcTemplate.queryForList(QueryConstants.INSERT_LIFE_PLAN, String.class, userId, facts);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | started=" + !ids.isEmpty());
		return ids.isEmpty() ? null : ids.get(0);
	}

	@Override
	@Transactional
	public boolean finish(String id, String status, String plan, String model, String note) {
		String methodName = "finish";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		setActor(WealthServiceConstants.ACTOR_CRON);
		int changed = jdbcTemplate.update(QueryConstants.FINISH_LIFE_PLAN, status, plan, model, note, id);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | changed=" + changed);
		return changed == 1;
	}

	@Override
	public WealthLifeAnswersEntity findAnswers(String userId) {
		List<WealthLifeAnswersEntity> rows = jdbcTemplate.query(QueryConstants.FIND_LIFE_ANSWERS, new BeanPropertyRowMapper<>(WealthLifeAnswersEntity.class), userId);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	@Transactional
	public void saveAnswers(String userId, String answers) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		jdbcTemplate.update(QueryConstants.UPSERT_LIFE_ANSWERS, userId, answers);
	}

	@Override
	@Transactional
	public boolean deleteAnswers(String userId) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(QueryConstants.DELETE_LIFE_ANSWERS, userId) > 0;
	}
}
