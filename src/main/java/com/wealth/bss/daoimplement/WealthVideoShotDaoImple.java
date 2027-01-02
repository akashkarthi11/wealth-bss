package com.wealth.bss.daoimplement;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.VideoShotQueryConstants;

@Repository
public class WealthVideoShotDaoImple extends WealthBaseDaoImple implements IfWealthVideoShotDao {

	private static final ObjectMapper JSON = new ObjectMapper();

	public WealthVideoShotDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public Idea findIdea(String userId, String ideaId) {
		return jdbcTemplate.query(VideoShotQueryConstants.FIND_IDEA, (rs, n) -> new Idea(rs.getString("ID"), rs.getString("CHANNEL_ID"), rs.getString("TITLE"), rs.getString("STORY"), rs.getString("FORMAT"),
				rs.getString("MAKE_AS"), rs.getInt("FPS"), rs.getInt("LENGTH_S"), rs.getBoolean("VOICE"), ids(rs.getString("CHARACTERS")), rs.getBoolean("CHARACTERS_SET"), rs.getString("LANGUAGE"),
				rs.getString("LANGUAGES"), rs.getString("TOPIC"), rs.getString("CHANNEL")), userId, ideaId).stream().findFirst().orElse(null);
	}

	@Override
	public List<Shot> findShots(String ideaId) {
		return jdbcTemplate.query(VideoShotQueryConstants.FIND_SHOTS,
				(rs, n) -> new Shot(rs.getInt("N"), rs.getInt("SECONDS"), ids(rs.getString("WHO")), rs.getInt("FORM"), rs.getString("ACTION"), rs.getString("SAY"), rs.getString("QUALITY")), ideaId);
	}

	@Override
	public void saveShots(String ideaId, List<Shot> shots) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		List<Map<String, Object>> rows = new ArrayList<>();
		for (int i = 0; i < shots.size(); i++) {
			Shot shot = shots.get(i);
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("n", i + 1);
			row.put("seconds", shot.seconds());
			row.put("who", shot.who());
			row.put("form", shot.form());
			row.put("action", shot.action());
			row.put("say", shot.say());
			row.put("quality", shot.quality());
			rows.add(row);
		}
		try {
			jdbcTemplate.update(VideoShotQueryConstants.SAVE_SHOTS, ideaId, JSON.writeValueAsString(rows));
		} catch (JsonProcessingException e) {
			throw new IllegalStateException(e);
		}
		jdbcTemplate.update(VideoShotQueryConstants.DROP_SHOTS_AFTER, ideaId, shots.size());
	}

	@Override
	public boolean saveVoice(String userId, String ideaId, boolean voice) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(VideoShotQueryConstants.SAVE_VOICE, voice, userId, ideaId) == 1;
	}

	@Override
	public String insertJob(String userId, String ideaId, String title, int parts, int fps) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		String id = jdbcTemplate.queryForList(VideoShotQueryConstants.INSERT_JOB, String.class, userId, title, parts, ideaId, fps, userId).stream().findFirst().orElse(null);
		if (id != null) {
			jdbcTemplate.update(com.wealth.bss.query.RenderQueryConstants.INSERT_PARTS, id, parts);
		}
		return id;
	}

	@Override
	public Job findJob(String userId, String ideaId) {
		return jdbcTemplate.query(VideoShotQueryConstants.FIND_JOB,
				(rs, n) -> new Job(rs.getString("ID"), rs.getString("STATUS"), rs.getInt("PARTS"), rs.getInt("FPS"), rs.getLong("VIDEO_BYTES"), rs.getString("JOIN_NOTE")), userId, ideaId).stream()
				.findFirst().orElse(null);
	}

	@Override
	public List<Part> findParts(String jobId) {
		return jdbcTemplate.query(VideoShotQueryConstants.FIND_PARTS,
				(rs, n) -> new Part(rs.getInt("PART_NO"), rs.getString("LAPTOP"), rs.getString("STATE"), rs.getLong("BYTES"), rs.getInt("TRIES"), rs.getString("NOTE")), jobId);
	}

	@Override
	public boolean closeJob(String userId, String jobId) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(VideoShotQueryConstants.CLOSE_JOB, jobId, userId) == 1;
	}

	@Override
	public boolean reopenJob(String userId, String jobId) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(VideoShotQueryConstants.REOPEN_JOB, jobId, userId) == 1;
	}

	@Override
	public Claimed claim(String userId, String laptopId) {
		return jdbcTemplate.query(VideoShotQueryConstants.CLAIM, (rs, n) -> new Claimed(rs.getString("JOB_ID"), rs.getInt("PART_NO")), laptopId, userId, laptopId, laptopId, laptopId).stream().findFirst()
				.orElse(null);
	}

	@Override
	public boolean progress(String jobId, int part, String laptopId, String note) {
		return jdbcTemplate.update(VideoShotQueryConstants.PROGRESS, note, jobId, part, laptopId) == 1;
	}

	@Override
	public boolean fail(String jobId, int part, String laptopId, String note) {
		return jdbcTemplate.update(VideoShotQueryConstants.FAIL, note, jobId, part, laptopId) == 1;
	}

	@Override
	public int retry(String jobId) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(VideoShotQueryConstants.RETRY, jobId);
	}

	@Override
	public void remake(String jobId, int part) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		jdbcTemplate.update(VideoShotQueryConstants.REMAKE, jobId, part);
	}

	@Override
	public String jobKind(String jobId) {
		return jdbcTemplate.queryForList(VideoShotQueryConstants.JOB_KIND, String.class, jobId).stream().findFirst().orElse("cartoon");
	}

	@Override
	public String jobIdea(String jobId) {
		return jdbcTemplate.queryForList(VideoShotQueryConstants.JOB_IDEA, String.class, jobId).stream().findFirst().orElse("");
	}

	@Override
	public List<Line> findLines(String jobId) {
		return jdbcTemplate.query(VideoShotQueryConstants.FIND_LINES,
				(rs, n) -> new Line(rs.getInt("N"), rs.getInt("SECONDS"), rs.getString("SAY"), rs.getBoolean("VOICE"), rs.getString("LANGUAGE")), jobId);
	}

	@Override
	public List<Brief> findBriefs(String userId) {
		return jdbcTemplate.query(VideoShotQueryConstants.BRIEF, (rs, n) -> new Brief(rs.getString("ID"), rs.getInt("SHOTS"), rs.getInt("SECONDS"), rs.getBoolean("VOICE"), rs.getString("KIND"),
				rs.getInt("FAILED"), rs.getString("UPLOAD_NOTE"), rs.getString("UPLOAD_BY"), rs.getString("YOUTUBE_ID")), userId);
	}

	@Override
	public Auto findAuto(String userId, String ideaId) {
		return jdbcTemplate.query(VideoShotQueryConstants.FIND_AUTO, (rs, n) -> new Auto(rs.getBoolean("AUTO"), rs.getString("NOTE")), userId, ideaId).stream().findFirst().orElse(null);
	}

	@Override
	public boolean saveAuto(String userId, String ideaId, boolean on) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(VideoShotQueryConstants.SAVE_AUTO, on, userId, ideaId) == 1;
	}

	@Override
	public List<AutoDue> findAutoDue() {
		return jdbcTemplate.query(VideoShotQueryConstants.FIND_AUTO_DUE, (rs, n) -> new AutoDue(rs.getString("USER_ID"), rs.getString("ID"), rs.getInt("FAILS")));
	}

	@Override
	public void autoStep(String ideaId, String note, boolean ok, boolean off) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		jdbcTemplate.update(VideoShotQueryConstants.AUTO_STEP, note == null ? "" : note, ok, off, ideaId);
	}

	@Override
	public void saveUploadNote(String ideaId, String note) {
		jdbcTemplate.update(VideoShotQueryConstants.SAVE_UPLOAD_NOTE, note == null ? "" : note.length() > 300 ? note.substring(0, 300) : note, ideaId);
	}

	@Override
	public Upload findUpload(String ideaId) {
		return jdbcTemplate.query(VideoShotQueryConstants.FIND_UPLOAD, (rs, n) -> new Upload(rs.getString("STATE"), rs.getString("KEY_ID"), rs.getString("YOUTUBE_ID"), rs.getString("NOTE")), ideaId)
				.stream().findFirst().orElse(null);
	}

	private static List<String> ids(String joined) {
		return joined == null || joined.isBlank() ? List.of() : Arrays.asList(joined.split(","));
	}
}
