package com.wealth.bss.common.model.dao;

import java.time.LocalDate;
import java.util.List;

import com.wealth.bss.common.model.entity.WealthTaxRuleEntity;
import com.wealth.common.model.dto.tax.TaxIncomeLineDto;
import com.wealth.common.model.dto.tax.TaxInputsDto;

// What the Tax screen reads and saves for one user and tax year.
public interface IfWealthTaxDao {

	// Credits of the year by category (label = the category), biggest first.
	List<TaxIncomeLineDto> findIncomeByCategory(String userId, LocalDate from, LocalDate to);

	// Bond coupons received in the year (label, count, amount).
	TaxIncomeLineDto findBondInterest(String userId, LocalDate from, LocalDate to);

	// The user's typed figures for the year, or null when none were saved.
	TaxInputsDto findInputs(String userId, int taxYear);

	void saveInputs(String userId, TaxInputsDto inputs);

	List<WealthTaxRuleEntity> findRules(int taxYear);

	List<com.wealth.common.model.dto.tax.TaxHoldingDto> findHoldings(String userId);

	List<com.wealth.common.model.dto.tax.TaxHoldingDto> findClosedHoldings(String userId, LocalDate from, LocalDate to);

	// Money moved into investments in the year (label = category, count, amount).
	List<TaxIncomeLineDto> findInvestmentFlows(String userId, LocalDate from, LocalDate to);

	// Sets (or clears, with null) the buy day of one of the user's holdings; false when no such holding.
	boolean saveBoughtOn(String userId, String accountId, String instrumentId, LocalDate boughtOn);
}
