package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.admin.UpstoxSaveRequestDto;
import com.wealth.common.model.dto.admin.UpstoxSessionRequestDto;
import com.wealth.common.model.dto.admin.UpstoxStatusDto;

// The signed-in user's own Upstox connection. Not admin only: every call is for the caller's own keys.
@RequestMapping(WealthServiceConstants.UPSTOX_BASE)
public interface IfUpstoxServiceContract {

	@PostMapping(WealthServiceConstants.BROKER_STATUS)
	ResponseEntity<ApiResponse<UpstoxStatusDto, Void>> status() throws KarthiException;

	@PostMapping(WealthServiceConstants.BROKER_SAVE)
	ResponseEntity<ApiResponse<UpstoxStatusDto, Void>> save(@RequestBody UpstoxSaveRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.UPSTOX_SESSION)
	ResponseEntity<ApiResponse<UpstoxStatusDto, Void>> session(@RequestBody UpstoxSessionRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.BROKER_FETCH)
	ResponseEntity<ApiResponse<UpstoxStatusDto, Void>> fetch() throws KarthiException;

	@PostMapping(WealthServiceConstants.BROKER_REMOVE)
	ResponseEntity<ApiResponse<Boolean, Void>> remove() throws KarthiException;
}
