package com.wealth.bss.contract;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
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

// The device calls need a signed-in user. The push is public (the interceptor lets the /sms-ingest prefix through): the phone's secret token travels in the body and is checked first.
public interface IfSmsServiceContract {

	@PostMapping(WealthServiceConstants.SMS_DEVICE_CREATE)
	ResponseEntity<ApiResponse<SmsDeviceDto, Void>> createDevice(@RequestBody SmsDeviceCreateRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.SMS_DEVICE_LIST)
	ResponseEntity<ApiResponse<List<SmsDeviceDto>, Void>> listDevices() throws KarthiException;

	@PostMapping(WealthServiceConstants.SMS_DEVICE_REVOKE)
	ResponseEntity<ApiResponse<Boolean, Void>> revokeDevice(@RequestBody IdRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.SMS_PUSH)
	ResponseEntity<ApiResponse<SmsPushResultDto, Void>> push(@RequestBody SmsPushRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.SMS_BANKS)
	ResponseEntity<ApiResponse<List<SmsBankDto>, Void>> banks(@RequestBody SmsTokenRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.SMS_OUTBOX)
	ResponseEntity<ApiResponse<SmsOutboxResultDto, Void>> outbox(@RequestBody SmsTokenRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.SMS_SENT)
	ResponseEntity<ApiResponse<Boolean, Void>> sent(@RequestBody SmsSentRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.SMS_SUGGEST)
	ResponseEntity<ApiResponse<SmsBankDto, Void>> suggest(@RequestBody SmsSuggestRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.SMS_SENDERS_LIST)
	ResponseEntity<ApiResponse<List<SmsSenderDto>, Void>> listSenders() throws KarthiException;

	@PostMapping(WealthServiceConstants.SMS_SENDERS_DECIDE)
	ResponseEntity<ApiResponse<SmsSenderDto, Void>> decideSender(@RequestBody SmsSenderDecideRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.SMS_SENDERS_ADD)
	ResponseEntity<ApiResponse<SmsSenderDto, Void>> addSender(@RequestBody SmsSenderAddRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.SMS_SENDERS_UPDATE)
	ResponseEntity<ApiResponse<SmsSenderDto, Void>> updateSender(@RequestBody SmsSenderUpdateRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.SMS_SENDERS_DELETE)
	ResponseEntity<ApiResponse<Void, Void>> deleteSender(@RequestBody IdRequestDto request) throws KarthiException;
}
