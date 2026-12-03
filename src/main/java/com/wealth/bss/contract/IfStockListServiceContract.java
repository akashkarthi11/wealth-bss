package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.invest.StockListDto;
import com.wealth.common.model.dto.invest.StockSearchRequestDto;

// The list of every listed share. Signed-in users; the list is the same for everyone.
@RequestMapping(WealthServiceConstants.STOCKS_BASE)
public interface IfStockListServiceContract {

	@PostMapping(WealthServiceConstants.STOCKS_SEARCH)
	ResponseEntity<ApiResponse<StockListDto, Void>> search(@RequestBody StockSearchRequestDto request) throws KarthiException;
}
