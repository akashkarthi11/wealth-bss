package com.wealth.bss.daoimplement;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthAiKeyDao;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.AiKeyQueryConstants;
import com.wealth.common.model.dto.videoideas.AiKeyCallDto;
import com.wealth.common.model.dto.videoideas.AiKeyDto;

@Repository
public class WealthAiKeyDaoImple extends WealthBaseDaoImple implements IfWealthAiKeyDao {

	public WealthAiKeyDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<AiKeyDto> findByUser(String userId, Instant todayStart) {
		return jdbcTemplate.query(AiKeyQueryConstants.FIND_BY_USER, (rs, n) -> {
			AiKeyDto key = new AiKeyDto();
			key.setId(rs.getString("ID"));
			key.setName(rs.getString("NAME"));
			key.setHint(rs.getString("KEY_HINT"));
			key.setChannelIds(ids(rs.getString("CHANNEL_IDS")));
			key.setCreatedAt(rs.getString("CREATED_AT"));
			key.setLastUsedAt(rs.getString("LAST_USED_AT"));
			key.setRevokedAt(rs.getString("REVOKED_AT"));
			key.setCut(key.getRevokedAt() != null);
			key.setCallsToday(rs.getInt("CALLS_TODAY"));
			return key;
		}, Timestamp.from(todayStart), userId);
	}

	@Override
	@Transactional
	public String insert(String userId, String name, String keyHash, String hint, List<String> channelIds) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.queryForObject(AiKeyQueryConstants.INSERT, String.class, userId, name, keyHash, hint, channelIds == null || channelIds.isEmpty() ? null : "{" + String.join(",", channelIds) + "}");
	}

	@Override
	@Transactional
	public boolean revoke(String userId, String id) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(AiKeyQueryConstants.REVOKE, id, userId) == 1;
	}

	@Override
	@Transactional
	public boolean remove(String userId, String id) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(AiKeyQueryConstants.REMOVE, id, userId) == 1;
	}

	@Override
	public Key findByHash(String keyHash) {
		return jdbcTemplate.query(AiKeyQueryConstants.FIND_BY_HASH, (rs, n) -> new Key(rs.getString("ID"), rs.getString("USER_ID"), rs.getString("NAME"), rs.getBoolean("ALL_CHANNELS"),
				ids(rs.getString("CHANNEL_IDS")), rs.getBoolean("CUT"), rs.getBoolean("USER_ACTIVE"), rs.getString("USER_ROLE")), keyHash).stream().findFirst().orElse(null);
	}

	// An AI call carries no signed-in user: the write is recorded as the system's.
	@Override
	@Transactional
	public void touch(String id) {
		setActor(WealthServiceConstants.ACTOR_CRON);
		jdbcTemplate.update(AiKeyQueryConstants.TOUCH, id);
	}

	@Override
	public void insertCall(String keyId, String channelId, String ideaId, String call, boolean ok, String note) {
		jdbcTemplate.update(AiKeyQueryConstants.INSERT_CALL, keyId, channelId, ideaId, call, ok, note == null ? "" : note);
	}

	@Override
	public List<AiKeyCallDto> findCalls(String userId, String keyId) {
		String key = keyId == null ? "" : keyId;
		return jdbcTemplate.query(AiKeyQueryConstants.FIND_CALLS, (rs, n) -> {
			AiKeyCallDto call = new AiKeyCallDto();
			call.setId(rs.getString("ID"));
			call.setKeyId(rs.getString("KEY_ID"));
			call.setKeyName(rs.getString("KEY_NAME"));
			call.setChannelId(rs.getString("CHANNEL_ID"));
			call.setChannelName(rs.getString("CHANNEL_NAME"));
			call.setIdeaId(rs.getString("IDEA_ID"));
			call.setCall(rs.getString("CALL"));
			call.setOk(rs.getBoolean("OK"));
			call.setNote(rs.getString("NOTE"));
			call.setCalledAt(rs.getString("CALLED_AT"));
			return call;
		}, userId, key, key);
	}

	@Override
	public int countCalls(String keyId, String call, Instant since) {
		Integer count = jdbcTemplate.queryForObject(AiKeyQueryConstants.COUNT_CALLS, Integer.class, keyId, call, Timestamp.from(since));
		return count == null ? 0 : count;
	}

	@Override
	public int deleteCallsBefore(Instant before) {
		return jdbcTemplate.update(AiKeyQueryConstants.DELETE_CALLS_BEFORE, Timestamp.from(before));
	}

	// "id,id" as a list; nothing = empty.
	static List<String> ids(String joined) {
		List<String> ids = new ArrayList<>();
		for (String part : joined == null ? new String[0] : joined.split(",")) {
			if (!part.isBlank()) {
				ids.add(part.trim());
			}
		}
		return ids;
	}
}
