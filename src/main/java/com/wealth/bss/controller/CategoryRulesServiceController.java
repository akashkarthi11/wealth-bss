package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfCategoryRulesServiceContract;
import com.wealth.bss.serviceinterface.IfCategoryRulesService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.transaction.CategoryRenameRequestDto;
import com.wealth.common.model.dto.transaction.CategoryRuleListDto;
import com.wealth.common.model.dto.transaction.CategorySetRequestDto;
import com.wealth.common.model.dto.transaction.CategorySetResultDto;
import com.wealth.common.model.dto.transaction.CategorySimilarDto;

@RestController
public class CategoryRulesServiceController implements IfCategoryRulesServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(CategoryRulesServiceController.class);

	private final IfCategoryRulesService categoryRulesService;
	private final ApiResponseTemplate responseTemplate;

	public CategoryRulesServiceController(IfCategoryRulesService categoryRulesService, ApiResponseTemplate responseTemplate) {
		this.categoryRulesService = categoryRulesService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<CategorySimilarDto, Void>> categorySimilar(CategorySetRequestDto request) throws KarthiException {
		LOGGER.info("Entering categorySimilar");
		return responseTemplate.apires(categoryRulesService.similar(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<CategorySetResultDto, Void>> categorySet(CategorySetRequestDto request) throws KarthiException {
		LOGGER.info("Entering categorySet");
		return responseTemplate.apires(categoryRulesService.set(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<CategorySetResultDto, Void>> categoryRename(CategoryRenameRequestDto request) throws KarthiException {
		LOGGER.info("Entering categoryRename");
		return responseTemplate.apires(categoryRulesService.rename(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<CategoryRuleListDto, Void>> categoryRules() throws KarthiException {
		LOGGER.info("Entering categoryRules");
		return responseTemplate.apires(categoryRulesService.rules(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<Boolean, Void>> categoryRuleDelete(IdRequestDto request) throws KarthiException {
		LOGGER.info("Entering categoryRuleDelete");
		return responseTemplate.apires(categoryRulesService.deleteRule(request), BaseError.Success);
	}
}
