package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.customer.LoginResponseDto;
import com.wealth.common.model.dto.passkey.PasskeyFinishRequestDto;
import com.wealth.common.model.dto.passkey.PasskeyListDto;
import com.wealth.common.model.dto.passkey.PasskeyStartDto;
import com.wealth.common.model.dto.passkey.PasskeyStartRequestDto;

// Passkeys (WebAuthn): sign in without a password, and the signed-in user's own passkeys. A failure of any ceremony is always PASSKEY_FAILED and never says why.
public interface IfPasskeyService {

	// Signed in: the options for making a new passkey.
	PasskeyStartDto registerStart(PasskeyStartRequestDto request);

	// Signed in: checks the browser's answer, keeps the passkey, returns the user's passkeys.
	PasskeyListDto registerFinish(PasskeyFinishRequestDto request);

	// Public: the options for signing in (no email typed: the browser offers the passkeys it holds for this site).
	PasskeyStartDto loginStart(PasskeyStartRequestDto request);

	// Public: checks the browser's answer and returns the same session as a password sign-in.
	LoginResponseDto loginFinish(PasskeyFinishRequestDto request);

	PasskeyListDto list();

	// Only the caller's own passkey; PASSKEY_NOT_FOUND otherwise.
	PasskeyListDto remove(IdRequestDto request);
}
