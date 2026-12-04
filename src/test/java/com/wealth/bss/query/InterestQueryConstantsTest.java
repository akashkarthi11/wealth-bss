package com.wealth.bss.query;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class InterestQueryConstantsTest {

	// The rule for a bank account inside the app's balance statement: what each kind of transaction does to the balance.
	private static String bankAccountRule() {
		String sql = QueryConstants.WRITE_BALANCE_FOR_TRANSACTION;
		String open = "WHEN S.CATEGORY = 'CASA' THEN ";
		int from = sql.indexOf(open);
		int to = sql.indexOf(" WHEN S.CATEGORY = 'LIABILITY'", from);
		assertTrue(from >= 0 && to > from, "the balance rule for a bank account was not found in the balance statement");
		return sql.substring(from + open.length(), to);
	}

	@Test
	void theInterestBalanceMovesWithEveryKindExactlyAsTheAppsOwnBalanceRuleForABankAccount() {
		String rule = bankAccountRule();
		assertTrue(InterestQueryConstants.FIND_DAY_MOVES.contains("SUM(" + rule + ") AS AMOUNT"),
				"the interest day moves must use the same rule as the balance: " + rule);
	}

	@Test
	void anOwnPaymentReceivedAddsToTheInterestBalanceAndOneSentTakesFromIt() {
		assertTrue(InterestQueryConstants.FIND_DAY_MOVES.contains("WHEN 'own_payment' THEN CASE T.CATEGORY WHEN 'Own payment received' THEN T.AMOUNT ELSE -T.AMOUNT END"));
	}
}
