package com.wealth.bss.common.model.dao;

import java.util.List;

import com.wealth.bss.common.model.entity.WealthCategoryRuleEntity;
import com.wealth.bss.common.model.entity.WealthTransactionEntity;
import com.wealth.common.model.dto.transaction.CategoryNameDto;

// Category rules and the category change of transactions (tables wealth_category_rules and wealth_transactions).
public interface IfWealthCategoryRuleDao {

	List<WealthCategoryRuleEntity> findRules(String userId);

	// The category the user's rule gives this payee in this kind; null when there is none.
	String findRuleCategory(String userId, String payee, String kind);

	// The user's own transaction with only its id, description, category and kind read; null when it is not theirs.
	WealthTransactionEntity findOwnTransaction(String userId, String id);

	// The user's transactions of one kind that are not copies, with the same four columns.
	List<WealthTransactionEntity> findTransactionsOfKind(String userId, String kind);

	// In one transaction: the category and the kind (toKind) on each id and, when payee is given, the rule for that payee under ruleKind.
	void saveCategory(String actor, String userId, String category, String toKind, List<String> ids, String payee, String ruleKind);

	// Which of the two money-out kinds (expense, investment) carry this category name, ignoring case and outer spaces.
	List<String> findCategoryKinds(String userId, String category);

	// The user's categories in these kinds, the most used first, without import defaults.
	List<CategoryNameDto> findCategoryNames(String userId, List<String> kinds);

	boolean deleteRule(String actor, String userId, String id);

	// In one transaction: the user's transactions of this kind whose category is `from` (ignoring case and outer spaces) get the category `to` and the kind `toKind`; the rules under ruleKind
	// that give `from` give `to`. Returns how many transactions changed.
	int renameCategory(String actor, String userId, String kind, String from, String to, String toKind, String ruleKind);
}
