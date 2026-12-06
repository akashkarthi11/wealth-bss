package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
	private static final SecureRandom RANDOM = new SecureRandom();
	private static final Pattern PUBLIC_URL = Pattern.compile("^https?://[^\\s/?#]+$");
	private static final String KIND_REMINDER = "reminder";
	private static final String KIND_TEST = "test";
	private static final String HELD_BODY = "Scheduled reminder";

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
		LocalDate sendOn = sendOnOf(request.getSendOn());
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
		} else if (sendOn != null) {
			refusal = outboxDao.countWaiting(userId, personId) > 0 ? "already_queued" : null;
		} else if (outboxDao.countSendingPhones(userId, Timestamp.from(now.minus(Duration.ofMinutes(WealthServiceConstants.SMS_PHONE_FRESH_MINUTES)))) == 0) {
			refusal = "phone_offline";
		}
		Timestamp dayStart = Timestamp.from(LocalDate.now(clock.withZone(IST)).atStartOfDay(IST).toInstant());
		if (refusal == null && sendOn == null && outboxDao.countSince(userId, dayStart) >= WealthServiceConstants.SMS_OUTBOX_PER_DAY) {
			refusal = "daily_limit";
		}
		if (refusal == null && sendOn == null && !peopleDao.claimReminder(userId, personId, dayStart)) {
			refusal = "already_today";
		}
		if (refusal != null) {
			result.getOutcomes().add(outcome(person.getId(), person.getName(), refusal, null));
			LOGGER.info(WealthServiceConstants.EXITING + methodName + " | refused=" + refusal);
			return result;
		}
		String id;
		try {
			id = sendOn != null ? outboxDao.insert(userId, personId, person.getMobile(), HELD_BODY, KIND_REMINDER, null, java.sql.Date.valueOf(sendOn))
					: outboxDao.insert(userId, personId, person.getMobile(), body(userId, personId, person.getOwed()), KIND_REMINDER, person.getLastRemindedAt(), null);
		} catch (RuntimeException e) {
			if (sendOn == null) {
				peopleDao.releaseReminder(userId, personId, person.getLastRemindedAt());
			}
			throw e;
		}
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_PEOPLE, userId);
		result.setQueued(1);
		result.getOutcomes().add(outcome(person.getId(), person.getName(), "queued", id));
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | queued");
		return result;
	}

	// The day to send on; null means now (nothing chosen, or today). A past day or one beyond the limit is refused.
	private LocalDate sendOnOf(String text) {
		if (text == null || text.isBlank()) {
			return null;
		}
		LocalDate day;
		try {
			day = LocalDate.parse(text.trim());
		} catch (java.time.format.DateTimeParseException e) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		LocalDate today = LocalDate.now(clock.withZone(IST));
		if (day.isBefore(today) || day.isAfter(today.plusDays(WealthServiceConstants.SMS_SCHEDULE_MAX_DAYS))) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return day.equals(today) ? null : day;
	}

	// Run when the owner's phone checks in, but only from 9 am IST so nobody is texted in the night.// Run when the owner's phone checks in. A held-back reminder whose day has come is checked against today's facts: if nothing is owed any more, the number is gone or the person was already reminded today it is cancelled
	// with the reason; otherwise it gets its final text (fresh link and amount) and the person's day, and the phone is given it. The daily cap still applies: what does not fit waits for the next check-in.
	@Override
	@Transactional
	public void activateDue(String userId) {
		if (clock.instant().atZone(IST).getHour() < WealthServiceConstants.SMS_SCHEDULE_FROM_HOUR) {
			return;
		}
		LocalDate today = LocalDate.now(clock.withZone(IST));
		List<WealthSmsOutboxEntity> due = outboxDao.findDue(userId, java.sql.Date.valueOf(today));
		if (due.isEmpty()) {
			return;
		}
		Timestamp dayStart = Timestamp.from(today.atStartOfDay(IST).toInstant());
		Map<String, PersonDto> people = new HashMap<>();
		for (PersonDto person : peopleService.overviewOf(userId).getPeople()) {
			people.put(person.getId(), person);
		}
		for (WealthSmsOutboxEntity row : due) {
			if (outboxDao.countSince(userId, dayStart) >= WealthServiceConstants.SMS_OUTBOX_PER_DAY) {
				break;
			}
			PersonDto person = people.get(row.getPersonId());
			String drop = null;
			if (person == null || person.isHidden() || !WealthServiceConstants.PEOPLE_STATUS_OPEN.equals(person.getStatus()) || person.getOwed() == null || person.getOwed().signum() <= 0) {
				drop = "Nothing is owed any more";
			} else if (person.getMobile() == null || person.getMobile().isBlank()) {
				drop = "No mobile number";
			} else if (!peopleDao.claimReminder(userId, person.getId(), dayStart)) {
				drop = "Already reminded today";
			}
			if (drop != null) {
				outboxDao.drop(userId, row.getId(), drop);
				continue;
			}
			if (!outboxDao.ready(userId, row.getId(), person.getMobile(), body(userId, person.getId(), person.getOwed()), person.getLastRemindedAt())) {
				peopleDao.releaseReminder(userId, person.getId(), person.getLastRemindedAt());
			}
		}
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_PEOPLE, userId);
		LOGGER.info("sms reminders activated for the day | due=" + due.size());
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
		if (row.getSendOn() == null) {
			giveBack(userId, java.util.List.of(row));
		}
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
		String id = outboxDao.insert(userId, null, mobile, "Wealth test message: SMS reminders from this phone are ready. Nothing to do.", KIND_TEST, null, null);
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

	// The one template, kept to plain letters and "Rs." (basic SMS alphabet, 160 characters a part). It ends with the person's own Wealth page, which shows what is owed and how to pay: a fresh private link
	// is made for each reminder (it replaces the link given to that person before, since only a hash is stored), and sits last so the phone shows it as a tap-to-open link. Without a public address the link is left out.
	String body(String userId, String personId, BigDecimal owed) {
		PaginationDto who = new PaginationDto();
		who.setId(userId);
		WealthUserEntity owner = userDao.findById(who);
		String name = owner == null || owner.getDisplayName() == null || owner.getDisplayName().isBlank() ? "Wealth" : owner.getDisplayName().trim().replaceAll("[\\u0000-\\u001f]", " ");
		String lead = name + ": Rs." + String.format(Locale.ENGLISH, "%,.2f", owed) + " is pending with me.";
		if (!publicUrl.isEmpty()) {
			byte[] bytes = new byte[WealthServiceConstants.SHARE_TOKEN_BYTES];
			RANDOM.nextBytes(bytes);
			String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
			if (peopleDao.setShareToken(userId, personId, PeopleServiceImple.hashOf(token))) {
				String withLink = lead + " Details and pay: " + publicUrl + WealthServiceConstants.SHARE_PATH_PREFIX + token;
				if (withLink.length() <= WealthServiceConstants.SMS_OUTBOX_BODY_MAX) {
					return withLink;
				}
			}
		}
		String plain = lead + " Please pay when you can.";
		return plain.length() > WealthServiceConstants.SMS_OUTBOX_BODY_MAX ? plain.substring(0, WealthServiceConstants.SMS_OUTBOX_BODY_MAX) : plain;
	}
}
