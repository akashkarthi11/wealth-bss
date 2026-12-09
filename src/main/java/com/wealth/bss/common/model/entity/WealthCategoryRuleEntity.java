package com.wealth.bss.common.model.entity;

import lombok.Data;
import lombok.EqualsAndHashCode;

// One category rule: this payee, in this kind, gets this category. (table wealth_category_rules)
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthCategoryRuleEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String id;
	private String userId;
	private String payee;
	private String kind;
	private String category;

	@Override
	public String tableName() {
		return "WEALTH_CATEGORY_RULES";
	}

	@Override
	public String primaryKey() {
		return "id";
	}
}
