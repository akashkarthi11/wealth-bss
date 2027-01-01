package com.wealth.bss.daoimplement;

import java.util.Arrays;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.wealth.bss.common.model.dao.IfWealthCharacterDao;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.CharacterQueryConstants;

@Repository
public class WealthCharacterDaoImple extends WealthBaseDaoImple implements IfWealthCharacterDao {

	public WealthCharacterDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<Model> findModels(String userId) {
		return jdbcTemplate.query(CharacterQueryConstants.FIND_MODELS, (rs, n) -> new Model(rs.getString("CHARACTER_ID"), rs.getInt("FORM"), rs.getString("NAME"), rs.getInt("SIZE"),
				rs.getString("MADE_WITH"), rs.getString("CREDIT"), rs.getString("AT")), userId);
	}

	@Override
	public void startModel(String characterId, int form, String name, int size, String madeWith, String credit, byte[] bytes) {
		jdbcTemplate.update(CharacterQueryConstants.DELETE_MODEL, characterId, form);
		jdbcTemplate.update(CharacterQueryConstants.START_MODEL, characterId, form, name, size, madeWith, credit, bytes);
	}

	@Override
	public boolean addModelPart(String characterId, int form, int part, int size, long at, byte[] bytes) {
		return jdbcTemplate.update(CharacterQueryConstants.ADD_MODEL_PART, characterId, form, part, bytes, characterId, form, at, characterId, form, size) == 1;
	}

	@Override
	public boolean deleteModel(String characterId, int form) {
		return jdbcTemplate.update(CharacterQueryConstants.DELETE_MODEL, characterId, form) > 0;
	}

	@Override
	public boolean setModelMade(String characterId, int form, String madeWith, String credit) {
		return jdbcTemplate.update(CharacterQueryConstants.SET_MODEL_MADE, madeWith, credit, characterId, form) == 1;
	}

	@Override
	public byte[] modelPart(String characterId, int form, int part) {
		return jdbcTemplate.query(CharacterQueryConstants.MODEL_PART, (rs, n) -> rs.getBytes(1), characterId, form, part).stream().findFirst().orElse(null);
	}

	@Override
	public List<Motion> findMotions(String userId) {
		return jdbcTemplate.query(CharacterQueryConstants.FIND_MOTIONS, (rs, n) -> new Motion(rs.getString("ID"), rs.getString("NAME"), rs.getInt("SIZE")), userId);
	}

	@Override
	public void saveMotion(String userId, String name, int size, byte[] bytes) {
		jdbcTemplate.update(CharacterQueryConstants.SAVE_MOTION, userId, name, size, bytes);
	}

	@Override
	public boolean appendMotion(String userId, String name, int size, long at, byte[] bytes) {
		return jdbcTemplate.update(CharacterQueryConstants.APPEND_MOTION, bytes, userId, name, size, at) == 1;
	}

	@Override
	public boolean deleteMotion(String userId, String motionId) {
		return jdbcTemplate.update(CharacterQueryConstants.DELETE_MOTION, motionId, userId) == 1;
	}

	@Override
	public Piece readMotion(String userId, String motionId, long from, int length) {
		return jdbcTemplate.query(CharacterQueryConstants.READ_MOTION, (rs, n) -> new Piece("application/octet-stream", rs.getInt("SIZE"), rs.getBytes("PIECE")), from + 1, length, motionId, userId)
				.stream().findFirst().orElse(null);
	}

	@Override
	public List<Jobs> findJobs(String userId) {
		return jdbcTemplate.query(CharacterQueryConstants.FIND_JOBS, (rs, n) -> new Jobs(rs.getString("ID"), rs.getBoolean("CAN_RENDER"), rs.getBoolean("CAN_DESIGN")), userId);
	}

	@Override
	public boolean setJobs(String userId, String laptopId, boolean render, boolean design) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(CharacterQueryConstants.SET_JOBS, render, design, laptopId, userId) == 1;
	}

	@Override
	public List<Link> findChannels(String userId) {
		return jdbcTemplate.query(CharacterQueryConstants.FIND_CHANNELS, (rs, n) -> new Link(rs.getString("CHARACTER_ID"), rs.getString("CHANNEL_ID")), userId);
	}

	@Override
	public void setChannel(String userId, String characterId, String channelId, boolean on) {
		if (on) {
			jdbcTemplate.update(CharacterQueryConstants.ADD_CHANNEL, characterId, userId, channelId, userId);
		} else {
			jdbcTemplate.update(CharacterQueryConstants.REMOVE_CHANNEL, characterId, channelId, userId);
		}
	}

	@Override
	public List<Character> findCharacters(String userId) {
		return jdbcTemplate.query(CharacterQueryConstants.FIND_CHARACTERS, (rs, n) -> new Character(rs.getString("ID"), rs.getString("NAME"), rs.getString("DETAILS")), userId);
	}

	@Override
	public List<Version> findVersions(String userId) {
		return jdbcTemplate.query(CharacterQueryConstants.FIND_VERSIONS, (rs, n) -> new Version(rs.getString("CHARACTER_ID"), rs.getInt("VERSION"), rs.getString("STATE"), rs.getString("CHANGES"),
				rs.getString("NOTE"), rs.getString("PROGRESS"), rs.getString("LAPTOP"), rs.getString("AT")), userId);
	}

	@Override
	public List<FileInfo> findFiles(String userId) {
		return jdbcTemplate.query(CharacterQueryConstants.FIND_FILES,
				(rs, n) -> new FileInfo(rs.getString("CHARACTER_ID"), rs.getInt("VERSION"), rs.getString("KIND"), rs.getString("MIME"), rs.getInt("SIZE")), userId);
	}

	@Override
	public String insertCharacter(String userId, String name, String details, String laptopId) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.queryForObject(CharacterQueryConstants.INSERT_CHARACTER, String.class, userId, name, details, laptopId);
	}

	@Override
	public void updateDetails(String userId, String characterId, String details) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		jdbcTemplate.update(CharacterQueryConstants.UPDATE_DETAILS, details, characterId, userId);
	}

	@Override
	public void updateCharacter(String userId, String characterId, String name, String details) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		jdbcTemplate.update(CharacterQueryConstants.UPDATE_CHARACTER, name, details, characterId, userId);
	}

	@Override
	public boolean deleteReference(String userId, String characterId, String kind) {
		return jdbcTemplate.update(CharacterQueryConstants.DELETE_REFERENCE, characterId, kind, userId) > 0;
	}

	@Override
	public List<String> findAiOff(String userId) {
		return jdbcTemplate.queryForList(CharacterQueryConstants.FIND_AI_OFF, String.class, userId);
	}

	@Override
	public boolean saveForAi(String userId, String characterId, String kind, boolean on) {
		return jdbcTemplate.update(CharacterQueryConstants.SAVE_FOR_AI, on, characterId, kind, userId) > 0;
	}

	@Override
	public void insertVersion(String characterId, int version, String state, String changes) {
		jdbcTemplate.update(CharacterQueryConstants.INSERT_VERSION, characterId, version, state, changes);
	}

	@Override
	public boolean move(String userId, String characterId, int version, String from, String to) {
		return jdbcTemplate.update(CharacterQueryConstants.MOVE_VERSION, to, characterId, version, from, userId) == 1;
	}

	@Override
	public boolean takeBack(String userId, String characterId) {
		return jdbcTemplate.update(CharacterQueryConstants.TAKE_BACK, characterId, userId) > 0;
	}

	@Override
	public int release(String userId, String laptopId) {
		return jdbcTemplate.update(CharacterQueryConstants.RELEASE, laptopId, userId);
	}

	@Override
	public boolean delete(String userId, String characterId) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(CharacterQueryConstants.DELETE_CHARACTER, characterId, userId) == 1;
	}

	@Override
	public String claim(String userId, String laptopId) {
		return jdbcTemplate.queryForList(CharacterQueryConstants.CLAIM, String.class, laptopId, userId, laptopId, laptopId).stream().findFirst().orElse(null);
	}

	@Override
	public boolean holds(String characterId, int version, String laptopId) {
		Integer count = jdbcTemplate.queryForObject(CharacterQueryConstants.HOLDS, Integer.class, characterId, version, laptopId);
		return count != null && count == 1;
	}

	@Override
	public void progress(String characterId, int version, String laptopId, String text) {
		jdbcTemplate.update(CharacterQueryConstants.PROGRESS, text, characterId, version, laptopId);
	}

	@Override
	public boolean finish(String characterId, int version, String laptopId, String note) {
		return jdbcTemplate.update(CharacterQueryConstants.FINISH, note, characterId, version, laptopId) == 1;
	}

	@Override
	public void saveFile(String characterId, int version, String kind, String mime, byte[] bytes) {
		jdbcTemplate.update(CharacterQueryConstants.SAVE_FILE, characterId, version, kind, mime, bytes);
	}

	@Override
	public boolean appendFile(String characterId, int version, String kind, long at, byte[] bytes) {
		return jdbcTemplate.update(CharacterQueryConstants.APPEND_FILE, bytes, characterId, version, kind, at) == 1;
	}

	@Override
	public long fileSize(String characterId, int version, String kind) {
		Long size = jdbcTemplate.queryForObject(CharacterQueryConstants.FILE_SIZE, Long.class, characterId, version, kind);
		return size == null ? 0 : size;
	}

	@Override
	public Piece readFile(String userId, String characterId, int version, String kind, long from, int length) {
		return jdbcTemplate.query(CharacterQueryConstants.READ_FILE, (rs, n) -> new Piece(rs.getString("MIME"), rs.getInt("SIZE"), rs.getBytes("PIECE")),
				from + 1, length, characterId, version, kind, userId).stream().findFirst().orElse(null);
	}

	@Override
	public List<Trial> findTrials(String userId) {
		return jdbcTemplate.query(CharacterQueryConstants.FIND_TRIALS, (rs, n) -> {
			String clips = rs.getString("CLIPS");
			return new Trial(rs.getString("CHARACTER_ID"), rs.getString("STATE"), rs.getString("PROGRESS"), rs.getString("NOTE"), rs.getString("RESULT"), rs.getString("LAPTOP"), rs.getString("AT"),
					clips == null || clips.isEmpty() ? List.of() : Arrays.stream(clips.split(",")).map(Integer::valueOf).toList());
		}, userId);
	}

	@Override
	public boolean startTrial(String userId, String characterId) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		jdbcTemplate.update(CharacterQueryConstants.DROP_TRIAL_CLIPS, characterId, userId);
		return jdbcTemplate.update(CharacterQueryConstants.START_TRIAL, characterId, userId) == 1;
	}

	@Override
	public boolean dropTrial(String userId, String characterId) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(CharacterQueryConstants.DROP_TRIAL, characterId, userId) == 1;
	}

	@Override
	public String claimTrial(String userId, String laptopId) {
		return jdbcTemplate.queryForList(CharacterQueryConstants.CLAIM_TRIAL, String.class, laptopId, userId, laptopId).stream().findFirst().orElse(null);
	}

	@Override
	public boolean holdsTrial(String characterId, String laptopId) {
		Long count = jdbcTemplate.queryForObject(CharacterQueryConstants.HOLDS_TRIAL, Long.class, characterId, laptopId);
		return count != null && count > 0;
	}

	@Override
	public void trialProgress(String characterId, String laptopId, String progress) {
		jdbcTemplate.update(CharacterQueryConstants.TRIAL_PROGRESS, progress, characterId, laptopId);
	}

	@Override
	public boolean finishTrial(String characterId, String laptopId, String state, String note, String result) {
		return jdbcTemplate.update(CharacterQueryConstants.FINISH_TRIAL, state, note, result, characterId, laptopId) == 1;
	}

	@Override
	public boolean claimServiceTrial(String userId, String characterId, String progress) {
		return jdbcTemplate.update(CharacterQueryConstants.CLAIM_SERVICE_TRIAL, progress, characterId, userId) == 1;
	}

	@Override
	public void serviceTrialProgress(String characterId, String progress) {
		jdbcTemplate.update(CharacterQueryConstants.SERVICE_TRIAL_PROGRESS, progress, characterId);
	}

	@Override
	public boolean finishServiceTrial(String characterId, String state, String note, String result) {
		return jdbcTemplate.update(CharacterQueryConstants.FINISH_SERVICE_TRIAL, state, note, result, characterId) == 1;
	}

	@Override
	public void saveTrialClip(String characterId, int n, byte[] bytes) {
		jdbcTemplate.update(CharacterQueryConstants.SAVE_TRIAL_CLIP, characterId, n, bytes);
	}

	@Override
	public boolean appendTrialClip(String characterId, int n, long at, byte[] bytes) {
		return jdbcTemplate.update(CharacterQueryConstants.APPEND_TRIAL_CLIP, bytes, characterId, n, at) == 1;
	}

	@Override
	public long trialClipSize(String characterId, int n) {
		Long size = jdbcTemplate.queryForObject(CharacterQueryConstants.TRIAL_CLIP_SIZE, Long.class, characterId, n);
		return size == null ? 0 : size;
	}

	@Override
	public Piece readTrialClip(String userId, String characterId, int n, long from, int length) {
		return jdbcTemplate.query(CharacterQueryConstants.READ_TRIAL_CLIP, (rs, row) -> new Piece(rs.getString("MIME"), rs.getInt("SIZE"), rs.getBytes("PIECE")),
				from + 1, length, characterId, n, userId).stream().findFirst().orElse(null);
	}

}
