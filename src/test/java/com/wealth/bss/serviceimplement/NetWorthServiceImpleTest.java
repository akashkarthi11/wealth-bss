package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.Date;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthNetWorthDao;
import com.wealth.bss.common.model.entity.WealthNetWorthSnapshotEntity;
import com.wealth.bss.serviceinterface.IfAccountsService;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.account.AccountTotalsDto;
import com.wealth.common.model.dto.account.AccountsOverviewDto;
import com.wealth.common.model.dto.account.NetWorthHistoryDto;
import com.wealth.common.model.dto.account.NetWorthHistoryRequestDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class NetWorthServiceImpleTest {

	private static final String USER_ID = "11111111-1111-1111-1111-111111111111";

	private IfWealthNetWorthDao dao;
	private IfAccountsService accounts;
	private NetWorthServiceImple service;

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthNetWorthDao.class);
		accounts = mock(IfAccountsService.class);
		service = new NetWorthServiceImple(dao, accounts);
		RequestHeaderUtil.setUserId(USER_ID);
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static NetWorthHistoryRequestDto range(String value) {
		NetWorthHistoryRequestDto request = new NetWorthHistoryRequestDto();
		request.setRange(value);
		return request;
	}

	private static WealthNetWorthSnapshotEntity row(String day, String netWorth) {
		WealthNetWorthSnapshotEntity row = new WealthNetWorthSnapshotEntity();
		row.setSnapDate(Date.valueOf(day));
		row.setCasa(new BigDecimal(netWorth));
		row.setInvestment(BigDecimal.ZERO);
		row.setLiability(BigDecimal.ZERO);
		row.setNetWorth(new BigDecimal(netWorth));
		row.setSource("nightly");
		return row;
	}

	@Test
	void historyReadsTheCallersDaysFromTheRange() {
		when(dao.findByUser(eq(USER_ID), any(Date.class))).thenReturn(List.of(row("2026-12-01", "100"), row("2026-12-02", "150")));
		NetWorthHistoryDto result = service.history(range("1M"));
		assertEquals(2, result.getPoints().size());
		assertEquals("2026-12-01", result.getPoints().get(0).getDate());
		assertEquals(new BigDecimal("150"), result.getPoints().get(1).getNetWorth());
	}

	@Test
	void allReadsEveryDay() {
		when(dao.findByUser(eq(USER_ID), isNull())).thenReturn(new ArrayList<>());
		assertEquals(0, service.history(range("ALL")).getPoints().size());
	}

	@Test
	void anUnknownRangeIsRefusedBeforeTheDatabase() {
		assertThrows(KarthiException.class, () -> service.history(range("2W")));
		assertThrows(KarthiException.class, () -> service.history(null));
		verify(dao, never()).findByUser(any(), any());
	}

	@Test
	void snapshotSavesEachUserAndSkipsOneThatFails() {
		when(dao.findUserIds()).thenReturn(List.of("a", "b"));
		AccountTotalsDto totals = new AccountTotalsDto();
		totals.setCasa(new BigDecimal("500"));
		totals.setInvestment(new BigDecimal("300"));
		totals.setLiability(new BigDecimal("100"));
		totals.setNetWorth(new BigDecimal("700"));
		AccountsOverviewDto overview = new AccountsOverviewDto();
		overview.setTotals(totals);
		overview.setBanks(new ArrayList<>());
		overview.setInvestmentAccounts(new ArrayList<>());
		when(accounts.overviewOf("a")).thenThrow(new IllegalStateException("boom"));
		when(accounts.overviewOf("b")).thenReturn(overview);
		assertEquals(1, service.snapshotAll());
		verify(dao).upsert(argThat((WealthNetWorthSnapshotEntity saved) -> "b".equals(saved.getUserId()) && new BigDecimal("700").equals(saved.getNetWorth())));
	}
}
