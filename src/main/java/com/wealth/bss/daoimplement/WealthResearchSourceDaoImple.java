package com.wealth.bss.daoimplement;

import java.util.List;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthResearchSourceDao;
import com.wealth.bss.common.model.entity.WealthResearchSourceEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.QueryConstants;
import com.wealth.common.logger.KarthiLogger;

@Repository
public class WealthResearchSourceDaoImple extends WealthBaseDaoImple implements IfWealthResearchSourceDao {

	private static final KarthiLogger LOGGER = new KarthiLogger(WealthResearchSourceDaoImple.class);

	public WealthResearchSourceDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	@Transactional
	public String saveShared(String actor, WealthResearchSourceEntity source) {
		String methodName = "saveShared";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		source.setActor(actor);
		setActor(source);
		String id = jdbcTemplate.queryForObject(QueryConstants.UPSERT_SHARED_RESEARCH_SOURCE, String.class, source.getTicker(), source.getSourceType(), source.getTitle(), source.getUrl(),
				source.getPublisher(), source.getPublishedAt(), source.getExcerpt(), source.getEvidence(), source.getVerificationStatus());
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return id;
	}

	@Override
	public boolean existsShared(String ticker, String url) {
		Integer count = jdbcTemplate.queryForObject(QueryConstants.COUNT_SHARED_RESEARCH_SOURCE, Integer.class, ticker, url);
		return count != null && count > 0;
	}

	@Override
	public List<WealthResearchSourceEntity> findLatestStatements() {
		return jdbcTemplate.query(QueryConstants.FIND_LATEST_STATEMENTS, new BeanPropertyRowMapper<>(WealthResearchSourceEntity.class));
	}
}
