package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;

// Service to service, not for users: no token, the caller (the BFF) shows the shared service key (WEALTH_SERVICE_KEY). The BFF's once-a-minute tick for the daily stock evidence job.
@RequestMapping(WealthServiceConstants.INTERNAL_EVIDENCE_BASE)
public interface IfInternalEvidenceContract {

	// 1 when today's run was started by this tick, otherwise 0 (off, weekend, too early, or already run today).
	@PostMapping(WealthServiceConstants.INTERNAL_EVIDENCE_RUN_DUE)
	ResponseEntity<ApiResponse<Integer, Void>> runDue(@RequestHeader(value = WealthServiceConstants.HEADER_SERVICE_KEY, required = false) String serviceKey) throws KarthiException;
}
