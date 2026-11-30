package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;

import lombok.Data;
import lombok.EqualsAndHashCode;

// One day of interest in the ledger. A changed result is a new row (revision + 1) that supersedes the old one; nothing is overwritten.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthInterestLedgerEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String id;
	private String userId;
	private String provider;
	private String productKey;
	private String accountKey;
	private String partitionKey;
	private String accrualDate;
	private BigDecimal principal;
	private BigDecimal annualRate;
	private Integer dayCount;
	private BigDecimal interestAmount;
	private String entryType;
	private Integer revision;
	private String supersedesId;
	private String sourceRateId;
	private String sourceUrl;
	private String calculationStatus;
	private String notes;
	private String accountId;
	private String productId;

	@Override
	public String tableName() {
		return "WEALTH_INTEREST_LEDGER";
	}

	@Override
	public String primaryKey() {
		return "id";
	}
}
