package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;

// Service to service, not for users: no token, the caller (the BFF) shows the shared service key (WEALTH_SERVICE_KEY). The BFF's once-a-minute tick for the Gmail timed read.
@RequestMapping(WealthServiceConstants.INTERNAL_GMAIL_BASE)
public interface IfInternalGmailContract {

	// The number of reads started in this tick (0 when the job is off or nobody is due).
	@PostMapping(WealthServiceConstants.INTERNAL_GMAIL_SYNC_DUE)
	ResponseEntity<ApiResponse<Integer, Void>> syncDue(@RequestHeader(value = WealthServiceConstants.HEADER_SERVICE_KEY, required = false) String serviceKey) throws KarthiException;
}
