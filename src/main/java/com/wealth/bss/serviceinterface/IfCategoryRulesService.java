package com.wealth.bss.serviceinterface;

import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.transaction.CategoryRenameRequestDto;
import com.wealth.common.model.dto.transaction.CategoryRuleListDto;
import com.wealth.common.model.dto.transaction.CategorySetRequestDto;
import com.wealth.common.model.dto.transaction.CategorySetResultDto;
import com.wealth.common.model.dto.transaction.CategorySimilarDto;

// Change the category of the caller's transactions and keep their rules (payee to category). Every call is for the signed-in user's own rows.
public interface IfCategoryRulesService {

	// What a change could reach: the transaction's payee, the earlier ones of that payee and kind that would change to request.category (all when it is blank), the rule in force.
	CategorySimilarDto similar(CategorySetRequestDto request) throws KarthiException;

	// Sets the category of one transaction; with makeRule also the rule, with alsoPast also the earlier ones. TRANSACTION_INVALID for an unknown id, a blank or locked category.
	CategorySetResultDto set(CategorySetRequestDto request) throws KarthiException;

	// Renames a category of one kind everywhere (transactions and rules); an existing new name makes it a merge. TRANSACTION_INVALID for a blank, too long or locked name. The same name in another spelling (case) unifies the spelling.
	CategorySetResultDto rename(CategoryRenameRequestDto request) throws KarthiException;

	CategoryRuleListDto rules() throws KarthiException;

	// Removes a rule; no transaction changes. False when the caller has no such rule.
	Boolean deleteRule(IdRequestDto request) throws KarthiException;
}
