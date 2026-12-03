package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.advisor.DiscoverListDto;

// AI Discover, for any signed-in user: the shares that passed and where the search stands. The quantity of each share is the caller's own.
@RequestMapping(WealthServiceConstants.ADVISOR_BASE)
public interface IfStockDiscoveryServiceContract {

	@PostMapping(WealthServiceConstants.ADVISOR_DISCOVER)
	ResponseEntity<ApiResponse<DiscoverListDto, Void>> discover() throws KarthiException;
}
