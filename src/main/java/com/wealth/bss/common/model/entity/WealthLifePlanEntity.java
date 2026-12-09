package com.wealth.bss.common.model.entity;

import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// One plan AI Life made (or is making) for a user: the figures it was asked from (facts) and the checked answer (plan), both JSON text.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthLifePlanEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String id;
	private String userId;
	private String status;
	private Timestamp requestedAt;
	private Timestamp madeAt;
	private String facts;
	private String plan;
	private String model;
	private String note;

	@Override
	public String tableName() {
		return "WEALTH_LIFE_PLANS";
	}

	@Override
	public String primaryKey() {
		return "id";
	}
}
