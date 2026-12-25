package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.admin.BrokerFetchAllDto;
import com.wealth.common.model.dto.admin.BrokerHistoryRequestDto;
import com.wealth.common.model.dto.admin.BrokerHistoryResultDto;
import com.wealth.common.model.dto.admin.BrokerUserSaveRequestDto;
import com.wealth.common.model.dto.admin.BrokerUserStatusDto;

// The signed-in user's own Angel One connection. Not admin only: every call is for the caller's own login.
@RequestMapping(WealthServiceConstants.BROKER_BASE)
public interface IfBrokerUserServiceContract {

	@PostMapping(WealthServiceConstants.BROKER_STATUS)
	ResponseEntity<ApiResponse<BrokerUserStatusDto, Void>> status() throws KarthiException;

	@PostMapping(WealthServiceConstants.BROKER_SAVE)
	ResponseEntity<ApiResponse<BrokerUserStatusDto, Void>> save(@RequestBody BrokerUserSaveRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.BROKER_TEST)
	ResponseEntity<ApiResponse<BrokerUserStatusDto, Void>> test() throws KarthiException;

	@PostMapping(WealthServiceConstants.BROKER_FETCH)
	ResponseEntity<ApiResponse<BrokerUserStatusDto, Void>> fetch() throws KarthiException;

	// Every connected broker of the caller, then all holdings: the one call for all of them.
	@PostMapping(WealthServiceConstants.BROKER_FETCH_ALL)
	ResponseEntity<ApiResponse<BrokerFetchAllDto, Void>> fetchAll() throws KarthiException;

	@PostMapping(WealthServiceConstants.BROKER_HISTORY_STATUS)
	ResponseEntity<ApiResponse<BrokerHistoryResultDto, Void>> historyStatus() throws KarthiException;

	@PostMapping(WealthServiceConstants.BROKER_HISTORY)
	ResponseEntity<ApiResponse<BrokerHistoryResultDto, Void>> history(@RequestBody(required = false) BrokerHistoryRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.BROKER_VALUES)
	ResponseEntity<ApiResponse<BrokerUserSaveRequestDto, Void>> values() throws KarthiException;

	@PostMapping(WealthServiceConstants.BROKER_REMOVE)
	ResponseEntity<ApiResponse<Boolean, Void>> remove() throws KarthiException;
}
