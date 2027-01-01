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
			rs.getLong("RUN_SECONDS"), rs.getLong("SILENT_SECONDS"));

	public WealthRenderCloudDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public Cloud find(String userId) {
		return jdbcTemplate.query(RenderCloudQueryConstants.FIND, CLOUD, userId).stream().findFirst().orElse(null);
	}

	@Override
	public List<Cloud> findAll() {
		return jdbcTemplate.query(RenderCloudQueryConstants.FIND_ALL, CLOUD);
	}

	@Override
	public void save(String userId, String account, String keyEnc, String hint, int hoursMax, boolean video) {
		jdbcTemplate.update(RenderCloudQueryConstants.SAVE, userId, account, keyEnc, hint, hoursMax, video);
	}

	@Override
	public boolean saveSettings(String userId, int hoursMax, boolean video) {
		return jdbcTemplate.update(RenderCloudQueryConstants.SAVE_SETTINGS, hoursMax, video, userId) == 1;
	}

	@Override
	public void saveState(String id, String state, String note) {
		jdbcTemplate.update(RenderCloudQueryConstants.SAVE_STATE, state, note, id);
	}

	@Override
	public void saveLaptop(String id, String laptopId) {
		jdbcTemplate.update(RenderCloudQueryConstants.SAVE_LAPTOP, laptopId, id);
	}

	@Override
	public boolean delete(String userId) {
		return jdbcTemplate.update(RenderCloudQueryConstants.DELETE, userId) == 1;
	}

	@Override
	public boolean openRun(String id, String why) {
		return jdbcTemplate.update(RenderCloudQueryConstants.OPEN_RUN, id, why) == 1;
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
	public boolean newKey(String userId, String laptopId, String keyHash, String hint) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(RenderCloudQueryConstants.NEW_KEY, keyHash, hint, laptopId, userId) == 1;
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
}
