package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// What one bond pays and when (table wealth_bond_terms, one row per bond instrument). couponRate is a fraction a year: 0.0975 for 9.75%.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthBondTermsEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String instrumentId;
	private String issuer;
	private BigDecimal faceValue;
	private BigDecimal couponRate;
	private String couponType;
	private String payoutFrequency;
	private String dayCount;
	private Date issueDate;
	private Date maturityDate;
	private String repayment;
	private Boolean secured;
	private String seniority;
	private String rating;
	private String ratingAgency;
	// The pages the terms were read from, one address a line.
	private String sourceUrls;
	private Timestamp confirmedAt;

	@Override
	public String tableName() {
		return "WEALTH_BOND_TERMS";
	}

	@Override
	public String primaryKey() {
		return "instrumentId";
	}
}
