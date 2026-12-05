package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthPeopleDao;
import com.wealth.bss.config.BrevoMailClient;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfPeopleService;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.people.PeopleOverviewDto;
import com.wealth.common.model.dto.people.PersonDto;
import com.wealth.common.model.dto.people.ReminderSendRequestDto;
import com.wealth.common.model.dto.people.ReminderSendResultDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// Email reminders with the people list, the DAO and the sender mocked: who is asked, the one-a-day claim, and what a failed send gives back.
class PeopleReminderServiceImpleTest {

	private static final String USER = "2a7014a8-9cf0-4d39-bed2-c83a83eddf0c";
	private static final String P1 = "11111111-1111-4111-8111-111111111111";
	private static final String P2 = "22222222-2222-4222-8222-222222222222";
	private static final String P3 = "33333333-3333-4333-8333-333333333333";
	// 2026-12-06 10:00 UTC is 15:30 IST; the IST day began at 2026-12-05 18:30 UTC.
	private static final Timestamp DAY_START = Timestamp.from(Instant.parse("2026-12-05T18:30:00Z"));

	private IfPeopleService people;
	private IfWealthPeopleDao dao;
	private IfNexusReadService nexus;
	private BrevoMailClient mail;
	private PeopleReminderServiceImple service;

	@BeforeEach
	void setUp() {
		people = mock(IfPeopleService.class);
		dao = mock(IfWealthPeopleDao.class);
		nexus = mock(IfNexusReadService.class);
		mail = mock(BrevoMailClient.class);
		when(mail.isConfigured()).thenReturn(true);
		service = new PeopleReminderServiceImple(people, dao, nexus, mail, Clock.fixed(Instant.parse("2026-12-06T10:00:00Z"), ZoneOffset.UTC));
		RequestHeaderUtil.setUserId(USER);
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static PersonDto person(String id, String name, String owed, String email) {
		PersonDto p = new PersonDto();
		p.setId(id);
		p.setName(name);
		p.setStatus("open");
		p.setOwed(new BigDecimal(owed));
		p.setEmail(email);
		return p;
	}

	private void list(PersonDto... all) {
		PeopleOverviewDto overview = new PeopleOverviewDto();
		overview.getPeople().addAll(java.util.List.of(all));
		when(people.refresh()).thenReturn(overview);
	}

	@Test
	void nothingIsSentWhileNoSenderIsSet() {
		when(mail.isConfigured()).thenReturn(false);

		ReminderSendResultDto result = service.sendEmails(new ReminderSendRequestDto());

		assertFalse(result.isConfigured());
		assertEquals(0, result.getSent());
		verify(people, never()).refresh();
		verify(mail, never()).send(any(), any(), any(), any());
	}

	@Test
	void everyoneWhoOwesAndHasAnEmailGetsOneAndTheOthersAreSaid() {
		PersonDto owesNoMail = person(P2, "Beena", "100.00", null);
		PersonDto paid = person(P3, "Chitra", "0.00", "c@example.com");
		PersonDto arun = person(P1, "Arun S", "1500.5", "a@example.com");
		arun.setDueOn("2026-12-20");
		list(arun, owesNoMail, paid);
		when(dao.claimReminder(USER, P1, DAY_START)).thenReturn(true);
		when(mail.send(eq("a@example.com"), eq("Arun S"), anyString(), anyString())).thenReturn(true);

		ReminderSendResultDto result = service.sendEmails(null);

		assertTrue(result.isConfigured());
		assertEquals(1, result.getSent());
		assertEquals(2, result.getOutcomes().size(), "the one who owes nothing is not listed when everyone is asked");
		assertEquals("sent", result.getOutcomes().get(0).getStatus());
		assertEquals("no_email", result.getOutcomes().get(1).getStatus());
		ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
		verify(mail).send(eq("a@example.com"), eq("Arun S"), eq("Reminder: ₹1,500.50 is pending"), text.capture());
		assertTrue(text.getValue().contains("₹1,500.50"));
		assertTrue(text.getValue().contains("due 20 Dec 2026"));
		verify(nexus).evict("people", USER);
	}

	@Test
	void aPersonAlreadyRemindedTodayIsNotEmailedAgain() {
		list(person(P1, "Arun S", "50", "a@example.com"));
		when(dao.claimReminder(USER, P1, DAY_START)).thenReturn(false);

		ReminderSendResultDto result = service.sendEmails(null);

		assertEquals(0, result.getSent());
		assertEquals("already_today", result.getOutcomes().get(0).getStatus());
		verify(mail, never()).send(any(), any(), any(), any());
		verify(nexus, never()).evict(any(), any());
	}

	@Test
	void aFailedSendGivesTheDayBack() {
		PersonDto arun = person(P1, "Arun S", "50", "a@example.com");
		Timestamp before = Timestamp.from(Instant.parse("2026-12-01T05:00:00Z"));
		arun.setLastRemindedAt(before);
		list(arun);
		when(dao.claimReminder(USER, P1, DAY_START)).thenReturn(true);
		when(mail.send(any(), any(), any(), any())).thenReturn(false);

		ReminderSendResultDto result = service.sendEmails(null);

		assertEquals(0, result.getSent());
		assertEquals("failed", result.getOutcomes().get(0).getStatus());
		verify(dao).releaseReminder(USER, P1, before);
	}

	@Test
	void oneNamedPersonIsAskedAloneAndNothingOwedIsSaid() {
		PersonDto paid = person(P3, "Chitra", "0", "c@example.com");
		list(person(P1, "Arun S", "50", "a@example.com"), paid);
		ReminderSendRequestDto request = new ReminderSendRequestDto();
		request.setPersonId(P3);

		ReminderSendResultDto result = service.sendEmails(request);

		assertEquals("nothing_owed", result.getOutcomes().get(0).getStatus());
		verify(dao, never()).claimReminder(any(), any(), any());
	}

	@Test
	void anUnknownOrMalformedPersonIsRefused() {
		list(person(P1, "Arun S", "50", "a@example.com"));
		ReminderSendRequestDto unknown = new ReminderSendRequestDto();
		unknown.setPersonId(P2);
		ReminderSendRequestDto bad = new ReminderSendRequestDto();
		bad.setPersonId("not-an-id");

		assertEquals("6054", assertThrows(KarthiException.class, () -> service.sendEmails(unknown)).getMessage());
		assertEquals("611", assertThrows(KarthiException.class, () -> service.sendEmails(bad)).getMessage());
	}
}
