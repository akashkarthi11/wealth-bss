package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthAccountDao;
import com.wealth.bss.common.model.dao.IfWealthBankSenderDao;
import com.wealth.bss.common.model.dao.IfWealthBillDao;
import com.wealth.bss.common.model.dao.IfWealthPeopleDao;
import com.wealth.bss.common.model.dao.IfWealthSmsDeviceDao;
import com.wealth.bss.common.model.dao.IfWealthSmsOutboxDao;
import com.wealth.bss.common.model.entity.WealthSmsDeviceEntity;
import com.wealth.bss.common.model.entity.WealthSmsOutboxEntity;
import com.wealth.bss.common.utils.security.LoginRateLimiter;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfBankImportService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.sms.SmsOutboxResultDto;
import com.wealth.common.model.dto.sms.SmsPhoneStatusDto;
import com.wealth.common.model.dto.sms.SmsSentRequestDto;
import com.wealth.common.model.dto.sms.SmsSentResultDto;
import com.wealth.common.model.dto.sms.SmsTokenRequestDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// The phone's two public calls for SMS reminders: take what is queued, then report what happened.
class SmsOutboxHandoffTest {

	private static final String USER = "2a7014a8-9cf0-4d39-bed2-c83a83eddf0c";
	private static final String DEVICE = "71111111-1111-4111-8111-111111111111";
	private static final String TOKEN = "abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG";
	private static final String P1 = "11111111-1111-4111-8111-111111111111";
	private static final String MSG = "44444444-4444-4444-8444-444444444444";

	private IfWealthSmsDeviceDao devices;
	private IfWealthSmsOutboxDao outbox;
	private IfWealthPeopleDao peopleDao;
	private IfNexusReadService nexus;
	private SmsServiceImple service;

	@BeforeEach
	void setUp() {
		devices = mock(IfWealthSmsDeviceDao.class);
		outbox = mock(IfWealthSmsOutboxDao.class);
		peopleDao = mock(IfWealthPeopleDao.class);
		nexus = mock(IfNexusReadService.class);
		LoginRateLimiter limiter = mock(LoginRateLimiter.class);
		when(limiter.attempt(anyString(), anyLong(), anyLong())).thenReturn(true);
		service = new SmsServiceImple(devices, mock(IfWealthAccountDao.class), mock(IfWealthBankSenderDao.class), mock(IfBankImportService.class), mock(IfWealthBillDao.class), nexus,
				mock(IfRequestContextService.class), limiter, Clock.fixed(Instant.parse("2026-12-06T10:00:00Z"), ZoneId.of("Asia/Kolkata")));
		service.setReminders(outbox, peopleDao);
		WealthSmsDeviceEntity device = new WealthSmsDeviceEntity();
		device.setId(DEVICE);
		device.setUserId(USER);
		when(devices.findByTokenHash(SmsServiceImple.hashOf(TOKEN))).thenReturn(device);
		when(outbox.reapStale(eq(USER), any())).thenReturn(List.of());
		RequestHeaderUtil.setIp("10.0.0.9");
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static SmsPhoneStatusDto status(Boolean canSend) {
		SmsPhoneStatusDto status = new SmsPhoneStatusDto();
		status.setAutoSending("on");
		status.setCanSend(canSend);
		return status;
	}

	private static SmsTokenRequestDto poll(Boolean canSend) {
		SmsTokenRequestDto request = new SmsTokenRequestDto();
		request.setToken(TOKEN);
		request.setStatus(status(canSend));
		return request;
	}

	private static SmsSentRequestDto report(boolean ok, String error) {
		SmsSentResultDto one = new SmsSentResultDto();
		one.setId(MSG);
		one.setOk(ok);
		one.setError(error);
		SmsSentRequestDto request = new SmsSentRequestDto();
		request.setToken(TOKEN);
		request.setStatus(status(true));
		request.setResults(new ArrayList<>(List.of(one)));
		return request;
	}

	@Test
	void aPhoneThatCanSendTakesTheQueuedMessagesAndOneThatCannotGetsNone() {
		WealthSmsOutboxEntity row = new WealthSmsOutboxEntity();
		row.setId(MSG);
		row.setToNumber("+919812345678");
		row.setBody("Karthi: Rs.50.00 is pending with me. - Wealth");
		when(outbox.take(USER, DEVICE, 5)).thenReturn(List.of(row));

		SmsOutboxResultDto none = service.outbox(poll(false));
		SmsOutboxResultDto some = service.outbox(poll(true));

		assertTrue(none.getItems().isEmpty());
		assertEquals(1, some.getItems().size());
		assertEquals(MSG, some.getItems().get(0).getId());
		assertEquals("+919812345678", some.getItems().get(0).getTo());
		verify(outbox).setCanSend(DEVICE, false);
		verify(outbox).setCanSend(DEVICE, true);
	}

	@Test
	void aMessageTheNextPollFindsStaleGivesTheDayBackWhenItFails() {
		Timestamp before = Timestamp.from(Instant.parse("2026-12-01T05:00:00Z"));
		WealthSmsOutboxEntity failed = new WealthSmsOutboxEntity();
		failed.setPersonId(P1);
		failed.setPrevRemindedAt(before);
		when(outbox.reapStale(eq(USER), any())).thenReturn(List.of(failed));
		when(outbox.take(USER, DEVICE, 5)).thenReturn(List.of());

		service.outbox(poll(true));

		verify(peopleDao).releaseReminder(USER, P1, before);
	}

	@Test
	void aSentReportMarksTheMessageSent() {
		when(outbox.markSent(USER, DEVICE, MSG)).thenReturn(true);

		assertTrue(service.sent(report(true, null)));

		verify(outbox).markSent(USER, DEVICE, MSG);
		verify(peopleDao, never()).releaseReminder(any(), any(), any());
		verify(nexus).evict("people", USER);
	}

	@Test
	void aFailureReportMarksItFailedAndGivesTheDayBack() {
		Timestamp before = Timestamp.from(Instant.parse("2026-12-01T05:00:00Z"));
		WealthSmsOutboxEntity row = new WealthSmsOutboxEntity();
		row.setPersonId(P1);
		row.setPrevRemindedAt(before);
		when(outbox.markFailed(eq(USER), eq(DEVICE), eq(MSG), anyString())).thenReturn(row);

		assertTrue(service.sent(report(false, "Radio off")));

		verify(outbox).markFailed(USER, DEVICE, MSG, "Radio off");
		verify(peopleDao).releaseReminder(USER, P1, before);
	}

	@Test
	void aMalformedIdIsSkippedAndAnEmptyReportIsRefused() {
		SmsSentRequestDto bad = report(true, null);
		bad.getResults().get(0).setId("not-an-id");
		service.sent(bad);
		verify(outbox, never()).markSent(any(), any(), any());

		SmsSentRequestDto empty = report(true, null);
		empty.setResults(new ArrayList<>());
		assertThrows(KarthiException.class, () -> service.sent(empty));
	}

	@Test
	void aPollSettlesHeldRemindersBeforeTakingAndOnlyForAPhoneThatCanSend() {
		com.wealth.bss.serviceinterface.IfSmsReminderService scheduler = mock(com.wealth.bss.serviceinterface.IfSmsReminderService.class);
		service.setScheduler(scheduler);

		service.outbox(poll(false));
		verify(scheduler, never()).activateDue(any());

		service.outbox(poll(true));
		verify(scheduler).activateDue(USER);
	}
}
