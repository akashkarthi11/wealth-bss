package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthDiscover2Dao;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.common.model.entity.WealthDiscover2StockEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.model.dto.discover2.Discover2ListDto;
import com.wealth.common.model.dto.discover2.Discover2TopDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class Discover2ServiceImpleTest {

	private static final String USER = "11111111-1111-1111-1111-111111111111";

	private IfRequestContextService context;
	private IfWealthDiscover2Dao dao;
	private IfWealthConnectionDao connectionDao;
	private Discover2ServiceImple service;
	private String previousUser;

	@org.junit.jupiter.api.AfterEach
	void clearTheSignedInUser() {
		com.wealth.common.utils.generic.RequestHeaderUtil.clear();
	}

	@BeforeEach
	void setUp() {
		context = mock(IfRequestContextService.class);
		dao = mock(IfWealthDiscover2Dao.class);
		connectionDao = mock(IfWealthConnectionDao.class);
		service = new Discover2ServiceImple(context, dao, connectionDao);
		previousUser = RequestHeaderUtil.getUserId();
		RequestHeaderUtil.setUserId(USER);
		when(connectionDao.findAll()).thenReturn(List.of());
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.setUserId(previousUser);
	}

	@Test
	void theListNeedsTheMenuAndShowsTheRankedSharesWithTheCallersFit() {
		Map<String, Object> done = new HashMap<>();
		done.put("ID", "scan-1");
		done.put("STATUS", "done");
		done.put("NOTE", "1 shares ranked from 4 researched.");
		done.put("FINISHED_AT", Timestamp.from(Instant.parse("2026-12-11T10:00:00Z")));
		done.put("TOP", "[{\"ticker\":\"AAA\",\"rank\":1,\"name\":\"AAA Ltd\",\"sector\":\"Capital Goods\",\"price\":100,\"thesis\":\"t\",\"financialEvidence\":[\"e1\"],\"risks\":[\"r1\"],"
				+ "\"notAvailable\":[\"ROCE\"],\"scenario\":{\"bear\":\"b\",\"base\":\"m\",\"bull\":\"u\",\"assumptions\":\"a\",\"illustrative\":true},\"fairValue\":null,\"entryPrice\":null,\"score\":71.5,"
				+ "\"notes\":{\"growth\":{\"available\":true,\"score\":8,\"finding\":\"f\",\"concern\":\"c\"},\"volume\":{\"available\":false,\"score\":0,\"finding\":\"Not available\"}}}]");
		when(dao.findOpenScan()).thenReturn(null);
		when(dao.findLatestScan()).thenReturn(done);
		when(dao.findLatestDoneScan()).thenReturn(done);
		when(dao.countByStatus()).thenReturn(Map.of("listed", 700, "researched", 4, "shortlisted", 2));
		when(dao.isHeld(USER, "AAA")).thenReturn(true);
		when(dao.countSameIndustryHeld(USER, "Capital Goods", "AAA")).thenReturn(2);
		WealthDiscover2StockEntity s = new WealthDiscover2StockEntity();
		s.setSymbol("AAA");
		s.setStatus("researched");
		when(dao.findShortlist()).thenReturn(List.of(s));

		Discover2ListDto list = service.list();

		verify(context).requireMenu(WealthServiceConstants.MENU_DISCOVER2);
		assertEquals(706, list.getUniverse());
		assertEquals(4, list.getResearched());
		assertEquals(6, list.getShortlisted());
		assertFalse(list.isAgentReady());
		assertEquals("done", list.getStatus());
		assertEquals(1, list.getTop().size());
		Discover2TopDto top = list.getTop().get(0);
		assertEquals("AAA", top.getSymbol());
		assertTrue(top.isHeld());
		assertEquals(2, top.getSameSectorHeld());
		assertNull(top.getFairValue(), "no fair value is shown unless one was worked out");
		assertNull(top.getEntryPrice());
		assertEquals(2, top.getNotes().size());
		assertEquals(Integer.valueOf(8), top.getNotes().get(0).getScore());
		assertNull(top.getNotes().get(1).getScore(), "a role with no figures shows no score");
		assertEquals("Growth scanner", top.getNotes().get(0).getLabel());
		assertEquals(1, list.getShortlist().size());
	}

	@Test
	void withNoScanTheScreenSaysSo() {
		when(dao.countByStatus()).thenReturn(Map.of());
		when(dao.findOpenScan()).thenReturn(null);
		when(dao.findLatestScan()).thenReturn(null);
		when(dao.findLatestDoneScan()).thenReturn(null);
		Discover2ListDto list = service.list();
		assertEquals("none", list.getStatus());
		assertEquals(0, list.getTop().size());
		assertEquals("The first scan has not started yet.", list.getNote());
		verify(context).requireMenu(anyString());
	}

	@Test
	void theSettingsAreForTheEnvironmentMenuAndShowTheDefaultOrTheSavedSize() {
		when(dao.findSetting("shortlist_size")).thenReturn(null);
		com.wealth.common.model.dto.discover2.Discover2SettingsDto none = service.settingsGet();
		verify(context).requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		assertEquals(30, none.getShortlistSize());
		assertEquals(5, none.getMinShortlistSize());
		assertEquals(100, none.getMaxShortlistSize());
		assertFalse(none.isCustomised());
		when(dao.findSetting("shortlist_size")).thenReturn(50);
		com.wealth.common.model.dto.discover2.Discover2SettingsDto saved = service.settingsGet();
		assertEquals(50, saved.getShortlistSize());
		assertTrue(saved.isCustomised());
	}

	@Test
	void aValidSizeIsSavedAndInvalidOnesAreRefused() {
		com.wealth.common.model.dto.discover2.Discover2SettingsRequestDto request = new com.wealth.common.model.dto.discover2.Discover2SettingsRequestDto();
		request.setShortlistSize(60);
		service.settingsUpdate(request);
		verify(dao).saveSetting("shortlist_size", 60);
		for (int bad : new int[] { 4, 101, 0, -3 }) {
			request.setShortlistSize(bad);
			org.junit.jupiter.api.Assertions.assertThrows(com.wealth.common.generic.KarthiException.class, () -> service.settingsUpdate(request));
		}
		org.junit.jupiter.api.Assertions.assertThrows(com.wealth.common.generic.KarthiException.class, () -> service.settingsUpdate(null));
		verify(dao, org.mockito.Mockito.times(1)).saveSetting(anyString(), org.mockito.ArgumentMatchers.anyInt());
		request.setShortlistSize(5);
		service.settingsUpdate(request);
		request.setShortlistSize(100);
		service.settingsUpdate(request);
		verify(dao).saveSetting("shortlist_size", 5);
		verify(dao).saveSetting("shortlist_size", 100);
	}

	@Test
	void resetDeletesTheSavedSize() {
		service.settingsReset();
		verify(dao).deleteSetting("shortlist_size");
	}

	@Test
	void aCallerWithoutTheEnvironmentMenuCannotReadOrChangeTheSetting() {
		org.mockito.Mockito.doThrow(new com.wealth.common.generic.KarthiException(com.wealth.common.generic.BaseError.INVALID_REQUEST)).when(context).requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		com.wealth.common.model.dto.discover2.Discover2SettingsRequestDto request = new com.wealth.common.model.dto.discover2.Discover2SettingsRequestDto();
		request.setShortlistSize(40);
		org.junit.jupiter.api.Assertions.assertThrows(com.wealth.common.generic.KarthiException.class, () -> service.settingsGet());
		org.junit.jupiter.api.Assertions.assertThrows(com.wealth.common.generic.KarthiException.class, () -> service.settingsUpdate(request));
		org.junit.jupiter.api.Assertions.assertThrows(com.wealth.common.generic.KarthiException.class, () -> service.settingsReset());
		verify(dao, org.mockito.Mockito.never()).saveSetting(anyString(), org.mockito.ArgumentMatchers.anyInt());
		verify(dao, org.mockito.Mockito.never()).deleteSetting(anyString());
	}
}
