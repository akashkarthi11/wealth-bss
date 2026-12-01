package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;
import java.util.Date;

import lombok.Data;
import lombok.EqualsAndHashCode;

// The columns account_type, current_balance, balance_as_of and balance_status are legacy copies and are not mapped:
// the type is subtypeCode and the balance comes from the account balance entity.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthAccountEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String id;
	private String userId;
	private String accountKey;
	private String bankName;
	private String accountName;
	private String subtypeCode;
	private String maskedIdentifier;
	private String currency;
	private String status;
	private BigDecimal fdPrincipal;
	private Date fdBookedOn;
	private Date fdMaturityOn;
	private String fdPayout;
	private String fdCompounding;
	// A card or loan: the bill day and the payment due day, a day of the month (migration 0088)
	private Integer billDay;
	private Integer dueDay;
	// A credit card: the limit, the last bill and what was spent since it, and when they were set (migration 0089)
	private BigDecimal creditLimit;
	private BigDecimal billedAmount;
	private BigDecimal unbilledAmount;
	private java.sql.Timestamp cardAmountsAsOf;
	// A savings account whose bank shows it together with a credit card: that card's account id (migration 0092)
	private String combinedCardId;

	@Override
	public String tableName() {
		return "WEALTH_ACCOUNTS";
	}

	@Override
	public String primaryKey() {
		return "id";
	}
}
