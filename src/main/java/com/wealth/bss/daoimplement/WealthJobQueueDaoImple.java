package com.wealth.bss.daoimplement;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.wealth.bss.common.model.dao.IfWealthJobQueueDao;
import com.wealth.bss.common.model.entity.WealthJobQueueEntity;
import com.wealth.bss.query.QueryConstants;

@Repository
public class WealthJobQueueDaoImple extends WealthBaseDaoImple implements IfWealthJobQueueDao {

	public WealthJobQueueDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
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
