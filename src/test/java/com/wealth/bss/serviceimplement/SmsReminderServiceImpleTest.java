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
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthPeopleDao;
import com.wealth.bss.common.model.dao.IfWealthSmsOutboxDao;
import com.wealth.bss.common.model.dao.IfWealthUserDao;
import com.wealth.bss.common.model.entity.WealthSmsOutboxEntity;
import com.wealth.bss.common.model.entity.WealthUserEntity;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfPeopleService;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.people.PeopleOverviewDto;
import com.wealth.common.model.dto.people.PersonDto;
import com.wealth.common.model.dto.people.ReminderSendRequestDto;
import com.wealth.common.model.dto.people.ReminderSendResultDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// SMS reminders queued for the owner's phone, with the people list and the DAOs mocked: every refusal, the shared daily claim, and what cancel gives back.
class SmsReminderServiceImpleTest {

	private static final String USER = "2a7014a8-9cf0-4d39-bed2-c83a83eddf0c";
	private static final String P1 = "11111111-1111-4111-8111-111111111111";
	private static final String MSG = "44444444-4444-4444-8444-444444444444";
	// 2026-12-06 10:00 UTC is 15:30 IST; the IST day began at 2026-12-05 18:30 UTC.
	private static final Timestamp DAY_START = Timestamp.from(Instant.parse("2026-12-05T18:30:00Z"));

	private IfPeopleService people;
	private IfWealthPeopleDao peopleDao;
	private IfWealthSmsOutboxDao outbox;
	private IfWealthUserDao users;
	private IfNexusReadService nexus;
	private SmsReminderServiceImple service;

	@BeforeEach
	void setUp() {
		people = mock(IfPeopleService.class);
		peopleDao = mock(IfWealthPeopleDao.class);
		outbox = mock(IfWealthSmsOutboxDao.class);
		users = mock(IfWealthUserDao.class);
		nexus = mock(IfNexusReadService.class);
		service = new SmsReminderServiceImple(people, peopleDao, outbox, users, nexus, "https://wealth.example.com/", Clock.fixed(Instant.parse("2026-12-06T10:00:00Z"), ZoneOffset.UTC));
		RequestHeaderUtil.setUserId(USER);
		when(outbox.reapStale(eq(USER), any())).thenReturn(List.of());
		when(outbox.countSendingPhones(eq(USER), any())).thenReturn(1);
		WealthUserEntity owner = new WealthUserEntity();
		owner.setDisplayName("Karthi");
		owner.setUpiId("karthi@okbank");
		owner.setMobile("+91 98765 43210");
		when(users.findById(any())).thenReturn(owner);
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static PersonDto person(String owed, String mobile) {
		PersonDto p = new PersonDto();
		p.setId(P1);
		p.setName("Arun S");
		p.setStatus("open");
		p.setOwed(new BigDecimal(owed));
		p.setMobile(mobile);
		return p;
	}

	private void list(PersonDto one) {
		PeopleOverviewDto overview = new PeopleOverviewDto();
		overview.getPeople().add(one);
		when(people.refresh()).thenReturn(overview);
	}

	private static ReminderSendRequestDto ask(String id) {
		ReminderSendRequestDto request = new ReminderSendRequestDto();
		request.setPersonId(id);
		return request;
	}

	@Test
	void aQueuedReminderClaimsTheDayAndEndsWithThePersonsShareLink() {
		list(person("1500.5", "+919812345678"));
		when(peopleDao.claimReminder(USER, P1, DAY_START)).thenReturn(true);
		when(peopleDao.setShareToken(eq(USER), eq(P1), anyString())).thenReturn(true);
		when(outbox.insert(eq(USER), eq(P1), eq("+919812345678"), anyString(), eq("reminder"), any(), any())).thenReturn(MSG);

		ReminderSendResultDto result = service.queue(ask(P1));

		assertEquals(1, result.getQueued());
		assertEquals("queued", result.getOutcomes().get(0).getStatus());
		assertEquals(MSG, result.getOutcomes().get(0).getId());
		ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
		verify(outbox).insert(eq(USER), eq(P1), eq("+919812345678"), body.capture(), eq("reminder"), any(), any());
		assertTrue(body.getValue().matches("^Karthi: Rs\\.1,500\\.50 is pending with me\\. Details and pay: https://wealth\\.example\\.com/l/[A-Za-z0-9_-]{32}$"));
		assertTrue(body.getValue().length() <= 160);
		ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
		verify(peopleDao).setShareToken(eq(USER), eq(P1), hash.capture());
		String token = body.getValue().substring(body.getValue().lastIndexOf("/l/") + 3);
		assertEquals(PeopleServiceImple.hashOf(token), hash.getValue());
		verify(nexus).evict("people", USER);
	}

	@Test
	void withoutAPublicAddressNoLinkIsMade() {
		service = new SmsReminderServiceImple(people, peopleDao, outbox, users, nexus, "", Clock.systemUTC());

		String body = service.body(USER, P1, new BigDecimal("50"));

		assertEquals("Karthi: Rs.50.00 is pending with me. Please pay when you can.", body);
		verify(peopleDao, never()).setShareToken(anyString(), anyString(), anyString());
	}

	@Test
	void nobodyIsQueuedWhenNothingIsOwedOrThereIsNoMobile() {
		list(person("0", "+919812345678"));
		assertEquals("nothing_owed", service.queue(ask(P1)).getOutcomes().get(0).getStatus());
		list(person("10", " "));
		assertEquals("no_mobile", service.queue(ask(P1)).getOutcomes().get(0).getStatus());
		verify(peopleDao, never()).claimReminder(any(), any(), any());
		verify(outbox, never()).insert(any(), any(), any(), any(), any(), any(), any());
	}

	@Test
	void anOfflinePhoneMeansNothingIsQueuedAndTheDayIsKept() {
		list(person("10", "+919812345678"));
		when(outbox.countSendingPhones(eq(USER), any())).thenReturn(0);

		ReminderSendResultDto result = service.queue(ask(P1));

		assertEquals(0, result.getQueued());
		assertEquals("phone_offline", result.getOutcomes().get(0).getStatus());
		verify(peopleDao, never()).claimReminder(any(), any(), any());
	}

	@Test
	void theTwentyAMessageLimitStopsTheTwentyFirst() {
		list(person("10", "+919812345678"));
		when(outbox.countSince(USER, DAY_START)).thenReturn(20);

		assertEquals("daily_limit", service.queue(ask(P1)).getOutcomes().get(0).getStatus());
		verify(peopleDao, never()).claimReminder(any(), any(), any());
	}

	@Test
	void aPersonRemindedTodayByEmailOrSmsIsNotQueued() {
		list(person("10", "+919812345678"));
		when(peopleDao.claimReminder(USER, P1, DAY_START)).thenReturn(false);

		assertEquals("already_today", service.queue(ask(P1)).getOutcomes().get(0).getStatus());
		verify(outbox, never()).insert(any(), any(), any(), any(), any(), any(), any());
	}

	@Test
	void aFailedInsertGivesTheDayBack() {
		PersonDto arun = person("10", "+919812345678");
		Timestamp before = Timestamp.from(Instant.parse("2026-12-01T05:00:00Z"));
		arun.setLastRemindedAt(before);
		list(arun);
		when(peopleDao.claimReminder(USER, P1, DAY_START)).thenReturn(true);
		when(outbox.insert(any(), any(), any(), any(), any(), any(), any())).thenThrow(new IllegalStateException("db"));

		assertThrows(IllegalStateException.class, () -> service.queue(ask(P1)));
		verify(peopleDao).releaseReminder(USER, P1, before);
	}

	@Test
	void anUnknownOrMalformedPersonIsRefused() {
		list(person("10", "+919812345678"));

		assertEquals("6054", assertThrows(KarthiException.class, () -> service.queue(ask("22222222-2222-4222-8222-222222222222"))).getMessage());
		assertEquals("611", assertThrows(KarthiException.class, () -> service.queue(ask("not-an-id"))).getMessage());
		assertEquals("611", assertThrows(KarthiException.class, () -> service.queue(null)).getMessage());
	}

	@Test
	void cancelGivesThePersonsDayBackAndAnAlreadyTakenMessageCannotBeCancelled() {
		Timestamp before = Timestamp.from(Instant.parse("2026-12-01T05:00:00Z"));
		WealthSmsOutboxEntity row = new WealthSmsOutboxEntity();
		row.setId(MSG);
		row.setPersonId(P1);
		row.setPrevRemindedAt(before);
		when(outbox.cancel(USER, MSG)).thenReturn(row);
		IdRequestDto request = new IdRequestDto();
		request.setId(MSG);

		assertTrue(service.cancel(request));
		verify(peopleDao).releaseReminder(USER, P1, before);
		verify(nexus).evict("people", USER);

		when(outbox.cancel(USER, MSG)).thenReturn(null);
		assertEquals("611", assertThrows(KarthiException.class, () -> service.cancel(request)).getMessage());
	}

	@Test
	void theTestMessageGoesToTheOwnersOwnMobileAndNeverClaimsAPerson() {
		when(outbox.insert(eq(USER), eq(null), eq("+919876543210"), anyString(), eq("test"), eq(null), eq(null))).thenReturn(MSG);

		ReminderSendResultDto result = service.queueTest();

		assertEquals(1, result.getQueued());
		verify(peopleDao, never()).claimReminder(any(), any(), any());
	}

	@Test
	void theTestMessageNeedsAMobileAndAnOnlinePhone() {
		WealthUserEntity bare = new WealthUserEntity();
		when(users.findById(any())).thenReturn(bare);
		assertEquals("no_mobile", service.queueTest().getOutcomes().get(0).getStatus());

		WealthUserEntity owner = new WealthUserEntity();
		owner.setMobile("+919876543210");
		when(users.findById(any())).thenReturn(owner);
		when(outbox.countSendingPhones(eq(USER), any())).thenReturn(0);
		ReminderSendResultDto result = service.queueTest();
		assertFalse(result.getQueued() > 0);
		assertEquals("phone_offline", result.getOutcomes().get(0).getStatus());
	}

	private static ReminderSendRequestDto askOn(String id, String day) {
		ReminderSendRequestDto request = ask(id);
		request.setSendOn(day);
		return request;
	}

	@Test
	void aChosenDayHoldsTheReminderBackWithoutTakingTheDayAndEvenWithThePhoneOff() {
		list(person("1500.5", "+919812345678"));
		when(outbox.countSendingPhones(eq(USER), any())).thenReturn(0);
		when(outbox.insert(eq(USER), eq(P1), eq("+919812345678"), eq("Scheduled reminder"), eq("reminder"), eq(null), eq(java.sql.Date.valueOf("2026-12-10")))).thenReturn(MSG);

		ReminderSendResultDto result = service.queue(askOn(P1, "2026-12-10"));

		assertEquals(1, result.getQueued());
		assertEquals("queued", result.getOutcomes().get(0).getStatus());
		verify(peopleDao, never()).claimReminder(any(), any(), any());
		verify(nexus).evict("people", USER);
	}

	@Test
	void aSecondHeldReminderForTheSamePersonIsRefused() {
		list(person("1500.5", "+919812345678"));
		when(outbox.countWaiting(USER, P1)).thenReturn(1);

		ReminderSendResultDto result = service.queue(askOn(P1, "2026-12-10"));

		assertEquals("already_queued", result.getOutcomes().get(0).getStatus());
		verify(outbox, never()).insert(any(), any(), any(), any(), any(), any(), any());
	}

	@Test
	void aPastDayABadDayOrOneBeyondSixtyDaysIsInvalid() {
		list(person("1500.5", "+919812345678"));
		assertThrows(KarthiException.class, () -> service.queue(askOn(P1, "2026-12-05")));
		assertThrows(KarthiException.class, () -> service.queue(askOn(P1, "2027-02-05")));
		assertThrows(KarthiException.class, () -> service.queue(askOn(P1, "next week")));
	}

	@Test
	void todayMeansNowAndTakesTheDay() {
		list(person("1500.5", "+919812345678"));
		when(peopleDao.claimReminder(USER, P1, DAY_START)).thenReturn(true);
		when(outbox.insert(eq(USER), eq(P1), eq("+919812345678"), anyString(), eq("reminder"), any(), eq(null))).thenReturn(MSG);

		ReminderSendResultDto result = service.queue(askOn(P1, "2026-12-06"));

		assertEquals(1, result.getQueued());
		verify(peopleDao).claimReminder(USER, P1, DAY_START);
	}

	private WealthSmsOutboxEntity held(String id) {
		WealthSmsOutboxEntity row = new WealthSmsOutboxEntity();
		row.setId(id);
		row.setPersonId(P1);
		return row;
	}

	private void overviewOf(PersonDto one) {
		PeopleOverviewDto overview = new PeopleOverviewDto();
		overview.getPeople().add(one);
		when(people.overviewOf(USER)).thenReturn(overview);
	}

	@Test
	void aDueReminderIsReleasedWithItsFinalTextAndTakesThePersonsDay() {
		overviewOf(person("1500.5", "+919812345678"));
		when(outbox.findDue(eq(USER), any())).thenReturn(List.of(held(MSG)));
		when(peopleDao.claimReminder(USER, P1, DAY_START)).thenReturn(true);
		when(outbox.ready(eq(USER), eq(MSG), eq("+919812345678"), anyString(), any())).thenReturn(true);
		when(peopleDao.setShareToken(eq(USER), eq(P1), anyString())).thenReturn(true);

		service.activateDue(USER);

		ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
		verify(outbox).ready(eq(USER), eq(MSG), eq("+919812345678"), body.capture(), any());
		assertTrue(body.getValue().startsWith("Karthi: Rs.1,500.50 is pending with me. Details and pay: https://wealth.example.com/l/"));
		verify(outbox, never()).drop(any(), any(), any());
		verify(nexus).evict("people", USER);
	}

	@Test
	void aDueReminderIsCancelledWhenNothingIsOwedAnyMore() {
		overviewOf(person("0", "+919812345678"));
		when(outbox.findDue(eq(USER), any())).thenReturn(List.of(held(MSG)));

		service.activateDue(USER);

		verify(outbox).drop(USER, MSG, "Nothing is owed any more");
		verify(outbox, never()).ready(any(), any(), any(), any(), any());
		verify(peopleDao, never()).claimReminder(any(), any(), any());
	}

	@Test
	void aDueReminderIsCancelledWhenThePersonWasAlreadyRemindedToday() {
		overviewOf(person("1500.5", "+919812345678"));
		when(outbox.findDue(eq(USER), any())).thenReturn(List.of(held(MSG)));
		when(peopleDao.claimReminder(USER, P1, DAY_START)).thenReturn(false);

		service.activateDue(USER);

		verify(outbox).drop(USER, MSG, "Already reminded today");
		verify(outbox, never()).ready(any(), any(), any(), any(), any());
	}

	@Test
	void nothingDueDoesNoWork() {
		when(outbox.findDue(eq(USER), any())).thenReturn(List.of());

		service.activateDue(USER);

		verify(people, never()).overviewOf(any());
	}

	@Test
	void cancellingAHeldReminderDoesNotTouchThePersonsDay() {
		WealthSmsOutboxEntity row = held(MSG);
		row.setSendOn(java.sql.Date.valueOf("2026-12-10"));
		when(outbox.cancel(USER, MSG)).thenReturn(row);
		IdRequestDto request = new IdRequestDto();
		request.setId(MSG);

		assertTrue(service.cancel(request));

		verify(peopleDao, never()).releaseReminder(any(), any(), any());
	}

	@Test
	void heldRemindersWaitUntilNineInTheMorningIst() {
		service = new SmsReminderServiceImple(people, peopleDao, outbox, users, nexus, "https://wealth.example.com", Clock.fixed(Instant.parse("2026-12-06T02:00:00Z"), ZoneOffset.UTC));

		service.activateDue(USER);

		verify(outbox, never()).findDue(any(), any());
	}
}
