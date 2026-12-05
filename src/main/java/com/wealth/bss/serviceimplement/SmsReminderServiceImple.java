package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthPeopleDao;
import com.wealth.bss.common.model.dao.IfWealthSmsOutboxDao;
import com.wealth.bss.common.model.dao.IfWealthUserDao;
import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthSmsOutboxEntity;
import com.wealth.bss.common.model.entity.WealthUserEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfPeopleService;
import com.wealth.bss.serviceinterface.IfSmsReminderService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.people.PeopleOverviewDto;
import com.wealth.common.model.dto.people.PersonDto;
import com.wealth.common.model.dto.people.ReminderOutcomeDto;
import com.wealth.common.model.dto.people.ReminderSendRequestDto;
import com.wealth.common.model.dto.people.ReminderSendResultDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// SMS reminders sent by the owner's own phone. The server only queues a message from one fixed template (no free text); the Wealth SMS app takes it on its next check-in and reports back.
// It shares the email reminder's once-a-day claim on the person, gives it back when the message is cancelled or fails, and never queues unless a phone that can send checked in recently (twice its check-in interval, 30 to 150 minutes).
@Service
public class SmsReminderServiceImple implements IfSmsReminderService {

	private static final KarthiLogger LOGGER = new KarthiLogger(SmsReminderServiceImple.class);
	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
	private static final Pattern ID_SHAPE = Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
	private static final Pattern UPI_ID = Pattern.compile("^[A-Za-z0-9._-]{2,}@[A-Za-z][A-Za-z0-9]{1,}$");
	private static final Pattern PUBLIC_URL = Pattern.compile("^https?://[^\\s/?#]+$");
	private static final String KIND_REMINDER = "reminder";
	private static final String KIND_TEST = "test";

	private final IfPeopleService peopleService;
	private final IfWealthPeopleDao peopleDao;
	private final IfWealthSmsOutboxDao outboxDao;
	private final IfWealthUserDao userDao;
	private final IfNexusReadService nexusReadService;
	private final String publicUrl;
	private final Clock clock;

	@Autowired
	public SmsReminderServiceImple(IfPeopleService peopleService, IfWealthPeopleDao peopleDao, IfWealthSmsOutboxDao outboxDao, IfWealthUserDao userDao, IfNexusReadService nexusReadService,
			@Value("${WEALTH_PUBLIC_URL:}") String publicUrl) {
		this(peopleService, peopleDao, outboxDao, userDao, nexusReadService, publicUrl, Clock.systemUTC());
	}

	SmsReminderServiceImple(IfPeopleService peopleService, IfWealthPeopleDao peopleDao, IfWealthSmsOutboxDao outboxDao, IfWealthUserDao userDao, IfNexusReadService nexusReadService, String publicUrl,
			Clock clock) {
		this.peopleService = peopleService;
		this.peopleDao = peopleDao;
		this.outboxDao = outboxDao;
		this.userDao = userDao;
		this.nexusReadService = nexusReadService;
		String trimmed = publicUrl == null ? "" : publicUrl.trim().replaceAll("/+$", "");
		this.publicUrl = PUBLIC_URL.matcher(trimmed).matches() ? trimmed : "";
		this.clock = clock;
	}

	@Override
	public ReminderSendResultDto queue(ReminderSendRequestDto request) {
		String methodName = "queueSms";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String personId = request == null || request.getPersonId() == null ? "" : request.getPersonId().trim();
		if (!ID_SHAPE.matcher(personId).matches()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String userId = RequestHeaderUtil.getUserId();
		Instant now = clock.instant();
		giveBack(userId, outboxDao.reapStale(userId, Timestamp.from(now.minus(Duration.ofMinutes(WealthServiceConstants.SMS_OUTBOX_STALE_MINUTES)))));
		PeopleOverviewDto overview = peopleService.refresh();
		PersonDto person = overview.getPeople().stream().filter(p -> personId.equals(p.getId())).findFirst().orElseThrow(() -> new KarthiException(BaseError.PERSON_NOT_FOUND));
		ReminderSendResultDto result = new ReminderSendResultDto();
		result.setConfigured(true);
		boolean owes = !person.isHidden() && WealthServiceConstants.PEOPLE_STATUS_OPEN.equals(person.getStatus()) && person.getOwed() != null && person.getOwed().signum() > 0;
		String refusal = null;
		if (!owes) {
			refusal = "nothing_owed";
		} else if (person.getMobile() == null || person.getMobile().isBlank()) {
			refusal = "no_mobile";
		} else if (outboxDao.countSendingPhones(userId, Timestamp.from(now.minus(Duration.ofMinutes(WealthServiceConstants.SMS_PHONE_FRESH_MINUTES)))) == 0) {
			refusal = "phone_offline";
		}
		Timestamp dayStart = Timestamp.from(LocalDate.now(clock.withZone(IST)).atStartOfDay(IST).toInstant());
		if (refusal == null && outboxDao.countSince(userId, dayStart) >= WealthServiceConstants.SMS_OUTBOX_PER_DAY) {
			refusal = "daily_limit";
		}
		if (refusal == null && !peopleDao.claimReminder(userId, personId, dayStart)) {
			refusal = "already_today";
		}
		if (refusal != null) {
			result.getOutcomes().add(outcome(person.getId(), person.getName(), refusal, null));
			LOGGER.info(WealthServiceConstants.EXITING + methodName + " | refused=" + refusal);
			return result;
		}
		String id;
		try {
			id = outboxDao.insert(userId, personId, person.getMobile(), body(userId, person.getOwed()), KIND_REMINDER, person.getLastRemindedAt());
		} catch (RuntimeException e) {
			peopleDao.releaseReminder(userId, personId, person.getLastRemindedAt());
			throw e;
		}
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_PEOPLE, userId);
		result.setQueued(1);
		result.getOutcomes().add(outcome(person.getId(), person.getName(), "queued", id));
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | queued");
		return result;
	}

	@Override
	public boolean isPhoneReady() {
		return outboxDao.countSendingPhones(RequestHeaderUtil.getUserId(), Timestamp.from(clock.instant().minus(Duration.ofMinutes(WealthServiceConstants.SMS_PHONE_FRESH_MINUTES)))) > 0;
	}

	@Override
	public Boolean cancel(IdRequestDto request) {
		String methodName = "cancelSms";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		if (request == null || request.getId() == null || !ID_SHAPE.matcher(request.getId()).matches()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String userId = RequestHeaderUtil.getUserId();
		WealthSmsOutboxEntity row = outboxDao.cancel(userId, request.getId());
		if (row == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		giveBack(userId, java.util.List.of(row));
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_PEOPLE, userId);
		return Boolean.TRUE;
	}

	@Override
	public ReminderSendResultDto queueTest() {
		String methodName = "queueTestSms";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = RequestHeaderUtil.getUserId();
		Instant now = clock.instant();
		ReminderSendResultDto result = new ReminderSendResultDto();
		result.setConfigured(true);
		PaginationDto who = new PaginationDto();
		who.setId(userId);
		WealthUserEntity owner = userDao.findById(who);
		String mobile = owner == null || owner.getMobile() == null ? "" : owner.getMobile().replaceAll("[\\s\\-()]", "");
		String refusal = null;
		if (!mobile.matches("^\\+?[0-9]{8,15}$")) {
			refusal = "no_mobile";
		} else if (outboxDao.countSendingPhones(userId, Timestamp.from(now.minus(Duration.ofMinutes(WealthServiceConstants.SMS_PHONE_FRESH_MINUTES)))) == 0) {
			refusal = "phone_offline";
		} else if (outboxDao.countSince(userId, Timestamp.from(LocalDate.now(clock.withZone(IST)).atStartOfDay(IST).toInstant())) >= WealthServiceConstants.SMS_OUTBOX_PER_DAY) {
			refusal = "daily_limit";
		}
		if (refusal != null) {
			result.getOutcomes().add(outcome(null, null, refusal, null));
			return result;
		}
		String id = outboxDao.insert(userId, null, mobile, "Wealth test message: SMS reminders from this phone are ready. Nothing to do.", KIND_TEST, null);
		result.setQueued(1);
		result.getOutcomes().add(outcome(null, null, "queued", id));
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | queued");
		return result;
	}

	// A failed or cancelled reminder gives the person's day back, so the owner can try again (or send the email) the same day.
	void giveBack(String userId, java.util.List<WealthSmsOutboxEntity> rows) {
		for (WealthSmsOutboxEntity row : rows) {
			if (row.getPersonId() != null) {
				peopleDao.releaseReminder(userId, row.getPersonId(), row.getPrevRemindedAt());
			}
		}
	}

	private static ReminderOutcomeDto outcome(String personId, String name, String status, String id) {
		ReminderOutcomeDto out = new ReminderOutcomeDto();
		out.setPersonId(personId);
		out.setName(name);
		out.setStatus(status);
		out.setId(id);
		return out;
	}

	// The one template. Plain letters and "Rs." keep it in the basic SMS alphabet (160 characters a part). The pay link goes in only when the owner has a UPI ID and the server knows its public address;
	// a link is dropped rather than cut when the text would pass 300 characters.
	String body(String userId, BigDecimal owed) {
		PaginationDto who = new PaginationDto();
		who.setId(userId);
		WealthUserEntity owner = userDao.findById(who);
		String name = owner == null || owner.getDisplayName() == null || owner.getDisplayName().isBlank() ? "Wealth" : owner.getDisplayName().trim().replaceAll("[\\u0000-\\u001f]", " ");
		String amount = "Rs." + String.format(Locale.ENGLISH, "%,.2f", owed);
		String upi = owner == null || owner.getUpiId() == null ? "" : owner.getUpiId().trim();
		String plain = name + ": " + amount + " is pending with me. - Wealth";
		if (!publicUrl.isEmpty() && UPI_ID.matcher(upi).matches()) {
			String link = publicUrl + "/pay?pa=" + encode(upi) + (name.equals("Wealth") ? "" : "&pn=" + encode(name)) + "&am=" + String.format(Locale.ENGLISH, "%.2f", owed) + "&tn=Repayment";
			String withLink = name + ": " + amount + " is pending with me. Pay here " + link + " - Wealth";
			if (withLink.length() <= WealthServiceConstants.SMS_OUTBOX_BODY_MAX) {
				return withLink;
			}
		}
		return plain.length() > WealthServiceConstants.SMS_OUTBOX_BODY_MAX ? plain.substring(0, WealthServiceConstants.SMS_OUTBOX_BODY_MAX) : plain;
	}

	private static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
	}
}
