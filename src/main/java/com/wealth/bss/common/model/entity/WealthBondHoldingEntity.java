package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;
import java.sql.Date;
import java.util.ArrayList;
import java.util.List;

import lombok.Data;
import lombok.EqualsAndHashCode;

// One bond holding with its terms: a read row of wealth_holdings, wealth_instruments and wealth_bond_terms, and what a bond save carries.
// The terms are null (maturityDate is null) for a bond saved before its terms were entered.
@Data
@EqualsAndHashCode(callSuper = true)
public class WealthBondHoldingEntity extends WealthBondTermsEntity {

	private static final long serialVersionUID = 1L;

	private String accountId;
	private String name;
	private String symbol;
	private String isin;
	private BigDecimal quantity;
	private Date boughtOn;
	// The parts of the principal, carried by a save; empty when repaid at maturity.
	private List<WealthBondPartEntity> parts = new ArrayList<>();
}
