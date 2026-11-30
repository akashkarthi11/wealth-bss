package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;

import lombok.Data;
import lombok.EqualsAndHashCode;

// An account's interest set-up (a link row) joined with its account, its product and its current rate. Dates are YYYY-MM-DD text; the overview-only figures are filled by the overview query.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthInterestLinkEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String accountId;
	private String partitionKey;
	private String accountKey;
	private String bankName;
	private String accountName;
	private String maskedIdentifier;
	private String subtypeCode;
	private BigDecimal fdPrincipal;
	private String fdBookedOn;
	private String fdMaturityOn;
	private String fdPayout;
	private String fdCompounding;
	private String productId;
	private String productKey;
	private String provider;
	private String productOwner;
	private String creditFrequency;
	private String linkFrequency;
	private String creditAnchor;
	private Integer balanceMaxAgeDays;
	private Boolean paused;
	private Boolean own;
	private String recordMode;
	private String payoutAccountId;
	private String payoutAccount;
	private BigDecimal rate;
	private String rateFrom;
	private String lastAccrual;
	private BigDecimal accruedMonth;
	private BigDecimal accruedTotal;
	private BigDecimal creditedTotal;
	private BigDecimal balance;
	private String balanceAsOf;

	@Override
	public String tableName() {
		return "WEALTH_INTEREST_LINKS";
	}

	@Override
	public String primaryKey() {
		return "account_id, product_id, partition_key";
	}
}
