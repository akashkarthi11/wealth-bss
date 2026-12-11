package com.wealth.bss.daoimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthUserEntity;
import com.wealth.bss.query.QueryConstants;

class WealthUserDaoImpleTest {

	@SuppressWarnings("unchecked")
	@Test
	void findByIdPassesTheIdAndReturnsTheEntity() {
		JdbcTemplate jdbc = mock(JdbcTemplate.class);
		WealthUserEntity row = new WealthUserEntity();
		row.setRole("user");
		when(jdbc.queryForObject(eq(QueryConstants.FIND_WEALTH_USER_BY_ID), any(RowMapper.class), eq("abc"))).thenReturn(row);
		PaginationDto dto = new PaginationDto();
		dto.setId("abc");
		assertEquals("user", new WealthUserDaoImple(jdbc).findById(dto).getRole());
	}

	@SuppressWarnings("unchecked")
	@Test
	void noRowReturnsNull() {
		JdbcTemplate jdbc = mock(JdbcTemplate.class);
		when(jdbc.queryForObject(eq(QueryConstants.FIND_WEALTH_USER_BY_ID), any(RowMapper.class), eq("abc")))
				.thenThrow(new EmptyResultDataAccessException(1));
		PaginationDto dto = new PaginationDto();
		dto.setId("abc");
		assertNull(new WealthUserDaoImple(jdbc).findById(dto));
	}

	@SuppressWarnings("unchecked")
	@Test
	void updateActiveSendsTheFlagAndTheIdAndEndsEverySession() {
		JdbcTemplate jdbc = mock(JdbcTemplate.class);
		WealthUserEntity row = new WealthUserEntity();
		row.setActive(Boolean.FALSE);
		when(jdbc.query(eq(QueryConstants.UPDATE_USER_ACTIVE), any(RowMapper.class), eq(false), eq("abc"))).thenReturn(List.of(row));
		WealthUserEntity change = new WealthUserEntity();
		change.setId("abc");
		change.setActive(Boolean.FALSE);
		assertEquals(Boolean.FALSE, new WealthUserDaoImple(jdbc).updateActive(change).getActive());
		assertEquals(true, QueryConstants.UPDATE_USER_ACTIVE.contains("SESSION_VERSION = SESSION_VERSION + 1"));
	}

	@Test
	void queryNeverSelectsThePasswordHash() {
		assertEquals(false, QueryConstants.FIND_WEALTH_USER_BY_ID.toUpperCase().contains("PASSWORD"));
	}
}
