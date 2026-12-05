package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthPeopleDao;
import com.wealth.bss.config.BrevoMailClient;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfPeopleReminderService;
import com.wealth.bss.serviceinterface.IfPeopleService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.people.PeopleOverviewDto;
import com.wealth.common.model.dto.people.PersonDto;
import com.wealth.common.model.dto.people.ReminderOutcomeDto;
import com.wealth.common.model.dto.people.ReminderSendRequestDto;
import com.wealth.common.model.dto.people.ReminderSendResultDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// Email reminders to people who owe the user money. The amount is worked out fresh (not from the cache); one reminder per person per day (IST); a send that fails gives the day back.
@Service
public class PeopleReminderServiceImple implements IfPeopleReminderService {

	private static final KarthiLogger LOGGER = new KarthiLogger(PeopleReminderServiceImple.class);
	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
	private static final Pattern ID_SHAPE = Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
	private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

	private final IfPeopleService peopleService;
	private final IfWealthPeopleDao peopleDao;
	private final IfNexusReadService nexusReadService;
	private final BrevoMailClient mail;
	private final Clock clock;

	@Autowired
	public PeopleReminderServiceImple(IfPeopleService peopleService, IfWealthPeopleDao peopleDao, IfNexusReadService nexusReadService, BrevoMailClient mail) {
		this(peopleService, peopleDao, nexusReadService, mail, Clock.systemUTC());
	}

	PeopleReminderServiceImple(IfPeopleService peopleService, IfWealthPeopleDao peopleDao, IfNexusReadService nexusReadService, BrevoMailClient mail, Clock clock) {
		this.peopleService = peopleService;
		this.peopleDao = peopleDao;
		this.nexusReadService = nexusReadService;
		this.mail = mail;
		this.clock = clock;
	}

	@Override
	public boolean isConfigured() {
		return mail.isConfigured();
	}

	@Override
	public ReminderSendResultDto sendEmails(ReminderSendRequestDto request) {
		String methodName = "sendEmails";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String only = request == null || request.getPersonId() == null || request.getPersonId().isBlank() ? null : request.getPersonId().trim();
		if (only != null && !ID_SHAPE.matcher(only).matches()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		ReminderSendResultDto result = new ReminderSendResultDto();
		result.setConfigured(mail.isConfigured());
		if (!result.isConfigured()) {
			return result;
		}
		String userId = RequestHeaderUtil.getUserId();
		Timestamp dayStart = Timestamp.from(LocalDate.now(clock.withZone(IST)).atStartOfDay(IST).toInstant());
		PeopleOverviewDto overview = peopleService.refresh();
		boolean found = only == null;
		int tried = 0;
		for (PersonDto person : overview.getPeople()) {
			if (only != null && !only.equals(person.getId())) {
				continue;
			}
			found = true;
			boolean owes = !person.isHidden() && WealthServiceConstants.PEOPLE_STATUS_OPEN.equals(person.getStatus()) && person.getOwed() != null && person.getOwed().signum() > 0;
			if (!owes) {
				if (only != null) {
					result.getOutcomes().add(outcome(person, "nothing_owed"));
				}
				continue;
			}
			if (person.getEmail() == null || person.getEmail().isBlank()) {
				result.getOutcomes().add(outcome(person, "no_email"));
				continue;
			}
			if (tried >= WealthServiceConstants.PEOPLE_REMINDER_MAX) {
				result.getOutcomes().add(outcome(person, "limit"));
				continue;
			}
			if (!peopleDao.claimReminder(userId, person.getId(), dayStart)) {
				result.getOutcomes().add(outcome(person, "already_today"));
				continue;
			}
			tried++;
			boolean sent = mail.send(person.getEmail(), person.getName(), subject(person), body(person));
			if (sent) {
				result.setSent(result.getSent() + 1);
			} else {
				peopleDao.releaseReminder(userId, person.getId(), person.getLastRemindedAt());
			}
			result.getOutcomes().add(outcome(person, sent ? "sent" : "failed"));
		}
		if (!found) {
			throw new KarthiException(BaseError.PERSON_NOT_FOUND);
		}
		if (result.getSent() > 0) {
			nexusReadService.evict(WealthServiceConstants.NEXUS_READ_PEOPLE, userId);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | sent=" + result.getSent() + " | asked=" + result.getOutcomes().size());
		return result;
	}

	private static ReminderOutcomeDto outcome(PersonDto person, String status) {
		ReminderOutcomeDto out = new ReminderOutcomeDto();
		out.setPersonId(person.getId());
		out.setName(person.getName());
		out.setStatus(status);
		return out;
	}

	static String amount(BigDecimal value) {
		return WealthServiceConstants.PEOPLE_RUPEE + String.format(Locale.ENGLISH, "%,.2f", value);
	}

	static String subject(PersonDto person) {
		return "Reminder: " + amount(person.getOwed()) + " is pending";
	}

	static String body(PersonDto person) {
		String due = "";
		if (person.getDueOn() != null && !person.getDueOn().isBlank()) {
			try {
				due = " (due " + LocalDate.parse(person.getDueOn().substring(0, 10)).format(DAY) + ")";
			} catch (DateTimeParseException | StringIndexOutOfBoundsException e) {
				due = "";
			}
		}
		return "Hi " + person.getName() + ",\n\nA friendly reminder that " + amount(person.getOwed()) + " is still pending" + due
				+ ".\n\nIf you have already paid, please ignore this message. Thank you!";
	}
}
