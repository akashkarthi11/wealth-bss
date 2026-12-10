package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.invest.OrderBlockBoardDto;
import com.wealth.common.model.dto.invest.OrderBlockRequestDto;
import com.wealth.common.model.dto.invest.OrderBlockResultDto;

// Needs the Order Blocks menu. Writes nothing.
public interface IfOrderBlockService {

	// The recent candles of one share and the order blocks found in them, read from Angel One with the signed-in user's own login.
	OrderBlockResultDto scan(OrderBlockRequestDto request);

	// The latest scan of every share in the list (made by the scan job), best score first.
	OrderBlockBoardDto board();
}
