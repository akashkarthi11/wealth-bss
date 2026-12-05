package com.wealth.bss.serviceinterface;

import java.util.List;

import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.sms.SmsDeviceCreateRequestDto;
import com.wealth.common.model.dto.sms.SmsDeviceDto;
import com.wealth.common.model.dto.sms.SmsPushRequestDto;
import com.wealth.common.model.dto.sms.SmsPushResultDto;
import com.wealth.common.model.dto.sms.SmsBankDto;
import com.wealth.common.model.dto.sms.SmsOutboxResultDto;
import com.wealth.common.model.dto.sms.SmsSentRequestDto;
import com.wealth.common.model.dto.sms.SmsSenderAddRequestDto;
import com.wealth.common.model.dto.sms.SmsSenderDecideRequestDto;
import com.wealth.common.model.dto.sms.SmsSenderDto;
import com.wealth.common.model.dto.sms.SmsSenderUpdateRequestDto;
import com.wealth.common.model.dto.sms.SmsSuggestRequestDto;
import com.wealth.common.model.dto.sms.SmsTokenRequestDto;

// Reading bank SMS like Gmail: a user links a phone (the phone app gets a secret token) and the phone sends each bank SMS, which is read into a transaction by the same import as a Gmail alert.
public interface IfSmsService {

	// Links a phone for the signed-in user. The token is in the answer once and only its hash is kept. SMS_LABEL_INVALID, SMS_DEVICE_LIMIT.
	SmsDeviceDto createDevice(SmsDeviceCreateRequestDto request);

	// The user's linked phones (never the token).
	List<SmsDeviceDto> listDevices();

	// Removes a linked phone; its token stops working at once. SMS_DEVICE_NOT_FOUND.
	Boolean revokeDevice(IdRequestDto request);

	// Public: the phone's token is in the body. Reads up to 50 messages; a message that is not a bank transaction is counted and dropped (its text is never stored).
	// SMS_TOKEN_INVALID for an unknown or removed token, SMS_PUSH_INVALID for a bad body, SMS_RATE_LIMITED.
	SmsPushResultDto push(SmsPushRequestDto request);

	// Public: the phone's token is in the body. The owner's active banks, each with the shared sender names to read (approved, plus the owner's own pending
	// suggestions). SMS_TOKEN_INVALID, SMS_RATE_LIMITED.
	List<SmsBankDto> banks(SmsTokenRequestDto request);

	// Public: the phone's token is in the body. Hands the phone the SMS reminders waiting for it (a few at a time, only when the phone says it can send) and notes what the phone reported about itself.
	SmsOutboxResultDto outbox(SmsTokenRequestDto request);

	// Public: the phone reports which reminders went out and which failed (a failed one gives the person's day back).
	Boolean sent(SmsSentRequestDto request);

	// Public: the phone suggests a sender name for one of the owner's banks. It is pending (usable by the owner at once) until an admin decides.
	// SMS_BANK_UNKNOWN when the bank is not the owner's, SMS_SENDER_INVALID for a bad name, SMS_TOKEN_INVALID, SMS_RATE_LIMITED.
	SmsBankDto suggest(SmsSuggestRequestDto request);

	// Admin: every shared sender row, pending first. ADMIN_ONLY_ACTION.
	List<SmsSenderDto> listSenders();

	// Admin: approve or reject a pending row. SMS_SENDER_NOT_FOUND when it is not pending.
	SmsSenderDto decideSender(SmsSenderDecideRequestDto request);

	// Admin: add an approved sender name for a bank word. SMS_SENDER_INVALID.
	SmsSenderDto addSender(SmsSenderAddRequestDto request);

	// Admin: change the bank word or sender name of a row. SMS_SENDER_INVALID when the pair already exists, SMS_SENDER_NOT_FOUND.
	SmsSenderDto updateSender(SmsSenderUpdateRequestDto request);

	// Admin: remove a row whatever its status. SMS_SENDER_NOT_FOUND.
	void deleteSender(IdRequestDto request);
}
