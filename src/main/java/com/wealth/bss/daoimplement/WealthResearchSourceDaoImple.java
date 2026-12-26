package com.wealth.bss.daoimplement;

import java.sql.Timestamp;
import java.util.List;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthResearchSourceDao;
import com.wealth.bss.common.model.entity.WealthAnnouncementSummaryEntity;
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

	@Override
	public List<WealthResearchSourceEntity> findPackSources(String ticker) {
		return jdbcTemplate.query(QueryConstants.FIND_PACK_SOURCES, new BeanPropertyRowMapper<>(WealthResearchSourceEntity.class), ticker);
	}

	@Override
	public List<WealthResearchSourceEntity> findLatestTechnicals() {
		return jdbcTemplate.query(QueryConstants.FIND_LATEST_TECHNICALS, new BeanPropertyRowMapper<>(WealthResearchSourceEntity.class));
	}

	@Override
	public Timestamp findLatestAnnouncementAt(String ticker) {
		return jdbcTemplate.queryForObject(QueryConstants.FIND_LATEST_ANNOUNCEMENT_AT, Timestamp.class, ticker);
	}

	@Override
	public List<WealthResearchSourceEntity> findRecentAnnouncements(String ticker, int days) {
		return jdbcTemplate.query(QueryConstants.FIND_RECENT_ANNOUNCEMENTS, new BeanPropertyRowMapper<>(WealthResearchSourceEntity.class), ticker, days);
	}

	@Override
	@Transactional
	public void addToEvidence(String actor, String id, String json) {
		WealthResearchSourceEntity source = new WealthResearchSourceEntity();
		source.setActor(actor);
		setActor(source);
		jdbcTemplate.update(QueryConstants.ADD_TO_RESEARCH_EVIDENCE, json, id);
	}

	@Override
	public List<WealthAnnouncementSummaryEntity> findAnnouncementSummaries() {
		return jdbcTemplate.query(QueryConstants.FIND_ANNOUNCEMENT_SUMMARIES, new BeanPropertyRowMapper<>(WealthAnnouncementSummaryEntity.class));
	}
}
