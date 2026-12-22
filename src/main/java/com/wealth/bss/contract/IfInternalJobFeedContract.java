package com.wealth.bss.contract;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.jobs.JobFeedBatchDto;
import com.wealth.common.model.dto.jobs.JobFeedTargetDto;

// Service to service, not for users: no token, the caller (the BFF) shows the shared service key (WEALTH_SERVICE_KEY). The BFF's nightly job feed run.
@RequestMapping(WealthServiceConstants.INTERNAL_JOB_FEED_BASE)
public interface IfInternalJobFeedContract {

	@PostMapping(WealthServiceConstants.INTERNAL_JOB_FEED_TARGETS)
	ResponseEntity<ApiResponse<List<JobFeedTargetDto>, Void>> targets(@RequestHeader(value = WealthServiceConstants.HEADER_SERVICE_KEY, required = false) String serviceKey) throws KarthiException;

	@PostMapping(WealthServiceConstants.INTERNAL_JOB_FEED_INGEST)
	ResponseEntity<ApiResponse<Integer, Void>> ingest(@RequestHeader(value = WealthServiceConstants.HEADER_SERVICE_KEY, required = false) String serviceKey, @RequestBody JobFeedBatchDto batch)
			throws KarthiException;
}
