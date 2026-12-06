package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.account.NetWorthHistoryDto;
import com.wealth.common.model.dto.account.NetWorthHistoryRequestDto;

// Signed-in users; every query filters by the user in the token.
@RequestMapping(WealthServiceConstants.ACCOUNTS_BASE)
public interface IfNetWorthServiceContract {

	@PostMapping(WealthServiceConstants.NET_WORTH_HISTORY)
	ResponseEntity<ApiResponse<NetWorthHistoryDto, Void>> history(@RequestBody NetWorthHistoryRequestDto request) throws KarthiException;
}
