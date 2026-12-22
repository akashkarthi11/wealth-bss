package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.jobs.JobProfileDto;
import com.wealth.common.model.dto.jobs.JobResumeRequestDto;
import com.wealth.common.model.dto.jobs.JobResumeSuggestionDto;
import com.wealth.common.model.dto.jobs.JobSearchDto;

// The signed-in user's Job search answers and links. Every call is for the caller's own data.
@RequestMapping(WealthServiceConstants.JOBS_BASE)
public interface IfJobServiceContract {

	@PostMapping(WealthServiceConstants.JOBS_GET)
	ResponseEntity<ApiResponse<JobSearchDto, Void>> get() throws KarthiException;

	@PostMapping(WealthServiceConstants.JOBS_SAVE)
	ResponseEntity<ApiResponse<JobSearchDto, Void>> save(@RequestBody JobProfileDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.JOBS_CLEAR)
	ResponseEntity<ApiResponse<JobSearchDto, Void>> clear() throws KarthiException;

	@PostMapping(WealthServiceConstants.JOBS_ALERTS_FETCH)
	ResponseEntity<ApiResponse<com.wealth.common.model.dto.jobs.JobAlertResultDto, Void>> fetchAlerts() throws KarthiException;

	@PostMapping(WealthServiceConstants.JOBS_HIDE)
	ResponseEntity<ApiResponse<JobSearchDto, Void>> hide(@RequestBody IdRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.JOBS_RESUME_PARSE)
	ResponseEntity<ApiResponse<JobResumeSuggestionDto, Void>> parseResume(@RequestBody JobResumeRequestDto request) throws KarthiException;
}
