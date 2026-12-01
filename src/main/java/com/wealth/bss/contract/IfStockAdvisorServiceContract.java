package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.advisor.AdvisorListDto;
import com.wealth.common.model.dto.advisor.AdvisorRequestDto;
import com.wealth.common.model.dto.advisor.AdvisorRunDto;
import com.wealth.common.model.dto.advisor.AdvisorScorecardDto;

// Admin only (the service checks the role); every call is about the caller's own holdings and runs.
@RequestMapping(WealthServiceConstants.ADVISOR_BASE)
public interface IfStockAdvisorServiceContract {

	@PostMapping(WealthServiceConstants.ADVISOR_LIST)
	ResponseEntity<ApiResponse<AdvisorListDto, Void>> list() throws KarthiException;

	@PostMapping(WealthServiceConstants.ADVISOR_RUN)
	ResponseEntity<ApiResponse<AdvisorRunDto, Void>> run(@RequestBody AdvisorRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ADVISOR_RUN_ALL)
	ResponseEntity<ApiResponse<AdvisorListDto, Void>> runAll() throws KarthiException;

	@PostMapping(WealthServiceConstants.ADVISOR_DETAIL)
	ResponseEntity<ApiResponse<AdvisorRunDto, Void>> detail(@RequestBody AdvisorRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ADVISOR_SCORECARD)
	ResponseEntity<ApiResponse<AdvisorScorecardDto, Void>> scorecard() throws KarthiException;
}
