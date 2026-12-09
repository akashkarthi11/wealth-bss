package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.invest.HoldingCloseRequestDto;
import com.wealth.common.model.dto.invest.HoldingDto;
import com.wealth.common.model.dto.invest.HoldingSaveRequestDto;
import com.wealth.common.model.dto.invest.InvestmentsDto;
import com.wealth.common.model.dto.invest.PriceHistoryDto;

// Signed-in users. Not public: the interceptor needs a valid token and the query filters by the user in it.
@RequestMapping(WealthServiceConstants.INVESTMENTS_BASE)
public interface IfInvestmentsServiceContract {

	@PostMapping(WealthServiceConstants.INVESTMENTS_LIST)
	ResponseEntity<ApiResponse<InvestmentsDto, Void>> list() throws KarthiException;

	@PostMapping(WealthServiceConstants.INVESTMENTS_HOLDING_SAVE)
	ResponseEntity<ApiResponse<HoldingDto, Void>> saveHolding(@RequestBody HoldingSaveRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.INVESTMENTS_HOLDING_CLOSE)
	ResponseEntity<ApiResponse<InvestmentsDto, Void>> closeHolding(@RequestBody HoldingCloseRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.INVESTMENTS_PRICE_HISTORY)
	ResponseEntity<ApiResponse<PriceHistoryDto, Void>> priceHistory() throws KarthiException;

	@PostMapping(WealthServiceConstants.INVESTMENTS_PRICE_CLOSES)
	ResponseEntity<ApiResponse<com.wealth.common.model.dto.invest.PriceChartDto, Void>> priceCloses(@RequestBody com.wealth.common.model.dto.invest.PriceChartRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.INVESTMENTS_REFRESH)
	ResponseEntity<ApiResponse<InvestmentsDto, Void>> refresh() throws KarthiException;
}
