package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;

// Service to service, not for users: no token, the caller (the BFF) shows the shared service key (WEALTH_SERVICE_KEY). The BFF's tick for the daily Video ideas run.
@RequestMapping(WealthServiceConstants.INTERNAL_VIDEO_IDEAS_BASE)
public interface IfInternalVideoIdeaContract {

	// 1 when this tick started the day's run, otherwise 0.
	@PostMapping(WealthServiceConstants.INTERNAL_VIDEO_IDEAS_RUN_DUE)
	ResponseEntity<ApiResponse<Integer, Void>> runDue(@RequestHeader(value = WealthServiceConstants.HEADER_SERVICE_KEY, required = false) String serviceKey) throws KarthiException;
}
