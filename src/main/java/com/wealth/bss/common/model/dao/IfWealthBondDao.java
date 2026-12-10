package com.wealth.bss.common.model.dao;

import java.util.List;

import com.wealth.bss.common.model.entity.WealthBondHoldingEntity;
import com.wealth.bss.common.model.entity.WealthBondPartEntity;
import com.wealth.bss.common.model.entity.WealthBondPayoutEntity;

// The terms and payout calendar of bond holdings (tables wealth_bond_terms and wealth_bond_payouts).
public interface IfWealthBondDao {

	// Every active bond holding of the user with its terms (the term fields are null until entered), the one maturing first on top.
	List<WealthBondHoldingEntity> findBondsByUser(String userId);

	// Every payout row of the user's bond holdings, oldest first.
	List<WealthBondPayoutEntity> findPayoutsByUser(String userId);

	// The parts of the principal of every bond the user holds, oldest first.
	List<WealthBondPartEntity> findPartsByUser(String userId);

	// One transaction: the instrument's ISIN (when the bond carries one), the holding's purchase day, the terms, and the calendar. The rows still expected are replaced by
	// the payouts given; a row already marked received or missed is kept. The holding must exist and be the caller's: the service saves it first.
	void saveBond(String actor, WealthBondHoldingEntity bond, List<WealthBondPayoutEntity> payouts);
}
