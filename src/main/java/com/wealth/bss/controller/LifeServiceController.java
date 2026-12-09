package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfLifeServiceContract;
import com.wealth.bss.serviceinterface.IfLifeService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.life.LifePlannerAnswersDto;
import com.wealth.common.model.dto.life.LifePlannerDto;
import com.wealth.common.model.dto.life.LifePlannerResultDto;
import com.wealth.common.model.dto.life.LifeViewDto;

@RestController
public class LifeServiceController implements IfLifeServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(LifeServiceController.class);

	private final IfLifeService lifeService;
	private final ApiResponseTemplate responseTemplate;

	public LifeServiceController(IfLifeService lifeService, ApiResponseTemplate responseTemplate) {
		this.lifeService = lifeService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<LifeViewDto, Void>> view() throws KarthiException {
		LOGGER.info("Entering AI Life view");
		return responseTemplate.apires(lifeService.view(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<LifeViewDto, Void>> plan() throws KarthiException {
		LOGGER.info("Entering AI Life plan");
		return responseTemplate.apires(lifeService.plan(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<LifePlannerDto, Void>> plannerView() throws KarthiException {
		LOGGER.info("Entering AI Life planner view");
		return responseTemplate.apires(lifeService.plannerView(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<LifePlannerResultDto, Void>> plannerCalc(LifePlannerAnswersDto answers) throws KarthiException {
		LOGGER.info("Entering AI Life planner calc");
		return responseTemplate.apires(lifeService.plannerCalc(answers), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<LifePlannerResultDto, Void>> plannerSave(LifePlannerAnswersDto answers) throws KarthiException {
		LOGGER.info("Entering AI Life planner save");
		return responseTemplate.apires(lifeService.plannerSave(answers), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<LifePlannerDto, Void>> plannerDelete() throws KarthiException {
		LOGGER.info("Entering AI Life planner delete");
		return responseTemplate.apires(lifeService.plannerDelete(), BaseError.Success);
	}
}
