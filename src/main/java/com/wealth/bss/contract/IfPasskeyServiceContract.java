package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.customer.LoginResponseDto;
import com.wealth.common.model.dto.passkey.PasskeyFinishRequestDto;
import com.wealth.common.model.dto.passkey.PasskeyListDto;
import com.wealth.common.model.dto.passkey.PasskeyStartDto;
import com.wealth.common.model.dto.passkey.PasskeyStartRequestDto;

// Passkeys: sign in without a password (public) and the signed-in user's own passkeys.
@RequestMapping(WealthServiceConstants.PASSKEYS_BASE)
public interface IfPasskeyServiceContract {

	@PostMapping(WealthServiceConstants.PASSKEY_REGISTER_START)
	ResponseEntity<ApiResponse<PasskeyStartDto, Void>> registerStart(@RequestBody PasskeyStartRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.PASSKEY_REGISTER_FINISH)
	ResponseEntity<ApiResponse<PasskeyListDto, Void>> registerFinish(@RequestBody PasskeyFinishRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.PASSKEY_LOGIN_START)
	ResponseEntity<ApiResponse<PasskeyStartDto, Void>> loginStart(@RequestBody PasskeyStartRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.PASSKEY_LOGIN_FINISH)
	ResponseEntity<ApiResponse<LoginResponseDto, Void>> loginFinish(@RequestBody PasskeyFinishRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.PASSKEY_LIST)
	ResponseEntity<ApiResponse<PasskeyListDto, Void>> list() throws KarthiException;

	@PostMapping(WealthServiceConstants.PASSKEY_REMOVE)
	ResponseEntity<ApiResponse<PasskeyListDto, Void>> remove(@RequestBody IdRequestDto request) throws KarthiException;
}
