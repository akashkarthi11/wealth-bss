package com.wealth.bss.daoimplement;

import java.util.List;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthMoviePartyDao;
import com.wealth.bss.common.model.entity.WealthMoviePartyEntity;
import com.wealth.bss.common.model.entity.WealthMoviePartyMemberEntity;
import com.wealth.bss.query.MoviePartyQueryConstants;

@Repository
public class WealthMoviePartyDaoImple extends WealthBaseDaoImple implements IfWealthMoviePartyDao {

	public WealthMoviePartyDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public WealthMoviePartyEntity findParty(String partyId) {
		List<WealthMoviePartyEntity> rows = jdbcTemplate.query(MoviePartyQueryConstants.FIND_PARTY, new BeanPropertyRowMapper<>(WealthMoviePartyEntity.class), partyId);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	public List<WealthMoviePartyEntity> findOpenForUser(String userId) {
		return jdbcTemplate.query(MoviePartyQueryConstants.FIND_OPEN_FOR_USER, new BeanPropertyRowMapper<>(WealthMoviePartyEntity.class), userId, userId);
	}

	@Override
	public List<WealthMoviePartyMemberEntity> members(String partyId) {
		return jdbcTemplate.query(MoviePartyQueryConstants.MEMBERS, new BeanPropertyRowMapper<>(WealthMoviePartyMemberEntity.class), partyId);
	}

	@Override
	@Transactional
	public String create(String movieId, String hostId) {
		setActor((String) null);
		return jdbcTemplate.queryForObject(MoviePartyQueryConstants.CREATE, String.class, movieId, hostId);
	}

	@Override
	@Transactional
	public void addMember(String partyId, String userId) {
		setActor((String) null);
		jdbcTemplate.update(MoviePartyQueryConstants.ADD_MEMBER, partyId, userId);
	}

	@Override
	@Transactional
	public void markJoined(String partyId, String userId) {
		setActor((String) null);
		jdbcTemplate.update(MoviePartyQueryConstants.MARK_JOINED, partyId, userId);
	}

	@Override
	@Transactional
	public boolean close(String partyId) {
		setActor((String) null);
		return jdbcTemplate.update(MoviePartyQueryConstants.CLOSE, partyId) > 0;
	}

	@Override
	@Transactional
	public void closeOpenOfHost(String hostId) {
		setActor((String) null);
		jdbcTemplate.update(MoviePartyQueryConstants.CLOSE_OPEN_OF_HOST, hostId);
	}
}
