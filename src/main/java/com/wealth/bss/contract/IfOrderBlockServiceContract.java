package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.invest.OrderBlockBoardDto;
import com.wealth.common.model.dto.invest.OrderBlockRequestDto;
import com.wealth.common.model.dto.invest.OrderBlockResultDto;

// Not public: the interceptor needs a valid token, and the service checks the menu.
@RequestMapping(WealthServiceConstants.ORDER_BLOCK_BASE)
public interface IfOrderBlockServiceContract {

	@PostMapping(WealthServiceConstants.ORDER_BLOCK_SCAN)
	ResponseEntity<ApiResponse<OrderBlockResultDto, Void>> scan(@RequestBody OrderBlockRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ORDER_BLOCK_BOARD)
	ResponseEntity<ApiResponse<OrderBlockBoardDto, Void>> board() throws KarthiException;
}
