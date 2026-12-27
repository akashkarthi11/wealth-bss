package com.wealth.bss.daoimplement;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.wealth.bss.common.model.dao.IfWealthVideoGuideDao;
import com.wealth.bss.query.VideoGuideQueryConstants;
import com.wealth.common.model.dto.videoideas.VideoGuideDto;

@Repository
public class WealthVideoGuideDaoImple extends WealthBaseDaoImple implements IfWealthVideoGuideDao {

	private static final int TRIES = 4;

	public WealthVideoGuideDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<VideoGuideDto> findCurrent(String channelId) {
		return jdbcTemplate.query(VideoGuideQueryConstants.FIND_CURRENT, (rs, n) -> guide(rs, true), channelId);
	}

	@Override
	public List<VideoGuideDto> findVersions(String channelId, String kind) {
		List<VideoGuideDto> versions = jdbcTemplate.query(VideoGuideQueryConstants.FIND_VERSIONS, (rs, n) -> guide(rs, false), channelId, kind);
		if (!versions.isEmpty()) {
			versions.get(0).setCurrent(true);
		}
		return versions;
	}

	@Override
	public VideoGuideDto findVersion(String channelId, String kind, int version) {
		return jdbcTemplate.query(VideoGuideQueryConstants.FIND_VERSION, (rs, n) -> guide(rs, false), channelId, kind, version).stream().findFirst().orElse(null);
	}

	// Two saves at once ask for the same version number; the one the unique key refuses asks again.
	@Override
	public int insertNext(String channelId, String kind, String body, String savedBy) {
		DuplicateKeyException last = null;
		for (int attempt = 0; attempt < TRIES; attempt++) {
			try {
				Integer version = jdbcTemplate.queryForObject(VideoGuideQueryConstants.INSERT_NEXT, Integer.class, channelId, kind, body, savedBy, channelId, kind);
				return version == null ? 0 : version;
			} catch (DuplicateKeyException e) {
				last = e;
			}
		}
		throw last;
	}

	@Override
	public void insertFirst(String channelId, String kind, String body, String savedBy) {
		jdbcTemplate.update(VideoGuideQueryConstants.INSERT_FIRST, channelId, kind, body, savedBy);
	}

	@Override
	public String findSourceChannel(String userId, String channelId) {
		return jdbcTemplate.query(VideoGuideQueryConstants.FIND_SOURCE_CHANNEL, (rs, n) -> rs.getString("ID"), userId, channelId).stream().findFirst().orElse(null);
	}

	@Override
	public String findUserName(String userId) {
		return jdbcTemplate.query(VideoGuideQueryConstants.FIND_USER_NAME, (rs, n) -> rs.getString("DISPLAY_NAME"), userId).stream().findFirst().orElse(null);
	}

	private static VideoGuideDto guide(ResultSet rs, boolean current) throws SQLException {
		VideoGuideDto guide = new VideoGuideDto();
		guide.setId(rs.getString("ID"));
		guide.setChannelId(rs.getString("CHANNEL_ID"));
		guide.setKind(rs.getString("KIND"));
		guide.setVersion(rs.getInt("VERSION"));
		guide.setBody(rs.getString("BODY"));
		guide.setSavedBy(rs.getString("SAVED_BY"));
		guide.setCreatedAt(rs.getString("CREATED_AT"));
		guide.setCurrent(current);
		return guide;
	}
}
