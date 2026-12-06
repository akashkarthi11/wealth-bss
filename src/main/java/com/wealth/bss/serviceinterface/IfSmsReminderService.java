package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.people.ReminderSendRequestDto;
import com.wealth.common.model.dto.people.ReminderSendResultDto;

public interface IfSmsReminderService {

	// Queues one SMS reminder for the owner's phone to send. Nothing is sent by the server; the answer says queued or why not (phone_offline, no_mobile, daily_limit, already_today, nothing_owed, already_queued for a held-back one).
	ReminderSendResultDto queue(ReminderSendRequestDto request);

	// With a sendOn day the message is only held back; on that day, when the phone checks in, it is re-checked and released (or cancelled with a reason). Does not need a signed-in user.
	void activateDue(String userId);

	// Whether a phone that can send SMS checked in recently (twice its check-in interval, 30 to 150 minutes).
	boolean isPhoneReady();

	// Takes a message back while it is still waiting for the phone, and gives the person's day back.
	Boolean cancel(IdRequestDto request);

	// Queues a test message to the owner's own profile mobile number, so the phone can be checked before any reminder goes to a person.
	ReminderSendResultDto queueTest();
}
