package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.transaction.CategoryRenameRequestDto;
import com.wealth.common.model.dto.transaction.CategoryRuleListDto;
import com.wealth.common.model.dto.transaction.CategorySetRequestDto;
import com.wealth.common.model.dto.transaction.CategorySetResultDto;
import com.wealth.common.model.dto.transaction.CategorySimilarDto;

// Signed-in users. Not public: the interceptor needs a valid token and every query filters by the user in it.
@RequestMapping(WealthServiceConstants.TRANSACTIONS_BASE)
public interface IfCategoryRulesServiceContract {

	@PostMapping(WealthServiceConstants.TRANSACTIONS_CATEGORY_SIMILAR)
	ResponseEntity<ApiResponse<CategorySimilarDto, Void>> categorySimilar(@RequestBody CategorySetRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.TRANSACTIONS_CATEGORY_SET)
	ResponseEntity<ApiResponse<CategorySetResultDto, Void>> categorySet(@RequestBody CategorySetRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.TRANSACTIONS_CATEGORY_RENAME)
	ResponseEntity<ApiResponse<CategorySetResultDto, Void>> categoryRename(@RequestBody CategoryRenameRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.TRANSACTIONS_CATEGORY_RULES)
	ResponseEntity<ApiResponse<CategoryRuleListDto, Void>> categoryRules() throws KarthiException;

	@PostMapping(WealthServiceConstants.TRANSACTIONS_CATEGORY_RULE_DELETE)
	ResponseEntity<ApiResponse<Boolean, Void>> categoryRuleDelete(@RequestBody IdRequestDto request) throws KarthiException;
}
