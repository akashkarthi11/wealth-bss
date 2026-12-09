package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.life.LifePlannerAnswersDto;
import com.wealth.common.model.dto.life.LifePlannerDto;
import com.wealth.common.model.dto.life.LifePlannerResultDto;
import com.wealth.common.model.dto.life.LifeViewDto;

// AI Life, for any signed-in user: only the caller's own rows are read.
@RequestMapping(WealthServiceConstants.LIFE_BASE)
public interface IfLifeServiceContract {

	@PostMapping(WealthServiceConstants.LIFE_VIEW)
	ResponseEntity<ApiResponse<LifeViewDto, Void>> view() throws KarthiException;

	@PostMapping(WealthServiceConstants.LIFE_PLAN)
	ResponseEntity<ApiResponse<LifeViewDto, Void>> plan() throws KarthiException;

	@PostMapping(WealthServiceConstants.LIFE_PLANNER_VIEW)
	ResponseEntity<ApiResponse<LifePlannerDto, Void>> plannerView() throws KarthiException;

	@PostMapping(WealthServiceConstants.LIFE_PLANNER_CALC)
	ResponseEntity<ApiResponse<LifePlannerResultDto, Void>> plannerCalc(@RequestBody LifePlannerAnswersDto answers) throws KarthiException;

	@PostMapping(WealthServiceConstants.LIFE_PLANNER_SAVE)
	ResponseEntity<ApiResponse<LifePlannerResultDto, Void>> plannerSave(@RequestBody LifePlannerAnswersDto answers) throws KarthiException;

	@PostMapping(WealthServiceConstants.LIFE_PLANNER_DELETE)
	ResponseEntity<ApiResponse<LifePlannerDto, Void>> plannerDelete() throws KarthiException;
}
