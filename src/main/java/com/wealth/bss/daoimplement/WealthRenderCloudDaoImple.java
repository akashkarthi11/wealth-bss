package com.wealth.bss.daoimplement;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import com.wealth.bss.common.model.dao.IfWealthRenderCloudDao;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.RenderCloudQueryConstants;

@Repository
public class WealthRenderCloudDaoImple extends WealthBaseDaoImple implements IfWealthRenderCloudDao {

	private static final RowMapper<Cloud> CLOUD = (rs, n) -> new Cloud(rs.getString("ID"), rs.getString("USER_ID"), rs.getString("ACCOUNT"), rs.getString("KEY_ENC"), rs.getString("KEY_HINT"),
			rs.getInt("HOURS_MAX"), rs.getBoolean("VIDEO"), rs.getString("STATE"), rs.getString("NOTE"), rs.getString("LAPTOP_ID"), rs.getString("CREATED_AT"), rs.getLong("USED_MINUTES"),
			rs.getLong("RUN_SECONDS"), rs.getLong("SILENT_SECONDS"), rs.getString("PERSON"), rs.getString("PROVIDER"), rs.getInt("MONEY_MAX"), rs.getLong("MONTH_MINUTES"));

	public WealthRenderCloudDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<Cloud> findByUser(String userId) {
		return jdbcTemplate.query(RenderCloudQueryConstants.FIND_BY_USER, CLOUD, userId);
	}

	@Override
	public Cloud findOne(String userId, String id) {
		return jdbcTemplate.query(RenderCloudQueryConstants.FIND_ONE, CLOUD, userId, id).stream().findFirst().orElse(null);
	}

	@Override
	public List<Cloud> findAll() {
		return jdbcTemplate.query(RenderCloudQueryConstants.FIND_ALL, CLOUD);
	}

	@Override
	public void insert(String userId, String account, String keyEnc, String hint, int hoursMax, boolean video, String person) {
		jdbcTemplate.update(RenderCloudQueryConstants.INSERT, userId, account, keyEnc, hint, hoursMax, video, person);
	}

	@Override
	public boolean replace(String userId, String id, String account, String keyEnc, String hint, int hoursMax, boolean video, String person) {
		return jdbcTemplate.update(RenderCloudQueryConstants.REPLACE, account, keyEnc, hint, hoursMax, video, person, id, userId) == 1;
	}

	@Override
	public boolean saveSettings(String userId, String id, int hoursMax, boolean video, String person) {
		return jdbcTemplate.update(RenderCloudQueryConstants.SAVE_SETTINGS, hoursMax, video, person, id, userId) == 1;
	}

	@Override
	public List<Cloud> findModal(String userId) {
		return jdbcTemplate.query(RenderCloudQueryConstants.FIND_MODAL, CLOUD, userId);
	}

	@Override
	public void insertModal(String userId, String account, String keyEnc, String hint, int moneyMax, boolean video) {
		jdbcTemplate.update(RenderCloudQueryConstants.INSERT_MODAL, userId, account, keyEnc, hint, moneyMax, video);
	}

	@Override
	public boolean replaceModal(String userId, String id, String account, String keyEnc, String hint, int moneyMax, boolean video) {
		return jdbcTemplate.update(RenderCloudQueryConstants.REPLACE_MODAL, account, keyEnc, hint, moneyMax, video, id, userId) == 1;
	}

	@Override
	public boolean saveMoney(String userId, String id, int moneyMax, boolean video) {
		return jdbcTemplate.update(RenderCloudQueryConstants.SAVE_MONEY, moneyMax, video, id, userId) == 1;
	}

	@Override
	public void saveState(String id, String state, String note) {
		jdbcTemplate.update(RenderCloudQueryConstants.SAVE_STATE, state, note, id);
	}

	@Override
	public void saveAccount(String id, String account) {
		jdbcTemplate.update(RenderCloudQueryConstants.SAVE_ACCOUNT, account, id);
	}

	@Override
	public void saveLaptop(String id, String laptopId) {
		jdbcTemplate.update(RenderCloudQueryConstants.SAVE_LAPTOP, laptopId, id);
	}

	@Override
	public boolean delete(String userId, String id) {
		return jdbcTemplate.update(RenderCloudQueryConstants.DELETE, id, userId) == 1;
	}

	@Override
	public boolean openRun(String id, String why) {
		return jdbcTemplate.update(RenderCloudQueryConstants.OPEN_RUN, id, why) == 1;
	}

	@Override
	public boolean openRun(String id, String why, int costTimes) {
		return jdbcTemplate.update(RenderCloudQueryConstants.OPEN_RUN_TIMES, id, why, costTimes) == 1;
	}

	@Override
	public void closeRun(String id, String endedAs, String card) {
		jdbcTemplate.update(RenderCloudQueryConstants.CLOSE_RUN, endedAs, card, id);
	}

	@Override
	public Run lastRun(String id) {
		return jdbcTemplate.query(RenderCloudQueryConstants.LAST_RUN,
				(rs, n) -> new Run(rs.getString("STARTED_AT"), rs.getString("ENDED_AT"), rs.getString("WHY"), rs.getString("CARD"), rs.getString("ENDED_AS")), id).stream().findFirst().orElse(null);
	}

	@Override
	public int waiting(String userId) {
		Integer count = jdbcTemplate.queryForObject(RenderCloudQueryConstants.WAITING, Integer.class, userId);
		return count == null ? 0 : count;
	}

	@Override
	public int waitingFor(String userId, String laptopId) {
		Integer count = jdbcTemplate.queryForObject(RenderCloudQueryConstants.WAITING_FOR, Integer.class, userId, laptopId);
		return count == null ? 0 : count;
	}

	@Override
	public int shotsWaiting(String userId, String laptopId) {
		Integer count = jdbcTemplate.queryForObject(RenderCloudQueryConstants.SHOTS_WAITING, Integer.class, userId, laptopId);
		return count == null ? 0 : count;
	}

	@Override
	public int hardShotsWaiting(String userId) {
		Integer count = jdbcTemplate.queryForObject(RenderCloudQueryConstants.HARD_SHOTS_WAITING, Integer.class, userId);
		return count == null ? 0 : count;
	}

	@Override
	public boolean newKey(String userId, String laptopId, String name, String keyHash, String hint) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(RenderCloudQueryConstants.NEW_KEY, name, keyHash, hint, laptopId, userId) == 1;
	}

	@Override
	public String laptopHealth(String laptopId) {
		return jdbcTemplate.queryForList(RenderCloudQueryConstants.LAPTOP_HEALTH, String.class, laptopId).stream().findFirst().orElse("");
	}

	@Override
	public Work workingOn(String laptopId) {
		return jdbcTemplate.query(RenderCloudQueryConstants.WORKING_ON, (rs, n) -> new Work(rs.getString("TITLE"), rs.getInt("PART_NO"), rs.getInt("PARTS")), laptopId).stream().findFirst()
				.orElse(null);
	}

	@Override
	public int trialsWaiting(String userId) {
		Integer count = jdbcTemplate.queryForObject(RenderCloudQueryConstants.TRIALS_WAITING, Integer.class, userId);
		return count == null ? 0 : count;
	}

	@Override
	public void setDesign(String laptopId, boolean design) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		jdbcTemplate.update(RenderCloudQueryConstants.SET_DESIGN, design, laptopId);
	}

	@Override
	public boolean trialHeld(String laptopId) {
		Integer count = jdbcTemplate.queryForObject(RenderCloudQueryConstants.TRIAL_HELD, Integer.class, laptopId);
		return count != null && count > 0;
	}

	@Override
	public void closeHeldTrial(String laptopId, String note) {
		jdbcTemplate.update(RenderCloudQueryConstants.CLOSE_HELD_TRIAL, note, laptopId);
	}
}
