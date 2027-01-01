package com.wealth.bss.daoimplement;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.wealth.bss.common.model.dao.IfWealthRenderDao;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.RenderQueryConstants;

@Repository
public class WealthRenderDaoImple extends WealthBaseDaoImple implements IfWealthRenderDao {

	public WealthRenderDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<Laptop> findLaptops(String userId) {
		return jdbcTemplate.query(RenderQueryConstants.FIND_LAPTOPS, (rs, n) -> new Laptop(rs.getString("ID"), rs.getString("NAME"), rs.getString("KEY_HINT"), rs.getString("CREATED_AT"),
				rs.getString("LAST_USED_AT"), rs.getString("REVOKED_AT"), rs.getBoolean("ONLINE"), rs.getString("HEALTH")), userId);
	}

	@Override
	public String insertLaptop(String userId, String name, String keyHash, String hint) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.queryForObject(RenderQueryConstants.INSERT_LAPTOP, String.class, userId, name, keyHash, hint);
	}

	@Override
	public boolean revokeLaptop(String userId, String id) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(RenderQueryConstants.REVOKE_LAPTOP, id, userId) == 1;
	}

	@Override
	public int releaseParts(String userId, String laptopId) {
		return jdbcTemplate.update(RenderQueryConstants.RELEASE_PARTS, userId, laptopId);
	}

	@Override
	public boolean deleteLaptop(String userId, String id) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(RenderQueryConstants.DELETE_LAPTOP, id, userId) == 1;
	}

	@Override
	public Key findByHash(String keyHash) {
		return jdbcTemplate.query(RenderQueryConstants.FIND_BY_HASH, (rs, n) -> new Key(rs.getString("ID"), rs.getString("USER_ID"), rs.getString("NAME"), rs.getBoolean("CUT"),
				rs.getBoolean("USER_ACTIVE"), rs.getString("USER_ROLE")), keyHash).stream().findFirst().orElse(null);
	}

	@Override
	public void touch(String id) {
		jdbcTemplate.update(RenderQueryConstants.TOUCH, id);
	}

	@Override
	public void saveHealth(String id, String health) {
		jdbcTemplate.update(RenderQueryConstants.SAVE_HEALTH, health, id);
	}

	@Override
	public List<Done> findHistory(String userId) {
		return jdbcTemplate.query(RenderQueryConstants.FIND_HISTORY, (rs, n) -> new Done(rs.getString("LAPTOP_ID"), rs.getString("TITLE"), rs.getInt("PART_NO"), rs.getInt("PARTS"),
				rs.getString("STATE"), rs.getLong("BYTES"), rs.getString("AT")), userId);
	}

	@Override
	public Job findOpenJob(String userId) {
		return jdbcTemplate.query(RenderQueryConstants.FIND_OPEN_JOB, (rs, n) -> job(rs), userId).stream().findFirst().orElse(null);
	}

	@Override
	public Job findJob(String userId, String jobId) {
		return jdbcTemplate.query(RenderQueryConstants.FIND_JOB, (rs, n) -> job(rs), jobId, userId).stream().findFirst().orElse(null);
	}

	private static Job job(ResultSet rs) throws SQLException {
		return new Job(rs.getString("ID"), rs.getString("TITLE"), rs.getInt("PARTS"), rs.getInt("WIDTH"), rs.getInt("BLUR"), rs.getString("STATUS"), rs.getString("IDEA_ID"), rs.getString("JOIN_IN"),
				rs.getLong("SOUND_BYTES"), rs.getLong("VIDEO_BYTES"), rs.getString("JOIN_NOTE"));
	}

	@Override
	public boolean ownsIdea(String userId, String ideaId) {
		Integer count = jdbcTemplate.queryForObject(RenderQueryConstants.OWNS_IDEA, Integer.class, ideaId, userId);
		return count != null && count == 1;
	}

	@Override
	public void saveSound(String jobId, long bytes) {
		jdbcTemplate.update(RenderQueryConstants.SAVE_SOUND, bytes, jobId);
	}

	@Override
	public boolean saveJoined(String jobId, long bytes) {
		return jdbcTemplate.update(RenderQueryConstants.SAVE_JOINED, bytes, jobId) == 1;
	}

	@Override
	public void saveJoinNote(String jobId, String note) {
		jdbcTemplate.update(RenderQueryConstants.SAVE_JOIN_NOTE, note, jobId);
	}

	@Override
	public List<String> closeJoined(String userId, String ideaId) {
		return jdbcTemplate.queryForList(RenderQueryConstants.CLOSE_JOINED, String.class, userId, ideaId);
	}

	@Override
	public List<Part> findParts(String jobId) {
		return jdbcTemplate.query(RenderQueryConstants.FIND_PARTS, (rs, n) -> new Part(rs.getInt("PART_NO"), rs.getString("LAPTOP_ID"), rs.getString("LAPTOP"), rs.getString("STATE"),
				rs.getLong("BYTES"), rs.getString("SHA256")), jobId);
	}

	@Override
	public String insertJob(String userId, String title, int parts, int width, int blur, String ideaId) {
		String id = jdbcTemplate.queryForObject(RenderQueryConstants.INSERT_JOB, String.class, userId, title, parts, width, blur, ideaId, ideaId);
		jdbcTemplate.update(RenderQueryConstants.INSERT_PARTS, id, parts);
		return id;
	}

	@Override
	public int jobFps(String jobId) {
		return jdbcTemplate.queryForList(RenderQueryConstants.JOB_FPS, Integer.class, jobId).stream().findFirst().orElse(60);
	}

	@Override
	public void saveJobFps(String jobId, int fps) {
		jdbcTemplate.update(RenderQueryConstants.SAVE_JOB_FPS, fps, jobId);
	}

	@Override
	public List<String> closeOpenJobs(String userId, String status) {
		return jdbcTemplate.queryForList(RenderQueryConstants.CLOSE_OPEN_JOBS, String.class, status, userId);
	}

	@Override
	public int claim(String userId, String laptopId, boolean anyRate) {
		return jdbcTemplate.queryForList(RenderQueryConstants.CLAIM, Integer.class, laptopId, userId, laptopId, laptopId, anyRate, laptopId).stream().findFirst().orElse(0);
	}

	@Override
	public boolean holds(String jobId, int part, String laptopId) {
		Integer count = jdbcTemplate.queryForObject(RenderQueryConstants.HELD, Integer.class, jobId, part, laptopId);
		return count != null && count == 1;
	}

	@Override
	public void beat(String jobId, int part, String laptopId, long bytes) {
		jdbcTemplate.update(RenderQueryConstants.BEAT, bytes, jobId, part, laptopId);
	}

	@Override
	public void sent(String jobId, int part, String laptopId, String sha256, long bytes) {
		jdbcTemplate.update(RenderQueryConstants.SENT, sha256, bytes, jobId, part, laptopId);
	}

}
