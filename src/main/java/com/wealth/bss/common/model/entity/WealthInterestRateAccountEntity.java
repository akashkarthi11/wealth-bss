package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;

import lombok.Data;
import lombok.EqualsAndHashCode;

// Not a table: an active savings account as the nightly bank rate step sees it: its bank, its latest balance and, when it is set up for interest (linked), its product and whether
// that product is the user's own.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthInterestRateAccountEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String accountId;
	private String userId;
	private String bankName;
	private BigDecimal balance;
	private boolean linked;
	private String productKey;
	private String productId;
	private boolean ownProduct;

	@Override
	public String tableName() {
		return "WEALTH_ACCOUNTS";
	}

	@Override
	public String primaryKey() {
		return "ID";
	}
}
