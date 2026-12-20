package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.tax.TaxInputsDto;
import com.wealth.common.model.dto.tax.TaxRequestDto;
import com.wealth.common.model.dto.tax.TaxSummaryDto;

// The signed-in user's tax estimate. Every call is for the caller's own data.
@RequestMapping(WealthServiceConstants.TAX_BASE)
public interface IfTaxServiceContract {

	@PostMapping(WealthServiceConstants.TAX_SUMMARY)
	ResponseEntity<ApiResponse<TaxSummaryDto, Void>> summary(@RequestBody TaxRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.TAX_INPUTS_SAVE)
	ResponseEntity<ApiResponse<TaxSummaryDto, Void>> saveInputs(@RequestBody TaxInputsDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.TAX_HOLDING_DATE_SAVE)
	ResponseEntity<ApiResponse<TaxSummaryDto, Void>> saveHoldingDate(@RequestBody com.wealth.common.model.dto.tax.TaxHoldingDateDto request) throws KarthiException;
}
