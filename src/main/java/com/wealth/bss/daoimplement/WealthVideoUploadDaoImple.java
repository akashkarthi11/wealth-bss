package com.wealth.bss.daoimplement;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthVideoUploadDao;
import com.wealth.bss.query.VideoUploadQueryConstants;

@Repository
public class WealthVideoUploadDaoImple extends WealthBaseDaoImple implements IfWealthVideoUploadDao {

	// The writer named in the audit columns for everything an AI key does here.
	static final String ACTOR_AI_KEY = "ai-key";

	public WealthVideoUploadDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public Upload findLive(String ideaId) {
		return jdbcTemplate.query(VideoUploadQueryConstants.FIND_LIVE, (rs, n) -> upload(rs), ideaId).stream().findFirst().orElse(null);
	}

	@Override
	@Transactional
	public String claim(String channelId, String ideaId, String keyId, String keyName, String language, Instant publishAt) {
		setActor(ACTOR_AI_KEY);
		try {
			return jdbcTemplate.query(VideoUploadQueryConstants.CLAIM, (rs, n) -> rs.getString(1), keyId, keyName, language, Timestamp.from(publishAt), ideaId, channelId).stream().findFirst().orElse(null);
		} catch (DuplicateKeyException e) {
			// Another call claimed the idea in the same moment.
			return null;
		}
	}

	@Override
	public int countUnfinished(String channelId) {
		Integer count = jdbcTemplate.queryForObject(VideoUploadQueryConstants.COUNT_UNFINISHED, Integer.class, channelId);
		return count == null ? 0 : count;
	}

	@Override
	public List<LocalDate> findTakenDays(String channelId, String ideaId, LocalDate from) {
		java.sql.Date day = java.sql.Date.valueOf(from);
		return jdbcTemplate.query(VideoUploadQueryConstants.FIND_TAKEN_DAYS, (rs, n) -> LocalDate.parse(rs.getString("DAY")), channelId, ideaId, day, channelId, ideaId, day, channelId, ideaId, day);
	}

	@Override
	@Transactional
	public void touch(String id) {
		setActor(ACTOR_AI_KEY);
		jdbcTemplate.update(VideoUploadQueryConstants.TOUCH, id);
	}

	@Override
	@Transactional
	public boolean saveCheck(String id, Check check) {
		setActor(ACTOR_AI_KEY);
		return jdbcTemplate.update(VideoUploadQueryConstants.SAVE_CHECK, check.title(), check.description(), check.tags(), check.texts(), check.thumbnailText(), check.passed(), check.failed(),
				check.passed(), id) == 1;
	}

	@Override
	@Transactional
	public boolean saveSession(String id, String session, Instant publishAt) {
		setActor(ACTOR_AI_KEY);
		return jdbcTemplate.update(VideoUploadQueryConstants.SAVE_SESSION, session, Timestamp.from(publishAt), id) == 1;
	}

	@Override
	@Transactional
	public boolean markUploaded(String id, String videoId) {
		setActor(ACTOR_AI_KEY);
		try {
			Integer uploads = jdbcTemplate.queryForObject(VideoUploadQueryConstants.MARK_UPLOADED, (rs, n) -> rs.getInt("UPLOADS"), videoId, id);
			return uploads != null && uploads == 1;
		} catch (DuplicateKeyException e) {
			// The video already belongs to another claim.
			return false;
		}
	}

	@Override
	@Transactional
	public boolean markDone(String id, String commentId) {
		setActor(ACTOR_AI_KEY);
		return jdbcTemplate.update(VideoUploadQueryConstants.MARK_DONE, commentId, id) == 1;
	}

	@Override
	@Transactional
	public boolean release(String id) {
		setActor(ACTOR_AI_KEY);
		return jdbcTemplate.update(VideoUploadQueryConstants.RELEASE, id) == 1;
	}

	@Override
	public List<Upload> findStale(String channelId, Instant touchedBefore) {
		return jdbcTemplate.query(VideoUploadQueryConstants.FIND_STALE, (rs, n) -> upload(rs), channelId, Timestamp.from(touchedBefore));
	}

	private static Upload upload(ResultSet rs) throws SQLException {
		boolean passed = rs.getBoolean("SEO_PASSED");
		Boolean seoPassed = rs.wasNull() ? null : passed;
		Timestamp publishAt = rs.getTimestamp("PUBLISH_AT");
		Timestamp touchedAt = rs.getTimestamp("TOUCHED_AT");
		return new Upload(rs.getString("ID"), rs.getString("CHANNEL_ID"), rs.getString("IDEA_ID"), rs.getString("KEY_ID"), rs.getString("KEY_NAME"), rs.getString("LANGUAGE"), rs.getString("FORMAT"),
				rs.getString("STATE"), rs.getString("TITLE"), rs.getString("DESCRIPTION"), rs.getString("TAGS"), rs.getString("TEXTS"), rs.getString("THUMBNAIL_TEXT"), seoPassed,
				publishAt == null ? null : publishAt.toInstant(), rs.getString("SESSION_ENC"), rs.getInt("SESSIONS"), rs.getString("YOUTUBE_VIDEO_ID"), rs.getString("COMMENT_ID"),
				touchedAt == null ? null : touchedAt.toInstant());
	}
}
