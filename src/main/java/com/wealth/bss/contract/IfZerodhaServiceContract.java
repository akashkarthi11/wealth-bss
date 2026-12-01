package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.admin.ZerodhaSaveRequestDto;
import com.wealth.common.model.dto.admin.ZerodhaSessionRequestDto;
import com.wealth.common.model.dto.admin.ZerodhaStatusDto;

// The signed-in user's own Zerodha connection. Not admin only: every call is for the caller's own keys.
@RequestMapping(WealthServiceConstants.ZERODHA_BASE)
public interface IfZerodhaServiceContract {

	@PostMapping(WealthServiceConstants.BROKER_STATUS)
	ResponseEntity<ApiResponse<ZerodhaStatusDto, Void>> status() throws KarthiException;

	@PostMapping(WealthServiceConstants.BROKER_SAVE)
	ResponseEntity<ApiResponse<ZerodhaStatusDto, Void>> save(@RequestBody ZerodhaSaveRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ZERODHA_SESSION)
	ResponseEntity<ApiResponse<ZerodhaStatusDto, Void>> session(@RequestBody ZerodhaSessionRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.BROKER_FETCH)
	ResponseEntity<ApiResponse<ZerodhaStatusDto, Void>> fetch() throws KarthiException;

	@PostMapping(WealthServiceConstants.BROKER_REMOVE)
	ResponseEntity<ApiResponse<Boolean, Void>> remove() throws KarthiException;
}
