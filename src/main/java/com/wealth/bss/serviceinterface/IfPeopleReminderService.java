package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.people.ReminderSendRequestDto;
import com.wealth.common.model.dto.people.ReminderSendResultDto;

public interface IfPeopleReminderService {

	// Whether an email sender is set on the server.
	boolean isConfigured();

	// Emails the reminder to one person, or to everyone who owes money and has an email address; at most one per person per day.
	ReminderSendResultDto sendEmails(ReminderSendRequestDto request);
}
