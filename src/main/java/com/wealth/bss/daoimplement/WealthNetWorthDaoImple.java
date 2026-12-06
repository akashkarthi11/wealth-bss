package com.wealth.bss.daoimplement;

import java.sql.Date;
import java.util.List;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthNetWorthDao;
import com.wealth.bss.common.model.entity.WealthNetWorthSnapshotEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.QueryConstants;
import com.wealth.common.logger.KarthiLogger;

@Repository
public class WealthNetWorthDaoImple extends WealthBaseDaoImple implements IfWealthNetWorthDao {

	private static final KarthiLogger LOGGER = new KarthiLogger(WealthNetWorthDaoImple.class);

	public WealthNetWorthDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<WealthNetWorthSnapshotEntity> findByUser(String userId, Date from) {
		String methodName = "findByUser";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		List<WealthNetWorthSnapshotEntity> rows = jdbcTemplate.query(QueryConstants.FIND_NET_WORTH_BY_USER,
				new BeanPropertyRowMapper<>(WealthNetWorthSnapshotEntity.class), userId, from, from);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rows=" + rows.size());
		return rows;
	}

	@Override
	public List<String> findUserIds() {
		return jdbcTemplate.queryForList(QueryConstants.FIND_NET_WORTH_USERS, String.class);
	}

	@Override
	@Transactional
	public void upsert(WealthNetWorthSnapshotEntity entity) {
		String methodName = "upsert";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		setActor(WealthServiceConstants.ACTOR_CRON);
		jdbcTemplate.update(QueryConstants.UPSERT_NET_WORTH, entity.getUserId(), entity.getSnapDate(), entity.getCasa(), entity.getInvestment(),
				entity.getLiability(), entity.getNetWorth(), entity.getAccountsCounted());
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
	}
}
