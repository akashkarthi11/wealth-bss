package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthPeopleDao;
import com.wealth.bss.common.model.entity.WealthPersonEntity;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.people.PersonSaveRequestDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// The mobile number and the email of a person: cleaned, checked, stored, and an empty text clears them.
class PeopleContactSaveTest {

	private static final String USER = "2a7014a8-9cf0-4d39-bed2-c83a83eddf0c";
	private static final String P1 = "11111111-1111-4111-8111-111111111111";

	private IfWealthPeopleDao dao;
	private PeopleServiceImple service;

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthPeopleDao.class);
		service = new PeopleServiceImple(dao, mock(IfNexusReadService.class), Clock.fixed(Instant.parse("2026-12-06T10:00:00Z"), ZoneOffset.UTC));
		RequestHeaderUtil.setUserId(USER);
		WealthPersonEntity found = new WealthPersonEntity();
		found.setId(P1);
		found.setName("Arun S");
		found.setStatus("open");
		when(dao.findPerson(USER, P1)).thenReturn(found);
		when(dao.updatePerson(eq(USER), eq(P1), any(), any(), any())).thenReturn(true);
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private PersonSaveRequestDto edit() {
		PersonSaveRequestDto request = new PersonSaveRequestDto();
		request.setPersonId(P1);
		return request;
	}

	@Test
	@SuppressWarnings("unchecked")
	void theMobileIsCleanedAndTheEmailIsLowerCased() {
		PersonSaveRequestDto request = edit();
		request.setMobile("+91 98765-43210");
		request.setEmail("  Arun.S@Example.COM ");

		service.savePerson(request);

		ArgumentCaptor<WealthPersonEntity> values = ArgumentCaptor.forClass(WealthPersonEntity.class);
		ArgumentCaptor<Set<String>> changed = ArgumentCaptor.forClass(Set.class);
		verify(dao).updatePerson(eq(USER), eq(P1), changed.capture(), values.capture(), any());
		assertEquals("+919876543210", values.getValue().getMobile());
		assertEquals("arun.s@example.com", values.getValue().getEmail());
		assertTrue(changed.getValue().contains("mobile") && changed.getValue().contains("email"));
	}

	@Test
	void anEmptyTextClearsThem() {
		PersonSaveRequestDto request = edit();
		request.setMobile("  ");
		request.setEmail("");

		service.savePerson(request);

		ArgumentCaptor<WealthPersonEntity> values = ArgumentCaptor.forClass(WealthPersonEntity.class);
		verify(dao).updatePerson(eq(USER), eq(P1), any(), values.capture(), any());
		assertNull(values.getValue().getMobile());
		assertNull(values.getValue().getEmail());
	}

	@Test
	void aBadMobileOrEmailIsRefusedAndNothingIsStored() {
		for (String mobile : new String[] { "12345", "98765abc10", "+1234567890123456", "++919876543210" }) {
			PersonSaveRequestDto request = edit();
			request.setMobile(mobile);
			assertEquals("611", assertThrows(KarthiException.class, () -> service.savePerson(request)).getMessage(), mobile);
		}
		for (String email : new String[] { "nobody", "a@b", "a b@example.com", "@example.com", "a@@example.com" }) {
			PersonSaveRequestDto request = edit();
			request.setEmail(email);
			assertEquals("611", assertThrows(KarthiException.class, () -> service.savePerson(request)).getMessage(), email);
		}
		verify(dao, never()).updatePerson(any(), any(), any(), any(), any());
	}
}
