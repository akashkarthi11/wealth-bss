package com.wealth.bss.contract;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.open.OpenBankRateDto;
import com.wealth.common.model.dto.open.OpenMenuDto;

// Public: no sign-in, read only, nothing about any user.
@RequestMapping(WealthServiceConstants.OPEN_BASE)
public interface IfOpenServiceContract {

	@PostMapping(WealthServiceConstants.OPEN_MENU)
	ResponseEntity<ApiResponse<List<OpenMenuDto>, Void>> menu() throws KarthiException;

	@PostMapping(WealthServiceConstants.OPEN_BANK_RATES)
	ResponseEntity<ApiResponse<List<OpenBankRateDto>, Void>> bankRates() throws KarthiException;
}
