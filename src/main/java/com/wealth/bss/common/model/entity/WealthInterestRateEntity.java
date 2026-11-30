package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;

import lombok.Data;
import lombok.EqualsAndHashCode;

// One rate period of an interest product (annual rate as a fraction, 0.065 = 6.5%). effectiveTo is empty while it is the open period.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthInterestRateEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String id;
	private String productKey;
	private BigDecimal annualRate;
	private String effectiveFrom;
	private String effectiveTo;
	private String sourceUrl;

	@Override
	public String tableName() {
		return "WEALTH_INTEREST_RATES";
	}

	@Override
	public String primaryKey() {
		return "id";
	}
}
