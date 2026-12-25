package com.wealth.bss.serviceimplement;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthAccountDao;
import com.wealth.bss.common.model.dao.IfWealthBankSenderDao;
import com.wealth.bss.common.model.dao.IfWealthBillDao;
import com.wealth.bss.common.model.dao.IfWealthPeopleDao;
import com.wealth.bss.common.model.dao.IfWealthSmsDeviceDao;
import com.wealth.bss.common.model.dao.IfWealthSmsOutboxDao;
import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthAccountEntity;
import com.wealth.bss.common.model.entity.WealthBankSenderEntity;
import com.wealth.bss.common.model.entity.WealthSmsDeviceEntity;
import com.wealth.bss.common.model.entity.WealthSmsOutboxEntity;
import com.wealth.bss.common.model.entity.WealthSubscriptionEntity;
import com.wealth.bss.common.utils.security.LoginRateLimiter;
import com.wealth.bss.config.BankAlertParser;
import com.wealth.bss.config.CardCycle;
import com.wealth.bss.config.SmsAlertParser;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfBankImportService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.bss.serviceinterface.IfSmsReminderService;
import com.wealth.bss.serviceinterface.IfSmsService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.sms.SmsDeviceCreateRequestDto;
import com.wealth.common.model.dto.sms.SmsDeviceDto;
import com.wealth.common.model.dto.sms.SmsMessageDto;
import com.wealth.common.model.dto.sms.SmsPhoneStatusDto;
import com.wealth.common.model.dto.sms.SmsOutboxItemDto;
import com.wealth.common.model.dto.sms.SmsOutboxResultDto;
import com.wealth.common.model.dto.sms.SmsPushRequestDto;
import com.wealth.common.model.dto.sms.SmsSentRequestDto;
import com.wealth.common.model.dto.sms.SmsSentResultDto;
import com.wealth.common.model.dto.sms.SmsPushResultDto;
import com.wealth.common.model.dto.sms.SmsBankDto;
import com.wealth.common.model.dto.sms.SmsSenderAddRequestDto;
import com.wealth.common.model.dto.sms.SmsSenderDecideRequestDto;
import com.wealth.common.model.dto.sms.SmsSenderDto;
import com.wealth.common.model.dto.sms.SmsSenderUpdateRequestDto;
import com.wealth.common.model.dto.sms.SmsSuggestRequestDto;
import com.wealth.common.model.dto.sms.SmsTokenRequestDto;
import com.wealth.common.model.dto.transaction.BankImportResultDto;
import com.wealth.common.model.dto.transaction.BankLineDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class SmsServiceImple implements IfSmsService {

	private static final KarthiLogger LOGGER = new KarthiLogger(SmsServiceImple.class);
	private static final Pattern ID_SHAPE = Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
	private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
	private static final SecureRandom RANDOM = new SecureRandom();

	private final IfWealthSmsDeviceDao deviceDao;
	private final IfWealthAccountDao accountDao;
	private final IfWealthBankSenderDao senderDao;
	private final IfBankImportService importService;
	private final IfWealthBillDao billDao;
	private final IfNexusReadService nexusReadService;
	private final IfRequestContextService requestContextService;
	private final LoginRateLimiter rateLimiter;
	private final Clock clock;
	// Set by Spring after construction (absent in the unit tests): the SMS reminder queue and the people the day is given back to.
	private IfWealthSmsOutboxDao outboxDao;
	private IfWealthPeopleDao peopleDao;
	private IfSmsReminderService reminders;

	@Autowired(required = false)
	public void setReminders(IfWealthSmsOutboxDao outboxDao, IfWealthPeopleDao peopleDao) {
		this.outboxDao = outboxDao;
		this.peopleDao = peopleDao;
	}

	// Set by Spring after construction (absent in the unit tests): settles held-back reminders whose day has come before the phone is handed its messages.
	@Autowired(required = false)
	public void setScheduler(IfSmsReminderService reminders) {
		this.reminders = reminders;
	}

	@Autowired
	public SmsServiceImple(IfWealthSmsDeviceDao deviceDao, IfWealthAccountDao accountDao, IfWealthBankSenderDao senderDao, IfBankImportService importService, IfWealthBillDao billDao,
			IfNexusReadService nexusReadService, IfRequestContextService requestContextService, LoginRateLimiter rateLimiter) {
		this(deviceDao, accountDao, senderDao, importService, billDao, nexusReadService, requestContextService, rateLimiter, Clock.system(ZONE));
	}

	SmsServiceImple(IfWealthSmsDeviceDao deviceDao, IfWealthAccountDao accountDao, IfWealthBankSenderDao senderDao, IfBankImportService importService, IfWealthBillDao billDao,
			IfNexusReadService nexusReadService, IfRequestContextService requestContextService, LoginRateLimiter rateLimiter, Clock clock) {
		this.deviceDao = deviceDao;
		this.accountDao = accountDao;
		this.senderDao = senderDao;
		this.importService = importService;
		this.billDao = billDao;
		this.nexusReadService = nexusReadService;
		this.requestContextService = requestContextService;
		this.rateLimiter = rateLimiter;
		this.clock = clock;
	}

	@Override
	public SmsDeviceDto createDevice(SmsDeviceCreateRequestDto request) {
		String methodName = "createDevice";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = RequestHeaderUtil.getUserId();
		String label = request == null || request.getLabel() == null ? "" : request.getLabel().replaceAll("[\\u0000-\\u001f]", " ").trim();
		if (label.isEmpty() || label.length() > WealthServiceConstants.SMS_LABEL_MAX) {
			throw new KarthiException(BaseError.SMS_LABEL_INVALID);
		}
		if (deviceDao.countActive(userId) >= WealthServiceConstants.SMS_DEVICES_MAX) {
			throw new KarthiException(BaseError.SMS_DEVICE_LIMIT);
		}
		byte[] bytes = new byte[WealthServiceConstants.SMS_TOKEN_BYTES];
		RANDOM.nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		SmsDeviceDto dto = new SmsDeviceDto();
		dto.setId(deviceDao.insert(userId, label, hashOf(token)));
		dto.setLabel(label);
		dto.setToken(token);
		dto.setCreatedAt(Instant.now(clock).toString());
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return dto;
	}

	@Override
	public List<SmsDeviceDto> listDevices() {
		String owner = RequestHeaderUtil.getUserId();
		java.util.Map<String, WealthSmsOutboxEntity> sends = new java.util.HashMap<>();
		if (outboxDao != null) {
			for (WealthSmsOutboxEntity stat : outboxDao.findSendStats(owner, java.sql.Timestamp.from(LocalDate.now(clock).atStartOfDay(ZONE).toInstant()))) {
				sends.put(stat.getId(), stat);
			}
		}
		return deviceDao.findActive(owner).stream().map(row -> {
			SmsDeviceDto dto = new SmsDeviceDto();
			dto.setId(row.getId());
			dto.setLabel(row.getLabel());
			dto.setCreatedAt(row.getCreatedAt() == null ? null : row.getCreatedAt().toInstant().toString());
			dto.setLastSeenAt(row.getLastSeenAt() == null ? null : row.getLastSeenAt().toInstant().toString());
			dto.setLastRead(row.getLastRead());
			dto.setLastSaved(row.getLastSaved());
			dto.setStatus(statusOf(row));
			WealthSmsOutboxEntity sent = sends.get(row.getId());
			if (sent != null) {
				dto.setSentToday(sent.getSentToday());
				dto.setLastSentAt(sent.getSentAt() == null ? null : sent.getSentAt().toInstant().toString());
			}
			return dto;
		}).toList();
	}

	@Override
	public Boolean revokeDevice(IdRequestDto request) {
		if (request == null || request.getId() == null || !ID_SHAPE.matcher(request.getId()).matches()
				|| !deviceDao.revoke(RequestHeaderUtil.getUserId(), request.getId())) {
			throw new KarthiException(BaseError.SMS_DEVICE_NOT_FOUND);
		}
		return Boolean.TRUE;
	}

	@Override
	public SmsPushResultDto push(SmsPushRequestDto request) {
		String methodName = "push";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		attempt(WealthServiceConstants.SMS_PUSH_RATE_KEY, WealthServiceConstants.SMS_PUSH_IP_LIMIT);
		WealthSmsDeviceEntity device = deviceOf(request == null ? null : request.getToken());
		List<SmsMessageDto> messages = request.getMessages();
		report(device, request.getStatus());
		if (messages == null || messages.isEmpty() || messages.size() > WealthServiceConstants.SMS_PUSH_MAX) {
			throw new KarthiException(BaseError.SMS_PUSH_INVALID);
		}
		SmsPushResultDto result = new SmsPushResultDto();
		result.setRead(messages.size());
		List<BankLineDto> lines = new ArrayList<>();
		LocalDate today = LocalDate.now(clock);
		List<WealthBankSenderEntity> known = senderDao.findUsable(device.getUserId());
		boolean billsChanged = false;
		for (SmsMessageDto message : messages) {
			BankLineDto line = lineOf(message, today, known);
			if (line == null) {
				if (noteDue(message, today, known, device.getUserId())) {
					result.setBills(result.getBills() + 1);
					billsChanged = true;
				} else {
					result.setSkipped(result.getSkipped() + 1);
				}
			} else {
				placeOnCard(line, device.getUserId());
				lines.add(line);
				learnSender(message, known, device.getUserId());
			}
		}
		if (billsChanged && nexusReadService != null) {
			nexusReadService.evict(WealthServiceConstants.NEXUS_READ_ALERTS, device.getUserId());
		}
		// The import reads the signed-in user from the request; this request has none, so the phone's owner is set for it.
		RequestHeaderUtil.setUserId(device.getUserId());
		try {
			BankImportResultDto imported = lines.isEmpty() ? new BankImportResultDto() : importService.importLines(WealthServiceConstants.WORKFLOW_SOURCE_ALERT, lines);
			result.setSaved(imported.getStored());
			result.setDuplicates(imported.getSame() + imported.getRepeated());
			result.setReview(imported.getReview());
			deviceDao.touch(device.getId(), result.getRead(), result.getSaved());
		} finally {
			RequestHeaderUtil.setUserId(null);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | read=" + result.getRead() + " saved=" + result.getSaved() + " review=" + result.getReview() + " skipped=" + result.getSkipped());
		return result;
	}

	@Override
	public SmsOutboxResultDto outbox(SmsTokenRequestDto request) {
		String methodName = "outbox";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		attempt(WealthServiceConstants.SMS_PUSH_RATE_KEY, WealthServiceConstants.SMS_PUSH_IP_LIMIT);
		WealthSmsDeviceEntity device = deviceOf(request == null ? null : request.getToken());
		report(device, request.getStatus());
		SmsOutboxResultDto result = new SmsOutboxResultDto();
		if (outboxDao == null || request.getStatus() == null || !Boolean.TRUE.equals(request.getStatus().getCanSend())) {
			return result;
		}
		if (reminders != null) {
			reminders.activateDue(device.getUserId());
		}
		giveBack(device.getUserId(), outboxDao.reapStale(device.getUserId(), java.sql.Timestamp.from(clock.instant().minus(java.time.Duration.ofMinutes(WealthServiceConstants.SMS_OUTBOX_STALE_MINUTES)))));
		for (WealthSmsOutboxEntity row : outboxDao.take(device.getUserId(), device.getId(), WealthServiceConstants.SMS_OUTBOX_BATCH)) {
			SmsOutboxItemDto item = new SmsOutboxItemDto();
			item.setId(row.getId());
			item.setTo(row.getToNumber());
			item.setBody(row.getBody());
			result.getItems().add(item);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | items=" + result.getItems().size());
		return result;
	}

	@Override
	public Boolean sent(SmsSentRequestDto request) {
		String methodName = "sent";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		attempt(WealthServiceConstants.SMS_PUSH_RATE_KEY, WealthServiceConstants.SMS_PUSH_IP_LIMIT);
		WealthSmsDeviceEntity device = deviceOf(request == null ? null : request.getToken());
		report(device, request.getStatus());
		List<SmsSentResultDto> results = request.getResults();
		if (outboxDao == null || results == null || results.isEmpty() || results.size() > WealthServiceConstants.SMS_SENT_MAX) {
			throw new KarthiException(BaseError.SMS_PUSH_INVALID);
		}
		int sent = 0;
		int failed = 0;
		for (SmsSentResultDto one : results) {
			if (one == null || one.getId() == null || !ID_SHAPE.matcher(one.getId()).matches()) {
				continue;
			}
			if (one.isOk()) {
				sent += outboxDao.markSent(device.getUserId(), device.getId(), one.getId()) ? 1 : 0;
			} else {
				String reason = cut(one.getError() == null ? null : one.getError().replaceAll("[\\u0000-\\u001f]", " "), WealthServiceConstants.SMS_OUTBOX_ERROR_MAX);
				WealthSmsOutboxEntity row = outboxDao.markFailed(device.getUserId(), device.getId(), one.getId(), reason == null ? "The phone could not send it" : reason);
				if (row != null) {
					failed++;
					giveBack(device.getUserId(), List.of(row));
				}
			}
		}
		if (nexusReadService != null) {
			nexusReadService.evict(WealthServiceConstants.NEXUS_READ_PEOPLE, device.getUserId());
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | sent=" + sent + " failed=" + failed);
		return Boolean.TRUE;
	}

	// A failed reminder gives the person's day back, so the owner can try again the same day.
	private void giveBack(String userId, List<WealthSmsOutboxEntity> rows) {
		for (WealthSmsOutboxEntity row : rows) {
			if (row.getPersonId() != null && peopleDao != null) {
				peopleDao.releaseReminder(userId, row.getPersonId(), row.getPrevRemindedAt());
			}
		}
	}

	@Override
	public List<SmsBankDto> banks(SmsTokenRequestDto request) {
		String methodName = "banks";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		attempt(WealthServiceConstants.SMS_PUSH_RATE_KEY, WealthServiceConstants.SMS_PUSH_IP_LIMIT);
		WealthSmsDeviceEntity device = deviceOf(request == null ? null : request.getToken());
		report(device, request.getStatus());
		List<SmsBankDto> banks = banksOf(device.getUserId(), ownerBanks(device.getUserId()));
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | banks=" + banks.size());
		return banks;
	}

	@Override
	public SmsBankDto suggest(SmsSuggestRequestDto request) {
		String methodName = "suggest";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		attempt(WealthServiceConstants.SMS_PUSH_RATE_KEY, WealthServiceConstants.SMS_PUSH_IP_LIMIT);
		WealthSmsDeviceEntity device = deviceOf(request == null ? null : request.getToken());
		report(device, request.getStatus());
		String asked = request.getBank() == null ? "" : request.getBank().trim();
		String bank = ownerBanks(device.getUserId()).stream().filter(name -> name.equalsIgnoreCase(asked)).findFirst().orElse(null);
		if (bank == null) {
			throw new KarthiException(BaseError.SMS_BANK_UNKNOWN);
		}
		String sender = senderOf(request.getSender());
		WealthBankSenderEntity known = senderDao.find(bank, sender);
		if (known == null) {
			senderDao.insert(bank, sender, WealthServiceConstants.SMS_SENDER_PENDING, device.getUserId());
		} else if (WealthServiceConstants.SMS_SENDER_REJECTED.equals(known.getStatus())) {
			throw new KarthiException(BaseError.SMS_SENDER_INVALID);
		}
		SmsBankDto dto = banksOf(device.getUserId(), List.of(bank)).get(0);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return dto;
	}

	@Override
	public List<SmsSenderDto> listSenders() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_SMS_SENDERS);
		return senderDao.findAll().stream().map(SmsServiceImple::senderDto).toList();
	}

	@Override
	public SmsSenderDto decideSender(SmsSenderDecideRequestDto request) {
		String methodName = "decideSender";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_SMS_SENDERS);
		if (request == null || request.getId() == null || !ID_SHAPE.matcher(request.getId()).matches()
				|| !senderDao.decide(request.getId(), request.isApprove() ? WealthServiceConstants.SMS_SENDER_APPROVED : WealthServiceConstants.SMS_SENDER_REJECTED, RequestHeaderUtil.getUserId())) {
			throw new KarthiException(BaseError.SMS_SENDER_NOT_FOUND);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return senderDto(senderDao.findById(request.getId()));
	}

	@Override
	public SmsSenderDto addSender(SmsSenderAddRequestDto request) {
		String methodName = "addSender";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_SMS_SENDERS);
		String bank = request == null || request.getBank() == null ? "" : request.getBank().trim();
		if (bank.length() < 2 || bank.length() > WealthServiceConstants.SMS_BANK_WORD_MAX) {
			throw new KarthiException(BaseError.SMS_SENDER_INVALID);
		}
		String sender = senderOf(request.getSender());
		WealthBankSenderEntity known = senderDao.find(bank, sender);
		String id;
		if (known == null) {
			id = senderDao.insert(bank, sender, WealthServiceConstants.SMS_SENDER_APPROVED, RequestHeaderUtil.getUserId());
		} else if (WealthServiceConstants.SMS_SENDER_PENDING.equals(known.getStatus())) {
			senderDao.decide(known.getId(), WealthServiceConstants.SMS_SENDER_APPROVED, RequestHeaderUtil.getUserId());
			id = known.getId();
		} else if (WealthServiceConstants.SMS_SENDER_APPROVED.equals(known.getStatus())) {
			id = known.getId();
		} else {
			throw new KarthiException(BaseError.SMS_SENDER_INVALID);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return senderDto(senderDao.findById(id));
	}

	@Override
	public SmsSenderDto updateSender(SmsSenderUpdateRequestDto request) {
		String methodName = "updateSender";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_SMS_SENDERS);
		if (request == null || request.getId() == null || !ID_SHAPE.matcher(request.getId()).matches()) {
			throw new KarthiException(BaseError.SMS_SENDER_NOT_FOUND);
		}
		String bank = request.getBank() == null ? "" : request.getBank().trim();
		if (bank.length() < 2 || bank.length() > WealthServiceConstants.SMS_BANK_WORD_MAX) {
			throw new KarthiException(BaseError.SMS_SENDER_INVALID);
		}
		String sender = senderOf(request.getSender());
		WealthBankSenderEntity known = senderDao.find(bank, sender);
		if (known != null && !request.getId().equalsIgnoreCase(known.getId())) {
			throw new KarthiException(BaseError.SMS_SENDER_INVALID);
		}
		if (!senderDao.update(request.getId(), bank, sender)) {
			throw new KarthiException(BaseError.SMS_SENDER_NOT_FOUND);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return senderDto(senderDao.findById(request.getId()));
	}

	@Override
	public void deleteSender(IdRequestDto request) {
		String methodName = "deleteSender";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_SMS_SENDERS);
		if (request == null || request.getId() == null || !ID_SHAPE.matcher(request.getId()).matches() || !senderDao.delete(request.getId())) {
			throw new KarthiException(BaseError.SMS_SENDER_NOT_FOUND);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
	}

	// The bank names of the owner's active accounts, each once, A to Z.
	private List<String> ownerBanks(String userId) {
		PaginationDto owner = new PaginationDto();
		owner.setUserId(userId);
		return accountDao.findByUser(owner).stream()
				.filter(account -> WealthServiceConstants.ACCOUNT_ACTIVE.equals(account.getStatus()) && account.getBankName() != null && !account.getBankName().isBlank())
				.map(account -> account.getBankName().trim()).distinct().sorted(String.CASE_INSENSITIVE_ORDER).toList();
	}

	// Each bank with the shared sender names whose bank word is part of its name: approved ones for everyone, pending ones only for who suggested them.
	private List<SmsBankDto> banksOf(String userId, List<String> banks) {
		List<WealthBankSenderEntity> rows = senderDao.findUsable(userId);
		List<SmsBankDto> out = new ArrayList<>();
		for (String bank : banks) {
			SmsBankDto dto = new SmsBankDto();
			dto.setBank(bank);
			String upper = bank.toUpperCase(Locale.ROOT);
			for (WealthBankSenderEntity row : rows) {
				if (row.getBankName() == null || !upper.contains(row.getBankName().trim().toUpperCase(Locale.ROOT)) || dto.getSenders().contains(row.getSenderName())) {
					continue;
				}
				dto.getSenders().add(row.getSenderName());
				if (WealthServiceConstants.SMS_SENDER_PENDING.equals(row.getStatus())) {
					dto.getPending().add(row.getSenderName());
				}
			}
			out.add(dto);
		}
		return out;
	}

	// Keeps what the phone said about itself, trimmed to the column sizes; a call without a status changes nothing.
	private void report(WealthSmsDeviceEntity device, SmsPhoneStatusDto status) {
		if (status == null) {
			return;
		}
		String auto = status.getAutoSending() == null ? null : status.getAutoSending().trim().toLowerCase(Locale.ROOT);
		if (auto != null && !auto.equals("on") && !auto.equals("limited") && !auto.equals("off")) {
			auto = null;
		}
		Integer minutes = status.getSyncMinutes() == null || status.getSyncMinutes() < 0 || status.getSyncMinutes() > 1440 ? null : status.getSyncMinutes();
		deviceDao.report(device.getId(), cut(status.getAppVersion(), 20), auto, minutes, cut(status.getLastSeen(), 160), cut(status.getLastSync(), 160));
		if (outboxDao != null && status.getCanSend() != null) {
			outboxDao.setCanSend(device.getId(), status.getCanSend());
		}
	}

	private static String cut(String value, int max) {
		if (value == null || value.isBlank()) {
			return null;
		}
		String text = value.trim();
		return text.length() > max ? text.substring(0, max) : text;
	}

	private static SmsPhoneStatusDto statusOf(WealthSmsDeviceEntity row) {
		if (row.getStatusAt() == null) {
			return null;
		}
		SmsPhoneStatusDto status = new SmsPhoneStatusDto();
		status.setAppVersion(row.getAppVersion());
		status.setAutoSending(row.getAutoSending());
		status.setSyncMinutes(row.getSyncMinutes());
		status.setLastSeen(row.getLastSmsSeen());
		status.setLastSync(row.getLastCatchUp());
		status.setCanSend(row.getCanSend());
		status.setReportedAt(row.getStatusAt().toInstant().toString());
		return status;
	}

	private static String senderOf(String raw) {
		String sender = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
		if (!sender.matches(WealthServiceConstants.SMS_SENDER_PATTERN)) {
			throw new KarthiException(BaseError.SMS_SENDER_INVALID);
		}
		return sender;
	}

	private static SmsSenderDto senderDto(WealthBankSenderEntity row) {
		SmsSenderDto dto = new SmsSenderDto();
		if (row == null) {
			return dto;
		}
		dto.setId(row.getId());
		dto.setBank(row.getBankName());
		dto.setSender(row.getSenderName());
		dto.setStatus(row.getStatus());
		dto.setSuggestedBy(row.getSuggestedByEmail());
		dto.setCreatedAt(row.getCreatedAt() == null ? null : row.getCreatedAt().toInstant().toString());
		return dto;
	}

	// The phone a token belongs to. The token is checked for its shape first; a wrong, unknown or removed one gets one generic refusal, and repeated wrong ones from one address are stopped.
	private WealthSmsDeviceEntity deviceOf(String token) {
		WealthSmsDeviceEntity device = token != null && token.matches(WealthServiceConstants.SMS_TOKEN_PATTERN) ? deviceDao.findByTokenHash(hashOf(token)) : null;
		if (device == null) {
			attempt(WealthServiceConstants.SMS_BAD_TOKEN_RATE_KEY, WealthServiceConstants.SMS_BAD_TOKEN_IP_LIMIT);
			throw new KarthiException(BaseError.SMS_TOKEN_INVALID);
		}
		return device;
	}

	private void attempt(String keyPrefix, long limit) {
		if (rateLimiter != null && !rateLimiter.attempt(keyPrefix + RequestHeaderUtil.getIp(), limit, WealthServiceConstants.LEND_VIEW_WINDOW_SECONDS)) {
			throw new KarthiException(BaseError.SMS_RATE_LIMITED);
		}
	}

	// One SMS as a bank line, or null when it is not a bank transaction (or its fields are not usable). The reference is made from the sender, the arrival time and the text, so the same SMS
	// sent twice (a retry, or an app that was reinstalled) is the same line. A line the reader is not sure of is held for review.
	private BankLineDto lineOf(SmsMessageDto message, LocalDate today, List<WealthBankSenderEntity> known) {
		if (message == null || message.getSender() == null || message.getBody() == null || message.getSender().length() > WealthServiceConstants.SMS_SENDER_MAX
				|| message.getBody().length() > WealthServiceConstants.SMS_BODY_MAX || message.getBody().isBlank()) {
			LOGGER.info("push skipped | sender=" + (message == null ? "" : message.getSender()) + " | not usable");
			return null;
		}
		LocalDate received = message.getAt() <= 0 ? today : LocalDate.ofInstant(Instant.ofEpochMilli(message.getAt()), ZONE);
		if (received.isAfter(today.plusDays(1))) {
			LOGGER.info("push skipped | sender=" + message.getSender() + " | dated in the future");
			return null;
		}
		String bank = sharedBankOf(message.getSender(), known);
		if (bank == null) {
			bank = SmsAlertParser.bankOf(message.getSender());
		}
		if (bank == null) {
			LOGGER.info("push skipped | sender=" + message.getSender() + " | not a known sender name");
			return null;
		}
		SmsAlertParser.Alert alert = SmsAlertParser.parseAs(bank, message.getBody(), received);
		if (alert == null) {
			LOGGER.info("push skipped | sender=" + message.getSender() + " | not a transaction");
			return null;
		}
		BankLineDto line = new BankLineDto();
		line.setRef(WealthServiceConstants.SMS_REF_PREFIX + digest(message.getSender() + "|" + message.getAt() + "|" + message.getBody()));
		line.setOccurredAt(message.getAt() > 0 ? Instant.ofEpochMilli(message.getAt()).toString() : null);
		line.setBank(alert.bank());
		line.setAccountDigits(alert.lastDigits());
		line.setDay(alert.date());
		line.setDescription(alert.party().isEmpty() ? "Bank SMS" : alert.party());
		line.setCategory(SmsAlertParser.LIABILITY.equals(alert.kind()) ? SmsAlertParser.CARD_PAYMENT_CATEGORY : WealthServiceConstants.SMS_CATEGORY);
		line.setKind(alert.kind());
		line.setAmount(alert.amount());
		line.setBalance(alert.balance());
		line.setDebit(BankAlertParser.EXPENSE.equals(alert.kind()) || SmsAlertParser.LIABILITY.equals(alert.kind()));
		line.setSure(alert.sure());
		line.setSuspicious(LocalDate.parse(alert.date()).isAfter(today.plusDays(1)));
		return line;
	}

	// A due notice (a card bill, an EMI, an autopay) from a bank sender goes to the Bills screen: a card bill sets the card's billed amount; an EMI or autopay is a monthly subscription whose
	// amount and next date follow the latest notice. True when something was noted.
	private boolean noteDue(SmsMessageDto message, LocalDate today, List<WealthBankSenderEntity> known, String userId) {
		if (billDao == null || message == null || message.getSender() == null || message.getBody() == null || message.getBody().length() > WealthServiceConstants.SMS_BODY_MAX) {
			return false;
		}
		String bank = sharedBankOf(message.getSender(), known);
		if (bank == null) {
			bank = SmsAlertParser.bankOf(message.getSender());
		}
		LocalDate received = message.getAt() <= 0 ? today : LocalDate.ofInstant(Instant.ofEpochMilli(message.getAt()), ZONE);
		SmsAlertParser.Due due = SmsAlertParser.parseDue(bank, message.getBody(), received);
		if (due == null) {
			return false;
		}
		final String bankName = bank;
		try {
			PaginationDto owner = new PaginationDto();
			owner.setUserId(userId);
			List<WealthAccountEntity> accounts = accountDao.findByUser(owner).stream()
					.filter(a -> WealthServiceConstants.ACCOUNT_ACTIVE.equals(a.getStatus()) && a.getBankName() != null && a.getBankName().trim().equalsIgnoreCase(bankName)).toList();
			WealthAccountEntity placed = due.lastDigits().isEmpty() ? null
					: accounts.stream().filter(a -> a.getMaskedIdentifier() != null && a.getMaskedIdentifier().replaceAll("\\D", "").endsWith(due.lastDigits())).findFirst().orElse(null);
			if (SmsAlertParser.DUE_CARD.equals(due.kind())) {
				List<WealthAccountEntity> cards = accounts.stream().filter(a -> WealthServiceConstants.SUBTYPE_CREDIT_CARD.equals(a.getSubtypeCode())).toList();
				WealthAccountEntity card = placed != null && WealthServiceConstants.SUBTYPE_CREDIT_CARD.equals(placed.getSubtypeCode()) ? placed : cards.size() == 1 ? cards.get(0) : null;
				if (card == null) {
					LOGGER.info("due notice skipped | sender=" + message.getSender() + " | no single card of that bank");
					return false;
				}
				return noteCardBill(card, due.amount().setScale(2, RoundingMode.HALF_UP), message.getAt(), today, userId);
			}
			String name = cut(due.what() + " (" + bankName + ")", WealthServiceConstants.BILL_NAME_MAX_LENGTH);
			String key = WealthServiceConstants.SMS_BILL_KEY_PREFIX + name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
			WealthSubscriptionEntity entity = new WealthSubscriptionEntity();
			entity.setUserId(userId);
			entity.setProviderKey(key);
			entity.setProviderName(name);
			entity.setMandateKey(key);
			entity.setAmount(due.amount().setScale(2, RoundingMode.HALF_UP));
			entity.setFrequency(WealthServiceConstants.SMS_BILL_FREQUENCY);
			entity.setSourceAccountId(placed == null ? null : placed.getId());
			entity.setNextDueDate(due.dueDate());
			WealthSubscriptionEntity existing = billDao.findSubscriptions(userId).stream().filter(s -> key.equals(s.getProviderKey())).findFirst().orElse(null);
			if (existing == null) {
				return billDao.insertSubscription(entity) != null;
			}
			// the phone sends old messages again: a notice for a bill already paid or closed must not move the next date back
			if (isOldNotice(existing, due.dueDate(), today, userId)) {
				return false;
			}
			entity.setId(existing.getId());
			if (entity.getSourceAccountId() == null) {
				entity.setSourceAccountId(existing.getSourceAccountId());
			}
			boolean changed = billDao.updateSubscription(entity);
			if (changed && existing.getObligationId() != null && !due.dueDate().equals(existing.getNextDueDate())) {
				billDao.skipWaitingBefore(userId, existing.getObligationId(), due.dueDate());
			}
			return changed;
		} catch (RuntimeException e) {
			LOGGER.warn("A due notice was not noted (" + e.getClass().getSimpleName() + ")");
			return false;
		}
	}

	private boolean isOldNotice(WealthSubscriptionEntity existing, String dueDate, LocalDate today, String userId) {
		LocalDate due = LocalDate.parse(dueDate);
		if (existing.getNextDueDate() == null || !due.isBefore(LocalDate.parse(existing.getNextDueDate()))) {
			return false;
		}
		return due.isBefore(today) || (existing.getObligationId() != null && billDao.isClosed(userId, existing.getObligationId(), dueDate));
	}

	// A card's bill from the bank: the figures are brought up to today first, then split into the bill and the rest. An old message sent again, a bill already noted,
	// or one that was partly paid since the bill day changes nothing.
	private boolean noteCardBill(WealthAccountEntity card, BigDecimal bill, long at, LocalDate today, String userId) {
		if (at > 0 && card.getCardAmountsAsOf() != null && at <= card.getCardAmountsAsOf().getTime()) {
			return false;
		}
		card.setUserId(userId);
		CardCycle.Amounts rolled = AccountsServiceImple.rolledAmounts(accountDao, card, today);
		BigDecimal billed = rolled != null ? rolled.billed() : card.getBilledAmount();
		BigDecimal unbilled = rolled != null ? rolled.unbilled() : card.getUnbilledAmount();
		if (billed != null && billed.compareTo(bill) == 0) {
			return false;
		}
		LocalDate billDay = CardCycle.lastBillDay(today, card.getBillDay());
		// a message from before the latest bill day is about an older bill
		if (billDay != null && at > 0 && at < billDay.atStartOfDay(ZONE).toInstant().toEpochMilli()) {
			return false;
		}
		if (billDay != null && accountDao.findCardDays(userId, card.getId(), java.sql.Timestamp.from(billDay.plusDays(1).atStartOfDay(ZONE).toInstant())).stream()
				.anyMatch(d -> d.getPaid() != null && d.getPaid().signum() > 0)) {
			return false;
		}
		CardCycle.Amounts split = CardCycle.split(billed, unbilled, bill);
		WealthAccountEntity change = new WealthAccountEntity();
		change.setUserId(userId);
		change.setId(card.getId());
		change.setCreditLimit(card.getCreditLimit());
		change.setBilledAmount(split.billed());
		change.setUnbilledAmount(split.unbilled());
		return accountDao.updateCard(change) != null;
	}

	// A sender name this user suggested and that now carries a readable bank transaction has proved itself: it is approved for everyone without waiting for the admin.
	private void learnSender(SmsMessageDto message, List<WealthBankSenderEntity> known, String userId) {
		String upper = message.getSender().toUpperCase(Locale.ROOT);
		for (WealthBankSenderEntity row : known) {
			if (WealthServiceConstants.SMS_SENDER_PENDING.equals(row.getStatus()) && row.getId() != null && row.getSenderName() != null && !row.getSenderName().isBlank()
					&& upper.contains(row.getSenderName().trim().toUpperCase(Locale.ROOT))) {
				if (senderDao.decide(row.getId(), WealthServiceConstants.SMS_SENDER_APPROVED, userId)) {
					row.setStatus(WealthServiceConstants.SMS_SENDER_APPROVED);
					LOGGER.info("sender learned | " + row.getSenderName() + " -> " + row.getBankName());
				}
				return;
			}
		}
	}

	// The bank of the first shared sender name (approved, or pending from this user) the sender id holds, or null: the bank name is the one on the user's accounts.
	private static String sharedBankOf(String sender, List<WealthBankSenderEntity> known) {
		String upper = sender.toUpperCase(Locale.ROOT);
		for (WealthBankSenderEntity row : known) {
			if (row.getSenderName() != null && !row.getSenderName().isBlank() && row.getBankName() != null && upper.contains(row.getSenderName().trim().toUpperCase(Locale.ROOT))) {
				return row.getBankName().trim();
			}
		}
		return null;
	}

	// A card repayment SMS has no card digits: it goes to the owner's one active credit card of that bank. With none or several it is held for review instead.
	private void placeOnCard(BankLineDto line, String userId) {
		boolean noDigits = line.getAccountDigits() == null || line.getAccountDigits().isBlank();
		if (!SmsAlertParser.TRANSFER.equals(line.getKind()) || !noDigits) {
			return;
		}
		PaginationDto owner = new PaginationDto();
		owner.setUserId(userId);
		List<String> cards = accountDao.findByUser(owner).stream().filter(account -> WealthServiceConstants.ACCOUNT_ACTIVE.equals(account.getStatus())
				&& WealthServiceConstants.SUBTYPE_CREDIT_CARD.equals(account.getSubtypeCode()) && account.getBankName() != null && account.getBankName().trim().equalsIgnoreCase(line.getBank()))
				.map(WealthAccountEntity::getId).toList();
		if (cards.size() == 1) {
			line.setAccountId(cards.get(0));
		} else {
			line.setSure(false);
		}
	}

	private static String digest(String text) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)), 0, 12);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	// The SHA-256 of the token as base64url without padding; only this is stored.
	static String hashOf(String token) {
		try {
			return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
