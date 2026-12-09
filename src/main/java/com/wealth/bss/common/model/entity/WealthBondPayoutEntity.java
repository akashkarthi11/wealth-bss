package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;
import java.sql.Date;

import lombok.Data;
import lombok.EqualsAndHashCode;

// One payout date of a bond holding (table wealth_bond_payouts): what is expected and, once it arrives, what came. Amounts are before tax.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthBondPayoutEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String id;
	private String accountId;
	private String instrumentId;
	private Date dueOn;
	// interest or principal
	private String kind;
	private BigDecimal expectedAmount;
	// expected, received or missed
	private String status;
	private BigDecimal receivedAmount;
	private BigDecimal tdsAmount;
	private Date receivedOn;
	private String transactionId;

	@Override
	public String tableName() {
		return "WEALTH_BOND_PAYOUTS";
	}

	@Override
	public String primaryKey() {
		return "id";
	}
}
