package com.wealth.bss.daoimplement;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthJobQueueDao;
import com.wealth.bss.common.model.entity.WealthJobQueueEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.QueryConstants;
import com.wealth.common.logger.KarthiLogger;

@Repository
public class WealthJobQueueDaoImple extends WealthBaseDaoImple implements IfWealthJobQueueDao {

	private static final KarthiLogger LOGGER = new KarthiLogger(WealthJobQueueDaoImple.class);

	public WealthJobQueueDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public WealthJobQueueEntity findById(String id) {
		List<WealthJobQueueEntity> rows = jdbcTemplate.query(QueryConstants.FIND_JOB_QUEUE_BY_ID, new BeanPropertyRowMapper<>(WealthJobQueueEntity.class), id);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	@Transactional
	public String insertClaudeWork(String handlerKey, String instruction, String userId) {
		LOGGER.info(WealthServiceConstants.ENTERING + "insert claude work");
		setActor(new WealthJobQueueEntity());
		return jdbcTemplate.queryForObject(QueryConstants.INSERT_JOB_QUEUE_CLAUDE, String.class, handlerKey, instruction, userId, WealthServiceConstants.CLAUDE_WORK_PRIORITY,
				WealthServiceConstants.CLAUDE_WORK_BUDGET_MS);
	}

	@Override
	public List<WealthJobQueueEntity> findByHandler(String handlerKey, int limit) {
		return jdbcTemplate.query(QueryConstants.FIND_JOB_QUEUE_BY_HANDLER, new BeanPropertyRowMapper<>(WealthJobQueueEntity.class), handlerKey, limit);
	}

	@Override
	public Map<String, Integer> countByHandler(String handlerKey) {
		return jdbcTemplate.queryForObject(QueryConstants.COUNT_JOB_QUEUE_BY_HANDLER, (rs, row) -> {
			Map<String, Integer> counts = new HashMap<>();
			counts.put("pending", rs.getInt("PENDING"));
			counts.put("running", rs.getInt("RUNNING"));
			counts.put("stalled", rs.getInt("STALLED"));
			counts.put("done", rs.getInt("DONE"));
			counts.put("failed", rs.getInt("FAILED"));
			counts.put("doneLast24h", rs.getInt("DONE_LAST_24H"));
			return counts;
		}, handlerKey);
	}
}
