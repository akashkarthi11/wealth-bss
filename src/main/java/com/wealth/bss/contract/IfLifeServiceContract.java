package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.life.LifeViewDto;

// AI Life, for any signed-in user: only the caller's own rows are read.
@RequestMapping(WealthServiceConstants.LIFE_BASE)
public interface IfLifeServiceContract {

	@PostMapping(WealthServiceConstants.LIFE_VIEW)
	ResponseEntity<ApiResponse<LifeViewDto, Void>> view() throws KarthiException;

	@PostMapping(WealthServiceConstants.LIFE_PLAN)
	ResponseEntity<ApiResponse<LifeViewDto, Void>> plan() throws KarthiException;
}
