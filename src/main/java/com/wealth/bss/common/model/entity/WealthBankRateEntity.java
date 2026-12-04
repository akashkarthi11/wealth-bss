package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;

import lombok.Data;
import lombok.EqualsAndHashCode;

// One period of one balance slab of the savings rate a bank publishes (wealth_bank_rates). balanceTo is null when the slab has no upper limit; sourceKind is bank_page (read every
// night from sourceUrl) or entered (put in once). effectiveFrom is YYYY-MM-DD.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthBankRateEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String id;
	private String bankName;
	private BigDecimal balanceFrom;
	private BigDecimal balanceTo;
	private BigDecimal annualRate;
	private String creditFrequency;
	private String effectiveFrom;
	private String sourceKind;
	private String sourceUrl;
	private String evidence;

	@Override
	public String tableName() {
		return "WEALTH_BANK_RATES";
	}

	@Override
	public String primaryKey() {
		return "ID";
	}
}
