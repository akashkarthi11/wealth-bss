package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;

// Service to service, not for users: no token, the caller (the BFF) shows the shared service key (WEALTH_SERVICE_KEY). The BFF's once-a-minute tick for the order block scan.
@RequestMapping(WealthServiceConstants.INTERNAL_ORDER_BLOCK_BASE)
public interface IfInternalOrderBlockContract {

	// 1 when this tick started a scan, otherwise 0.
	@PostMapping(WealthServiceConstants.INTERNAL_ORDER_BLOCK_RUN_DUE)
	ResponseEntity<ApiResponse<Integer, Void>> runDue(@RequestHeader(value = WealthServiceConstants.HEADER_SERVICE_KEY, required = false) String serviceKey) throws KarthiException;
}
