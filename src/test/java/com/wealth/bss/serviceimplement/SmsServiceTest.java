package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthAccountDao;
import com.wealth.bss.common.model.dao.IfWealthBankSenderDao;
import com.wealth.bss.common.model.dao.IfWealthBillDao;
import com.wealth.bss.common.model.dao.IfWealthSmsDeviceDao;
import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthAccountEntity;
import com.wealth.bss.common.model.entity.WealthBankSenderEntity;
import com.wealth.bss.common.model.entity.WealthSmsDeviceEntity;
import com.wealth.bss.common.utils.security.LoginRateLimiter;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfBankImportService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.sms.SmsDeviceCreateRequestDto;
import com.wealth.common.model.dto.sms.SmsDeviceDto;
import com.wealth.common.model.dto.sms.SmsMessageDto;
import com.wealth.common.model.dto.sms.SmsPushRequestDto;
import com.wealth.common.model.dto.sms.SmsPushResultDto;
import com.wealth.common.model.dto.sms.SmsBankDto;
import com.wealth.common.model.dto.sms.SmsSenderAddRequestDto;
import com.wealth.common.model.dto.sms.SmsSenderDecideRequestDto;
import com.wealth.common.model.dto.sms.SmsSenderUpdateRequestDto;
import com.wealth.common.model.dto.sms.SmsSuggestRequestDto;
import com.wealth.common.model.dto.sms.SmsTokenRequestDto;
import com.wealth.common.model.dto.transaction.BankImportResultDto;
import com.wealth.common.model.dto.transaction.BankLineDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// Linking a phone and reading its bank SMS, with the DAO and the import mocked.
class SmsServiceTest {

	private static final String USER = "2a7014a8-9cf0-4d39-bed2-c83a83eddf0c";
	private static final String DEVICE = "71111111-1111-4111-8111-111111111111";
	private static final String TOKEN = "abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG";
	private static final String SMS = "Sent Rs.250.00\nFrom HDFC Bank A/c *1234\nTo SWIGGY\nOn 28/11/26\nRef 633245678901";

	private IfWealthSmsDeviceDao dao;
	private IfWealthAccountDao accounts;
	private IfWealthBankSenderDao senders;
	private IfRequestContextService context;
	private IfBankImportService importer;
	private IfWealthBillDao bills;
	private IfNexusReadService nexus;
	private LoginRateLimiter limiter;
	private SmsServiceImple service;
	private final Instant now = Instant.parse("2026-11-28T05:00:00Z");

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthSmsDeviceDao.class);
		accounts = mock(IfWealthAccountDao.class);
		senders = mock(IfWealthBankSenderDao.class);
		context = mock(IfRequestContextService.class);
		importer = mock(IfBankImportService.class);
		limiter = mock(LoginRateLimiter.class);
		when(limiter.attempt(anyString(), anyLong(), anyLong())).thenReturn(true);
		bills = mock(IfWealthBillDao.class);
		nexus = mock(IfNexusReadService.class);
		service = new SmsServiceImple(dao, accounts, senders, importer, bills, nexus, context, limiter, Clock.fixed(now, ZoneId.of("Asia/Kolkata")));
		RequestHeaderUtil.setUserId(USER);
		RequestHeaderUtil.setIp("10.0.0.9");
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static SmsDeviceCreateRequestDto create(String label) {
		SmsDeviceCreateRequestDto request = new SmsDeviceCreateRequestDto();
		request.setLabel(label);
		return request;
	}

	private static SmsMessageDto message(String sender, String body, long at) {
		SmsMessageDto message = new SmsMessageDto();
		message.setId("1");
		message.setSender(sender);
		message.setBody(body);
		message.setAt(at);
		return message;
	}

	private static SmsPushRequestDto push(String token, SmsMessageDto... messages) {
		SmsPushRequestDto request = new SmsPushRequestDto();
		request.setToken(token);
		request.setMessages(new ArrayList<>(List.of(messages)));
		return request;
	}

	private WealthSmsDeviceEntity device() {
		WealthSmsDeviceEntity entity = new WealthSmsDeviceEntity();
		entity.setId(DEVICE);
		entity.setUserId(USER);
		return entity;
	}

	@Test
	void linkingGivesATokenOnceAndKeepsOnlyItsHash() {
		when(dao.countActive(USER)).thenReturn(0);
		when(dao.insert(eq(USER), eq("My phone"), anyString())).thenReturn(DEVICE);
		SmsDeviceDto dto = service.createDevice(create("  My phone "));
		assertEquals(DEVICE, dto.getId());
		assertEquals(43, dto.getToken().length());
		ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
		verify(dao).insert(eq(USER), eq("My phone"), hash.capture());
		assertNotEquals(dto.getToken(), hash.getValue());
		assertEquals(SmsServiceImple.hashOf(dto.getToken()), hash.getValue());
	}

	@Test
	void linkingNeedsAnameAndRoom() {
		assertEquals(BaseError.SMS_LABEL_INVALID, assertThrows(KarthiException.class, () -> service.createDevice(create("  "))).getMessage());
		assertEquals(BaseError.SMS_LABEL_INVALID, assertThrows(KarthiException.class, () -> service.createDevice(create("x".repeat(41)))).getMessage());
		when(dao.countActive(USER)).thenReturn(5);
		assertEquals(BaseError.SMS_DEVICE_LIMIT, assertThrows(KarthiException.class, () -> service.createDevice(create("Second"))).getMessage());
		verify(dao, never()).insert(anyString(), anyString(), anyString());
	}

	@Test
	void theListNeverCarriesATokenAndRevokeChecksTheId() {
		WealthSmsDeviceEntity row = device();
		row.setLabel("My phone");
		row.setCreatedAt(Timestamp.from(now));
		row.setLastRead(3);
		row.setLastSaved(2);
		when(dao.findActive(USER)).thenReturn(List.of(row));
		SmsDeviceDto dto = service.listDevices().get(0);
		assertNull(dto.getToken());
		assertEquals(2, dto.getLastSaved());
		assertEquals(BaseError.SMS_DEVICE_NOT_FOUND, assertThrows(KarthiException.class, () -> revoke("not-an-id")).getMessage());
		when(dao.revoke(USER, DEVICE)).thenReturn(false);
		assertEquals(BaseError.SMS_DEVICE_NOT_FOUND, assertThrows(KarthiException.class, () -> revoke(DEVICE)).getMessage());
		when(dao.revoke(USER, DEVICE)).thenReturn(true);
		assertTrue(revoke(DEVICE));
	}

	private Boolean revoke(String id) {
		IdRequestDto request = new IdRequestDto();
		request.setId(id);
		return service.revokeDevice(request);
	}

	@Test
	void anUnknownTokenGetsOneGenericRefusal() {
		RequestHeaderUtil.setUserId(null);
		assertEquals(BaseError.SMS_TOKEN_INVALID, assertThrows(KarthiException.class, () -> service.push(push("short", message("VM-HDFCBK-S", SMS, 1)))).getMessage());
		when(dao.findByTokenHash(any())).thenReturn(null);
		assertEquals(BaseError.SMS_TOKEN_INVALID, assertThrows(KarthiException.class, () -> service.push(push(TOKEN, message("VM-HDFCBK-S", SMS, 1)))).getMessage());
		verify(importer, never()).importLines(anyString(), any());
	}

	private static WealthAccountEntity account(String bank, String status) {
		WealthAccountEntity entity = new WealthAccountEntity();
		entity.setBankName(bank);
		entity.setStatus(status);
		return entity;
	}

	private static WealthBankSenderEntity sender(String bank, String name, String status) {
		WealthBankSenderEntity entity = new WealthBankSenderEntity();
		entity.setId("81111111-1111-4111-8111-111111111111");
		entity.setBankName(bank);
		entity.setSenderName(name);
		entity.setStatus(status);
		return entity;
	}

	@Test
	void thePhoneGetsTheOwnersActiveBanksWithTheSharedSenderNamesAndNeverWithoutItsToken() {
		RequestHeaderUtil.setUserId(null);
		when(dao.findByTokenHash(SmsServiceImple.hashOf(TOKEN))).thenReturn(device());
		ArgumentCaptor<PaginationDto> asked = ArgumentCaptor.forClass(PaginationDto.class);
		when(accounts.findByUser(asked.capture())).thenReturn(new ArrayList<>(List.of(account("ICICI Bank", "active"), account("HDFC Bank ", "active"),
				account("hdfc bank", "active"), account("Axis", "closed"), account(" ", "active"), account("Slice", "active"))));
		when(senders.findUsable(USER)).thenReturn(List.of(sender("HDFC", "HDFCBK", "approved"), sender("hdfc", "HDFCBN", "approved"), sender("ICICI", "ICICIB", "approved"),
				sender("AXIS", "AXISBK", "approved"), sender("Slice", "SLICEIT", "pending")));
		SmsTokenRequestDto request = new SmsTokenRequestDto();
		request.setToken(TOKEN);
		List<SmsBankDto> banks = service.banks(request);
		assertEquals(USER, asked.getValue().getUserId());
		assertEquals(List.of("HDFC Bank", "hdfc bank", "ICICI Bank", "Slice"), banks.stream().map(SmsBankDto::getBank).toList());
		assertEquals(List.of("HDFCBK", "HDFCBN"), banks.get(0).getSenders());
		assertEquals(List.of(), banks.get(0).getPending());
		assertEquals(List.of("ICICIB"), banks.get(2).getSenders());
		assertEquals(List.of("SLICEIT"), banks.get(3).getSenders());
		assertEquals(List.of("SLICEIT"), banks.get(3).getPending(), "the owner's own suggestion is usable at once and marked pending");

		request.setToken("short");
		assertEquals(BaseError.SMS_TOKEN_INVALID, assertThrows(KarthiException.class, () -> service.banks(request)).getMessage());
		assertEquals(BaseError.SMS_TOKEN_INVALID, assertThrows(KarthiException.class, () -> service.banks(null)).getMessage());
	}

	@Test
	void aSuggestionIsPendingForTheOwnersBankOnlyAndARejectedNameIsRefused() {
		RequestHeaderUtil.setUserId(null);
		when(dao.findByTokenHash(SmsServiceImple.hashOf(TOKEN))).thenReturn(device());
		when(accounts.findByUser(any())).thenReturn(new ArrayList<>(List.of(account("Slice", "active"))));
		when(senders.findUsable(USER)).thenReturn(List.of(sender("Slice", "SLICEIT", "pending")));
		SmsSuggestRequestDto request = new SmsSuggestRequestDto();
		request.setToken(TOKEN);
		request.setBank("slice");
		request.setSender(" sliceit ");
		SmsBankDto bank = service.suggest(request);
		verify(senders).insert("Slice", "SLICEIT", "pending", USER);
		assertEquals("Slice", bank.getBank());
		assertEquals(List.of("SLICEIT"), bank.getPending());

		request.setBank("HDFC");
		assertEquals(BaseError.SMS_BANK_UNKNOWN, assertThrows(KarthiException.class, () -> service.suggest(request)).getMessage());
		request.setBank("Slice");
		request.setSender("bad name!");
		assertEquals(BaseError.SMS_SENDER_INVALID, assertThrows(KarthiException.class, () -> service.suggest(request)).getMessage());
		request.setSender("NOPE");
		when(senders.find("Slice", "NOPE")).thenReturn(sender("Slice", "NOPE", "rejected"));
		assertEquals(BaseError.SMS_SENDER_INVALID, assertThrows(KarthiException.class, () -> service.suggest(request)).getMessage());
		verify(senders, never()).insert(eq("Slice"), eq("NOPE"), anyString(), anyString());
	}

	@Test
	void theAdminDecidesPendingNamesAndAddsApprovedOnes() {
		WealthBankSenderEntity pending = sender("Slice", "SLICEIT", "pending");
		when(senders.findAll()).thenReturn(List.of(pending));
		assertEquals("SLICEIT", service.listSenders().get(0).getSender());
		verify(context).requireMenu("settings-sms-senders");

		SmsSenderDecideRequestDto decide = new SmsSenderDecideRequestDto();
		decide.setId(pending.getId());
		decide.setApprove(true);
		when(senders.decide(pending.getId(), "approved", USER)).thenReturn(true);
		when(senders.findById(pending.getId())).thenReturn(sender("Slice", "SLICEIT", "approved"));
		assertEquals("approved", service.decideSender(decide).getStatus());
		when(senders.decide(pending.getId(), "approved", USER)).thenReturn(false);
		assertEquals(BaseError.SMS_SENDER_NOT_FOUND, assertThrows(KarthiException.class, () -> service.decideSender(decide)).getMessage());

		SmsSenderAddRequestDto add = new SmsSenderAddRequestDto();
		add.setBank(" Kotak ");
		add.setSender("kotakb");
		when(senders.insert("Kotak", "KOTAKB", "approved", USER)).thenReturn("91111111-1111-4111-8111-111111111111");
		when(senders.findById("91111111-1111-4111-8111-111111111111")).thenReturn(sender("Kotak", "KOTAKB", "approved"));
		assertEquals("KOTAKB", service.addSender(add).getSender());
		add.setBank("K");
		assertEquals(BaseError.SMS_SENDER_INVALID, assertThrows(KarthiException.class, () -> service.addSender(add)).getMessage());
	}

	@Test
	void theAdminEditsAndRemovesNames() {
		WealthBankSenderEntity row = sender("Kotak", "KOTAKB", "approved");
		SmsSenderUpdateRequestDto edit = new SmsSenderUpdateRequestDto();
		edit.setId(row.getId());
		edit.setBank(" Kotak Mahindra ");
		edit.setSender("kotakm");
		when(senders.update(row.getId(), "Kotak Mahindra", "KOTAKM")).thenReturn(true);
		when(senders.findById(row.getId())).thenReturn(sender("Kotak Mahindra", "KOTAKM", "approved"));
		assertEquals("KOTAKM", service.updateSender(edit).getSender());
		verify(context).requireMenu("settings-sms-senders");
		WealthBankSenderEntity twin = sender("Kotak Mahindra", "KOTAKM", "approved");
		twin.setId("71111111-1111-4111-8111-111111111111");
		when(senders.find("Kotak Mahindra", "KOTAKM")).thenReturn(twin);
		assertEquals(BaseError.SMS_SENDER_INVALID, assertThrows(KarthiException.class, () -> service.updateSender(edit)).getMessage());
		edit.setSender("bad!");
		assertEquals(BaseError.SMS_SENDER_INVALID, assertThrows(KarthiException.class, () -> service.updateSender(edit)).getMessage());
		edit.setId("nope");
		assertEquals(BaseError.SMS_SENDER_NOT_FOUND, assertThrows(KarthiException.class, () -> service.updateSender(edit)).getMessage());

		IdRequestDto remove = new IdRequestDto();
		remove.setId(row.getId());
		when(senders.delete(row.getId())).thenReturn(true);
		service.deleteSender(remove);
		verify(senders).delete(row.getId());
		when(senders.delete(row.getId())).thenReturn(false);
		assertEquals(BaseError.SMS_SENDER_NOT_FOUND, assertThrows(KarthiException.class, () -> service.deleteSender(remove)).getMessage());
	}

	@Test
	void manyWrongTokensFromOneAddressAreStopped() {
		when(limiter.attempt(eq("smsbad:10.0.0.9"), anyLong(), anyLong())).thenReturn(false);
		assertEquals(BaseError.SMS_RATE_LIMITED, assertThrows(KarthiException.class, () -> service.push(push(TOKEN, message("VM-HDFCBK-S", SMS, 1)))).getMessage());
	}

	@Test
	void aBankSmsBecomesALineForTheOwnerAndTheUserIsClearedAfter() {
		RequestHeaderUtil.setUserId(null);
		when(dao.findByTokenHash(SmsServiceImple.hashOf(TOKEN))).thenReturn(device());
		BankImportResultDto imported = new BankImportResultDto();
		imported.setStored(1);
		String[] seen = new String[1];
		when(importer.importLines(eq("alert"), any())).thenAnswer(call -> {
			seen[0] = RequestHeaderUtil.getUserId();
			return imported;
		});
		long at = Instant.parse("2026-11-28T04:30:00Z").toEpochMilli();
		SmsPushResultDto result = service.push(push(TOKEN, message("VM-HDFCBK-S", SMS, at), message("VK-AMAZON", "Rs.5 debited", at)));
		assertEquals(USER, seen[0]);
		assertNull(RequestHeaderUtil.getUserId());
		assertEquals(2, result.getRead());
		assertEquals(1, result.getSaved());
		assertEquals(1, result.getSkipped());
		verify(dao).touch(DEVICE, 2, 1);
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<BankLineDto>> lines = ArgumentCaptor.forClass(List.class);
		verify(importer).importLines(eq("alert"), lines.capture());
		BankLineDto line = lines.getValue().get(0);
		assertTrue(line.getRef().startsWith("sms:"));
		assertEquals("HDFC", line.getBank());
		assertEquals("1234", line.getAccountDigits());
		assertEquals("2026-11-28", line.getDay());
		assertEquals("SWIGGY", line.getDescription());
		assertTrue(line.isDebit());
		assertTrue(line.isSure());
		assertFalse(line.isSuspicious());
	}

	@Test
	void aSharedSenderNameIsReadUnderItsBankName() {
		RequestHeaderUtil.setUserId(null);
		when(dao.findByTokenHash(SmsServiceImple.hashOf(TOKEN))).thenReturn(device());
		when(senders.findUsable(USER)).thenReturn(List.of(sender("roarbank", "UNTYCC", "approved")));
		when(importer.importLines(eq("alert"), any())).thenReturn(new BankImportResultDto());
		long at = Instant.parse("2026-11-28T04:30:00Z").toEpochMilli();
		SmsPushResultDto result = service.push(push(TOKEN, message("JD-UNTYCC-S", "Rs.250.00 debited from A/c XX1234 on 28-11-26 to SWIGGY", at)));
		assertEquals(0, result.getSkipped());
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<BankLineDto>> lines = ArgumentCaptor.forClass(List.class);
		verify(importer).importLines(eq("alert"), lines.capture());
		assertEquals("roarbank", lines.getValue().get(0).getBank());
	}

	@Test
	void aCardBillNoticeSetsTheCardsBilledAmountAndAnEmiNoticeBecomesAMonthlySubscription() {
		RequestHeaderUtil.setUserId(null);
		when(dao.findByTokenHash(SmsServiceImple.hashOf(TOKEN))).thenReturn(device());
		WealthAccountEntity card = card("c1111111-1111-4111-8111-111111111111", "HDFC");
		card.setMaskedIdentifier("••9229");
		card.setCreditLimit(new BigDecimal("100000"));
		when(accounts.findByUser(any())).thenReturn(List.of(card));
		when(accounts.updateCard(any())).thenReturn(card);
		when(bills.findSubscriptions(USER)).thenReturn(List.of());
		when(bills.insertSubscription(any())).thenReturn("s1111111-1111-4111-8111-111111111111");
		long at = Instant.parse("2026-11-28T04:30:00Z").toEpochMilli();

		SmsPushResultDto result = service.push(push(TOKEN, message("VM-HDFCBK-S", "Your HDFC Bank Credit Card XX9229 statement is generated. Total amount due Rs 12,345.67, minimum due Rs 1,000 by 15/12/2026.", at),
				message("VM-HDFCBK-S", "EMI of Rs 4,500.00 for your HDFC Bank loan A/c XX5544 is due on 05-12-2026. Keep sufficient balance.", at),
				message("VM-HDFCBK-S", "OTP 123456 for your HDFC Bank transaction. Do not share.", at)));

		assertEquals(2, result.getBills());
		assertEquals(1, result.getSkipped());
		verify(accounts).updateCard(argThat(a -> card.getId().equals(a.getId()) && new BigDecimal("12345.67").compareTo(a.getBilledAmount()) == 0 && new BigDecimal("100000").compareTo(a.getCreditLimit()) == 0));
		verify(bills).insertSubscription(argThat(s -> "sms-emi-hdfc".equals(s.getProviderKey()) && "EMI (HDFC)".equals(s.getProviderName()) && "monthly".equals(s.getFrequency())
				&& "2026-12-05".equals(s.getNextDueDate()) && new BigDecimal("4500.00").compareTo(s.getAmount()) == 0 && s.getSourceAccountId() == null));
		verify(nexus).evict("bill-alerts", USER);
	}

	private WealthAccountEntity cardWithAmounts(String setAt) {
		RequestHeaderUtil.setUserId(null);
		when(dao.findByTokenHash(SmsServiceImple.hashOf(TOKEN))).thenReturn(device());
		WealthAccountEntity card = card("c1111111-1111-4111-8111-111111111111", "HDFC");
		card.setMaskedIdentifier("••9229");
		card.setBilledAmount(new BigDecimal("0"));
		card.setUnbilledAmount(new BigDecimal("13000"));
		card.setCardAmountsAsOf(java.sql.Timestamp.from(Instant.parse(setAt)));
		when(accounts.findByUser(any())).thenReturn(List.of(card));
		when(accounts.updateCard(any())).thenReturn(card);
		return card;
	}

	private com.wealth.bss.common.model.entity.WealthSubscriptionEntity emiNextDueOn(String day) {
		com.wealth.bss.common.model.entity.WealthSubscriptionEntity emi = new com.wealth.bss.common.model.entity.WealthSubscriptionEntity();
		emi.setId("s1111111-1111-4111-8111-111111111111");
		emi.setProviderKey("sms-emi-hdfc");
		emi.setNextDueDate(day);
		emi.setObligationId("obl-emi");
		return emi;
	}

	@Test
	void anOldNoticeForABillAlreadyPaidDoesNotMoveTheNextDateBack() {
		RequestHeaderUtil.setUserId(null);
		when(dao.findByTokenHash(SmsServiceImple.hashOf(TOKEN))).thenReturn(device());
		when(accounts.findByUser(any())).thenReturn(List.of());
		String notice = "EMI of Rs 4,500.00 for your HDFC Bank loan A/c XX5544 is due on 05-12-2026. Keep sufficient balance.";
		when(bills.updateSubscription(any())).thenReturn(true);
		when(bills.findSubscriptions(USER)).thenReturn(List.of(emiNextDueOn("2027-01-05")));
		when(bills.isClosed(USER, "obl-emi", "2026-12-05")).thenReturn(true);
		assertEquals(0, service.push(push(TOKEN, message("VM-HDFCBK-S", notice, Instant.parse("2026-11-28T04:30:00Z").toEpochMilli()))).getBills());
		verify(bills, never()).updateSubscription(any());

		// a date that has passed is old too, even when no bill was kept for it
		String passed = notice.replace("05-12-2026", "20-11-2026");
		assertEquals(0, service.push(push(TOKEN, message("VM-HDFCBK-S", passed, Instant.parse("2026-11-15T04:30:00Z").toEpochMilli()))).getBills());
		verify(bills, never()).updateSubscription(any());

		// an open bill still follows its latest notice, to an earlier date as well
		when(bills.isClosed(USER, "obl-emi", "2026-12-05")).thenReturn(false);
		assertEquals(1, service.push(push(TOKEN, message("VM-HDFCBK-S", notice, Instant.parse("2026-11-28T04:31:00Z").toEpochMilli()))).getBills());
		verify(bills).updateSubscription(argThat(s -> "2026-12-05".equals(s.getNextDueDate())));
	}

	private static final String CARD_BILL = "Your HDFC Bank Credit Card XX9229 statement is generated. Total amount due Rs 12,345.67, minimum due Rs 1,000 by 15/12/2026.";

	@Test
	void aCardBillKeepsWhatIsOwedAndLeavesTheRestUnbilled() {
		cardWithAmounts("2026-11-27T04:30:00Z");
		service.push(push(TOKEN, message("VM-HDFCBK-S", CARD_BILL, Instant.parse("2026-11-28T04:30:00Z").toEpochMilli())));
		verify(accounts).updateCard(argThat(a -> new BigDecimal("12345.67").compareTo(a.getBilledAmount()) == 0 && new BigDecimal("654.33").compareTo(a.getUnbilledAmount()) == 0));
	}

	@Test
	void anOldBillMessageAnAutopayOnTheCardAndABillAlreadyPartlyPaidChangeNothing() {
		long at = Instant.parse("2026-11-28T04:30:00Z").toEpochMilli();
		WealthAccountEntity card = cardWithAmounts("2026-11-28T05:00:00Z");
		service.push(push(TOKEN, message("VM-HDFCBK-S", CARD_BILL, at)));
		card.setCardAmountsAsOf(java.sql.Timestamp.from(Instant.parse("2026-11-27T04:30:00Z")));
		service.push(push(TOKEN, message("VM-HDFCBK-S", "Rs 399.00 will be debited from your HDFC Bank Credit Card XX9229 on 02-12-2026 towards Google via AutoPay.", at)));
		card.setBillDay(20);
		com.wealth.bss.common.model.entity.WealthCardDayEntity paid = new com.wealth.bss.common.model.entity.WealthCardDayEntity();
		paid.setDay("2026-11-27");
		paid.setSpent(BigDecimal.ZERO);
		paid.setPaid(new BigDecimal("500"));
		when(accounts.findCardDays(any(), any(), any())).thenReturn(List.of(paid));
		service.push(push(TOKEN, message("VM-HDFCBK-S", CARD_BILL, at)));
		verify(accounts, org.mockito.Mockito.never()).updateCard(any());
	}

	@Test
	void aPendingSenderNameIsApprovedOnceItCarriesAReadableTransaction() {
		RequestHeaderUtil.setUserId(null);
		when(dao.findByTokenHash(SmsServiceImple.hashOf(TOKEN))).thenReturn(device());
		when(senders.findUsable(USER)).thenReturn(List.of(sender("roarbank", "UNTYBA", "pending")));
		when(senders.decide(any(), eq("approved"), eq(USER))).thenReturn(true);
		when(importer.importLines(eq("alert"), any())).thenReturn(new BankImportResultDto());
		long at = Instant.parse("2026-11-28T04:30:00Z").toEpochMilli();

		service.push(push(TOKEN, message("VA-UNTYBA-S", "Rs.250.00 debited from A/c XX1234 on 28-11-26 to SWIGGY", at)));

		verify(senders).decide("81111111-1111-4111-8111-111111111111", "approved", USER);
	}

	private static WealthAccountEntity card(String id, String bank) {
		WealthAccountEntity entity = account(bank, "active");
		entity.setId(id);
		entity.setSubtypeCode("credit_card");
		return entity;
	}

	@Test
	void aSliceCardRepaymentSmsIsAnAccountedTransferAndTheDepositKeepsItsBankAccountDigits() {
		RequestHeaderUtil.setUserId(null);
		when(dao.findByTokenHash(any())).thenReturn(device());
		when(accounts.findByUser(any())).thenReturn(new ArrayList<>(List.of(card("card-1", "Slice"), account("Slice", "active"))));
		when(importer.importLines(anyString(), any())).thenReturn(new BankImportResultDto());
		long at = Instant.parse("2026-11-28T04:30:00Z").toEpochMilli();
		service.push(push(TOKEN, message("JD-SLCBNK-T", "Repayment of Rs.20,000 received for the slice credit card. The amount has been credited to your card account - slice", at),
				message("JD-SLCBNK-T", "Rs. 5,000 received in slice A/c xx3731 on 03-Nov-26 from RAGUNATHAN R via UPI (Ref ID: 630763471738). Avl. Bal. Rs. 49,407.99 - slice", at)));
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<BankLineDto>> lines = ArgumentCaptor.forClass(List.class);
		verify(importer).importLines(eq("alert"), lines.capture());
		BankLineDto repayment = lines.getValue().get(0);
		assertEquals("transfer", repayment.getKind());
		assertEquals("card-1", repayment.getAccountId());
		assertFalse(repayment.isDebit(), "money comes into the card");
		assertTrue(repayment.isSure());
		BankLineDto deposit = lines.getValue().get(1);
		assertEquals("income", deposit.getKind());
		assertEquals("3731", deposit.getAccountDigits());
		assertEquals("RAGUNATHAN R", deposit.getDescription());
		assertFalse(deposit.isDebit());
		assertTrue(deposit.isSure());
	}

	@Test
	void aCardRepaymentWithNoOrSeveralCardsOfTheBankIsHeldForReview() {
		RequestHeaderUtil.setUserId(null);
		when(dao.findByTokenHash(any())).thenReturn(device());
		when(importer.importLines(anyString(), any())).thenReturn(new BankImportResultDto());
		long at = Instant.parse("2026-11-28T04:30:00Z").toEpochMilli();
		String text = "Repayment of Rs.20,000 received for the slice credit card. The amount has been credited to your card account - slice";
		when(accounts.findByUser(any())).thenReturn(new ArrayList<>(List.of(card("card-1", "Slice"), card("card-2", "Slice"))));
		service.push(push(TOKEN, message("JD-SLCBNK-T", text, at)));
		when(accounts.findByUser(any())).thenReturn(new ArrayList<>(List.of(card("card-3", "HDFC"))));
		service.push(push(TOKEN, message("JD-SLCBNK-T", text, at + 1000)));
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<BankLineDto>> lines = ArgumentCaptor.forClass(List.class);
		verify(importer, org.mockito.Mockito.times(2)).importLines(anyString(), lines.capture());
		for (List<BankLineDto> sent : lines.getAllValues()) {
			assertNull(sent.get(0).getAccountId());
			assertFalse(sent.get(0).isSure());
		}
	}

	@Test
	void theSameSmsSentTwiceHasTheSameReference() {
		RequestHeaderUtil.setUserId(null);
		when(dao.findByTokenHash(any())).thenReturn(device());
		when(importer.importLines(anyString(), any())).thenReturn(new BankImportResultDto());
		long at = Instant.parse("2026-11-28T04:30:00Z").toEpochMilli();
		service.push(push(TOKEN, message("VM-HDFCBK-S", SMS, at)));
		service.push(push(TOKEN, message("VM-HDFCBK-S", SMS, at)));
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<BankLineDto>> lines = ArgumentCaptor.forClass(List.class);
		verify(importer, org.mockito.Mockito.times(2)).importLines(anyString(), lines.capture());
		assertEquals(lines.getAllValues().get(0).get(0).getRef(), lines.getAllValues().get(1).get(0).getRef());
	}

	@Test
	void aBadBodyIsRefusedAndNothingIsImported() {
		RequestHeaderUtil.setUserId(null);
		when(dao.findByTokenHash(any())).thenReturn(device());
		SmsPushRequestDto empty = push(TOKEN);
		assertEquals(BaseError.SMS_PUSH_INVALID, assertThrows(KarthiException.class, () -> service.push(empty)).getMessage());
		SmsMessageDto[] many = new SmsMessageDto[51];
		for (int i = 0; i < many.length; i++) {
			many[i] = message("VM-HDFCBK-S", SMS, 1);
		}
		assertEquals(BaseError.SMS_PUSH_INVALID, assertThrows(KarthiException.class, () -> service.push(push(TOKEN, many))).getMessage());
		verify(importer, never()).importLines(anyString(), any());
		verify(dao, never()).touch(anyString(), anyInt(), anyInt());
	}

	@Test
	void aTooLongOrFutureSmsIsSkippedNotImported() {
		RequestHeaderUtil.setUserId(null);
		when(dao.findByTokenHash(any())).thenReturn(device());
		long future = Instant.parse("2026-12-30T04:30:00Z").toEpochMilli();
		SmsPushResultDto result = service.push(push(TOKEN, message("VM-HDFCBK-S", "x".repeat(1001), 1), message("VM-HDFCBK-S", SMS, future)));
		assertEquals(2, result.getSkipped());
		verify(importer, never()).importLines(anyString(), any());
	}
}
