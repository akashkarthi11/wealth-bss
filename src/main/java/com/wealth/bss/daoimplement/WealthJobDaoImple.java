package com.wealth.bss.daoimplement;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthJobDao;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.JobQueryConstants;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.jobs.JobFeedPostingDto;
import com.wealth.common.model.dto.jobs.JobProfileDto;

@Repository
public class WealthJobDaoImple extends WealthBaseDaoImple implements IfWealthJobDao {

	private static final ObjectMapper JSON = new ObjectMapper();
	private static final TypeReference<List<String>> TEXT_LIST = new TypeReference<>() {
	};

	public WealthJobDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public JobProfileDto findProfile(String userId) {
		List<JobProfileDto> rows = jdbcTemplate.query(JobQueryConstants.FIND_PROFILE, (rs, n) -> {
			JobProfileDto p = new JobProfileDto();
			p.setTargetRole(rs.getString("TARGET_ROLE"));
			p.setOtherRoles(list(rs.getString("OTHER_ROLES")));
			p.setExperienceYears(rs.getBigDecimal("EXPERIENCE_YEARS"));
			p.setSkills(list(rs.getString("SKILLS")));
			p.setLocations(list(rs.getString("LOCATIONS")));
			p.setWorkMode(rs.getString("WORK_MODE"));
			p.setExpectedSalaryLakh(rs.getBigDecimal("EXPECTED_SALARY_LAKH"));
			int notice = rs.getInt("NOTICE_DAYS");
			p.setNoticeDays(rs.wasNull() ? null : notice);
			return p;
		}, userId);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	@Transactional
	public void saveProfile(String userId, JobProfileDto p) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		jdbcTemplate.update(JobQueryConstants.SAVE_PROFILE, userId, p.getTargetRole(), json(p.getOtherRoles()), p.getExperienceYears(), json(p.getSkills()), json(p.getLocations()), p.getWorkMode(),
				p.getExpectedSalaryLakh(), p.getNoticeDays());
	}

	@Override
	@Transactional
	public void deleteProfile(String userId) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		jdbcTemplate.update(JobQueryConstants.DELETE_PROFILE, userId);
	}

	private static List<String> list(String text) {
		try {
			return text == null ? List.of() : JSON.readValue(text, TEXT_LIST);
		} catch (JsonProcessingException e) {
			return List.of();
		}
	}

	private static String json(List<String> values) {
		try {
			return JSON.writeValueAsString(values == null ? List.of() : values);
		} catch (JsonProcessingException e) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
	}

	@Override
	public List<JobProfileDto> findAllTargets() {
		return jdbcTemplate.query(JobQueryConstants.FIND_PROFILE_TARGETS, (rs, n) -> {
			JobProfileDto p = new JobProfileDto();
			p.setTargetRole(rs.getString("TARGET_ROLE"));
			p.setOtherRoles(list(rs.getString("OTHER_ROLES")));
			p.setLocations(list(rs.getString("LOCATIONS")));
			return p;
		});
	}

	@Override
	@Transactional
	public void upsertPosting(String what, String place, JobFeedPostingDto p) {
		setActor(WealthServiceConstants.ACTOR_CRON);
		java.sql.Date posted = p.getPostedOn() == null || p.getPostedOn().isBlank() ? null : java.sql.Date.valueOf(p.getPostedOn());
		jdbcTemplate.update(JobQueryConstants.UPSERT_POSTING, p.getSourceId(), p.getTitle(), p.getCompany(), p.getLocation(), p.getDescription(), posted, p.getUrl(), what, place);
	}

	@Override
	@Transactional
	public void pruneOldPostings() {
		setActor(WealthServiceConstants.ACTOR_CRON);
		jdbcTemplate.update(JobQueryConstants.DELETE_OLD_POSTINGS);
	}

	@Override
	public List<JobFeedPostingDto> findPostingsForUser(String userId, int limit) {
		return jdbcTemplate.query(JobQueryConstants.FIND_POSTINGS_FOR_USER, (rs, n) -> {
			JobFeedPostingDto p = new JobFeedPostingDto();
			p.setId(rs.getString("ID"));
			p.setSource(rs.getString("SOURCE"));
			p.setTitle(rs.getString("TITLE"));
			p.setCompany(rs.getString("COMPANY"));
			p.setLocation(rs.getString("LOCATION"));
			p.setDescription(rs.getString("DESCRIPTION"));
			p.setPostedOn(rs.getString("POSTED_ON"));
			p.setUrl(rs.getString("URL"));
			return p;
		}, userId, userId, limit);
	}

	@Override
	@Transactional
	public void hidePosting(String userId, String postingId) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		jdbcTemplate.update(JobQueryConstants.HIDE_POSTING, userId, postingId);
	}

	@Override
	@Transactional
	public void upsertAlertPosting(String userId, JobFeedPostingDto p) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		java.sql.Date posted = p.getPostedOn() == null || p.getPostedOn().isBlank() ? null : java.sql.Date.valueOf(p.getPostedOn());
		jdbcTemplate.update(JobQueryConstants.UPSERT_ALERT_POSTING, p.getSource(), p.getSourceId(), p.getTitle(), p.getCompany(), p.getLocation(), p.getDescription(), posted, p.getUrl(), userId);
	}

	@Override
	@Transactional
	public void deleteUserPostings(String userId) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		jdbcTemplate.update(JobQueryConstants.DELETE_USER_POSTINGS, userId);
	}
}
