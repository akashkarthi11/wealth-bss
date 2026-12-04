package com.wealth.bss.common.model.entity;

import java.math.BigDecimal;

import lombok.Data;
import lombok.EqualsAndHashCode;

// What a set-up or change writes for one account: its product, rate period, link and, for a deposit, its terms. Null keeps the stored value where the query says so.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthInterestSetupEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String userId;
	private String accountId;
	private String bankName;
	private String productKey;
	private String productId;
	private String creditFrequency;
	private String creditAnchor;
	private Integer balanceMaxAgeDays;
	private boolean paused;
	private String recordMode;
	private String payoutAccountId;
	private BigDecimal annualRate;
	private String rateFrom;
	private String openRateId;
	private String closeNote;
	private boolean ownProduct;
	// where the rate comes from when it is not the owner's own entry: the page of the bank's published rate (rateEvidence is then the words read there)
	private String rateSource;
	private String rateEvidence;
	private BigDecimal fdPrincipal;
	private String fdBookedOn;
	private String fdMaturityOn;
	private String fdPayout;
	private String fdCompounding;

	@Override
	public String tableName() {
		return "WEALTH_INTEREST_LINKS";
	}

	@Override
	public String primaryKey() {
		return "account_id, product_id, partition_key";
	}
}
