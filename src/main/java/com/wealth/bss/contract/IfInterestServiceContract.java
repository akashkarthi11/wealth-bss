package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.interest.InterestAccountRequestDto;
import com.wealth.common.model.dto.interest.InterestAccountResultDto;
import com.wealth.common.model.dto.interest.InterestViewDto;

// Not public: the interceptor needs a valid token, and every call acts on the caller's own accounts.
@RequestMapping(WealthServiceConstants.INTEREST_BASE)
public interface IfInterestServiceContract {

	@PostMapping(WealthServiceConstants.INTEREST_VIEW)
	ResponseEntity<ApiResponse<InterestViewDto, Void>> view() throws KarthiException;

	@PostMapping(WealthServiceConstants.INTEREST_ACCOUNT_UPDATE)
	ResponseEntity<ApiResponse<InterestAccountResultDto, Void>> updateAccount(@RequestBody InterestAccountRequestDto request) throws KarthiException;
}
