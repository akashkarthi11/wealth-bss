package com.wealth.bss.daoimplement;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.VideoMakeQueryConstants;

@Repository
public class WealthVideoMakeDaoImple extends WealthBaseDaoImple implements IfWealthVideoMakeDao {

	public WealthVideoMakeDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<Channel> findChannels(String userId) {
		return jdbcTemplate.query(VideoMakeQueryConstants.FIND_CHANNELS, (rs, n) -> new Channel(rs.getString("ID"), rs.getString("TITLE"), rs.getBoolean("CARTOON"), rs.getBoolean("AI_VIDEO")), userId);
	}

	@Override
	public boolean saveAiVideo(String userId, String channelId, boolean on) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(VideoMakeQueryConstants.SAVE_AI_VIDEO, on, channelId, userId) == 1;
	}

	@Override
	public List<Video> findVideos(String userId) {
		return jdbcTemplate.query(VideoMakeQueryConstants.FIND_VIDEOS, (rs, n) -> video(rs), userId);
	}

	@Override
	public Video findVideo(String userId, String ideaId) {
		return jdbcTemplate.query(VideoMakeQueryConstants.FIND_VIDEO, (rs, n) -> video(rs), userId, ideaId).stream().findFirst().orElse(null);
	}

	@Override
	public boolean saveChoices(String userId, String ideaId, String makeAs, List<String> filmOn, String filmAt, String joinIn, boolean aiMark) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(VideoMakeQueryConstants.SAVE_CHOICES, makeAs, "{" + String.join(",", filmOn) + "}", filmAt, joinIn, aiMark, userId, ideaId) == 1;
	}

	@Override
	public boolean saveFps(String userId, String ideaId, int fps) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(VideoMakeQueryConstants.SAVE_FPS, fps, userId, ideaId) == 1;
	}

	@Override
	public boolean saveLength(String userId, String ideaId, int seconds) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(VideoMakeQueryConstants.SAVE_LENGTH, seconds, userId, ideaId) == 1;
	}

	@Override
	public boolean saveCast(String userId, String ideaId, List<String> characters, boolean set) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(VideoMakeQueryConstants.SAVE_CAST, "{" + String.join(",", characters) + "}", set, userId, ideaId) == 1;
	}

	@Override
	public List<Cast> findCast(String userId) {
		return jdbcTemplate.query(VideoMakeQueryConstants.FIND_CAST,
				(rs, n) -> new Cast(rs.getString("ID"), rs.getString("NAME"), rs.getString("CHANNEL_ID"), rs.getBoolean("BUILT"), rs.getInt("AI_REFS")), userId);
	}

	@Override
	public List<Share> findShares(String jobId) {
		return jdbcTemplate.query(VideoMakeQueryConstants.FIND_SHARES, (rs, n) -> new Share(rs.getString("LAPTOP"), rs.getString("STATE"), rs.getInt("PARTS")), jobId);
	}

	@Override
	public boolean aiMark(String ideaId) {
		return jdbcTemplate.queryForList(VideoMakeQueryConstants.AI_MARK, Boolean.class, ideaId).stream().anyMatch(Boolean.TRUE::equals);
	}

	private static Video video(ResultSet rs) throws SQLException {
		String filmOn = rs.getString("FILM_ON"), characters = rs.getString("CHARACTERS"), story = rs.getString("STORY");
		return new Video(rs.getString("ID"), rs.getString("CHANNEL_ID"), rs.getString("TITLE"), rs.getString("FORMAT"), rs.getString("PLANNED_ON"), rs.getString("MAKE_AS"),
				filmOn == null || filmOn.isEmpty() ? List.of() : Arrays.asList(filmOn.split(",")), rs.getString("FILM_AT"), rs.getBoolean("FILM_DUE"), rs.getString("JOIN_IN"), rs.getBoolean("AI_MARK"),
				rs.getString("UPLOAD_STATE"), rs.getString("JOB_ID"), rs.getString("JOB_STATUS"), rs.getInt("PARTS"), rs.getLong("SOUND_BYTES"), rs.getLong("VIDEO_BYTES"), rs.getString("JOINED_AT"),
				rs.getString("JOIN_NOTE"), rs.getInt("FPS"), characters == null || characters.isEmpty() ? List.of() : Arrays.asList(characters.split(",")), rs.getBoolean("CHARACTERS_SET"),
				story == null ? "" : story, rs.getInt("LENGTH_S"));
	}
}
