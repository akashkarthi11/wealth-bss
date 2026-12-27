package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthInterestDao;
import com.wealth.bss.common.model.dao.IfWealthMenuDao;
import com.wealth.bss.common.model.dao.IfWealthUserDao;
import com.wealth.bss.common.model.entity.WealthMenuEntity;
import com.wealth.bss.common.utils.security.LoginRateLimiter;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.open.OpenBankRateDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class OpenServiceImpleTest {

	private IfWealthUserDao users;
	private IfWealthMenuDao menus;
	private IfWealthInterestDao interest;
	private LoginRateLimiter limiter;
	private OpenServiceImple service;

	@BeforeEach
	void setUp() {
		users = mock(IfWealthUserDao.class);
		menus = mock(IfWealthMenuDao.class);
		interest = mock(IfWealthInterestDao.class);
		limiter = mock(LoginRateLimiter.class);
		service = new OpenServiceImple(users, menus, interest, limiter);
		RequestHeaderUtil.setIp("203.0.113.5");
		when(limiter.attempt(eq("openview:203.0.113.5"), anyLong(), anyLong())).thenReturn(true);
		when(menus.findAll()).thenReturn(List.of(menu("overview", true), menu("banks", true), menu("bank-rates", true), menu("tax", true)));
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static WealthMenuEntity menu(String key, boolean active) {
		WealthMenuEntity entry = new WealthMenuEntity();
		entry.setMenuKey(key);
		entry.setLabel("Name of " + key);
		entry.setRoute("/open/" + key);
		entry.setActive(active);
		return entry;
	}

	private void given(String csv) {
		when(users.findMenusByRole(argThat(p -> p != null && "blog".equals(p.getSearchText())))).thenReturn(csv);
	}

	@Test
	void aPrivateMenuGivenToTheRoleByMistakeIsNeverListed() {
		given("overview,banks,bank-rates,tax");

		var list = service.menu();

		assertEquals(1, list.size());
		assertEquals("bank-rates", list.get(0).getKey());
		assertEquals("Name of bank-rates", list.get(0).getLabel());
		assertEquals("/open/bank-rates", list.get(0).getPath());
	}

	@Test
	void aRoleWithNothingSavedOrAMenuTurnedOffListsNothing() {
		given(null);
		assertTrue(service.menu().isEmpty());
		given("");
		assertTrue(service.menu().isEmpty());
		given("bank-rates");
		when(menus.findAll()).thenReturn(List.of(menu("bank-rates", false)));
		assertTrue(service.menu().isEmpty());
	}

	@Test
	void theRatesAreGivenOnlyWhileTheMenuIsGivenToTheRole() {
		List<OpenBankRateDto> rates = List.of(new OpenBankRateDto());
		when(interest.findOpenPageRates()).thenReturn(rates);
		given("bank-rates");
		assertEquals(rates, service.bankRates());
		given("banks");
		assertThrows(KarthiException.class, () -> service.bankRates());
	}

	@Test
	void tooManyCallsFromOneAddressAreRefusedBeforeTheDatabase() {
		when(limiter.attempt(any(), anyLong(), anyLong())).thenReturn(false);

		assertThrows(KarthiException.class, () -> service.menu());
		assertThrows(KarthiException.class, () -> service.bankRates());
		verifyNoInteractions(users, menus, interest);
	}

	/** The crypto tax report needs no data from the server: only its menu is public. */
	@Test
	void theVdaReportCanBeGivenToTheBlog() {
		given("bank-rates,vda-report");
		when(menus.findAll()).thenReturn(List.of(menu("bank-rates", true), menu("vda-report", true), menu("tax", true)));
		assertEquals(List.of("bank-rates", "vda-report"), service.menu().stream().map(m -> m.getKey()).toList());
	}
}
