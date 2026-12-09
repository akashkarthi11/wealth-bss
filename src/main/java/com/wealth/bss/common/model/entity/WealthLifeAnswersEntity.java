package com.wealth.bss.common.model.entity;

import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// A user's saved AI Life planner answers (JSON text): age, goal, time, growth and the figures they confirmed.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthLifeAnswersEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String userId;
	private String answers;
	private Timestamp savedAt;

	@Override
	public String tableName() {
		return "WEALTH_LIFE_ANSWERS";
	}

	@Override
	public String primaryKey() {
		return "userId";
	}
}
