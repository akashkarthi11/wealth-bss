package com.wealth.bss.query;

// The SQL that rolls a credit card's billed and unbilled amounts forward.
public final class CardQueryConstants {

	private CardQueryConstants() {
	}

	// Per day from a day on: what was spent on the card, and what was paid into it (a payment to the card, a refund). A duplicate and a dismissed row are left out, a row waiting for review counts.
	public static final String FIND_CARD_DAYS = "SELECT TO_CHAR(T.OCCURRED_ON, 'YYYY-MM-DD') AS DAY, SUM(CASE WHEN T.KIND IN ('expense', 'investment') THEN T.AMOUNT ELSE 0 END) AS SPENT, "
			+ "SUM(CASE WHEN T.KIND = 'income' OR (T.KIND = 'transfer' AND (COALESCE(T.CATEGORY, '') ~* 'payment' OR COALESCE(T.DESCRIPTION, '') ~* 'payment')) THEN T.AMOUNT ELSE 0 END) AS PAID "
			+ "FROM WEALTH_TRANSACTIONS T WHERE T.USER_ID = CAST(? AS UUID) AND T.ACCOUNT_ID = CAST(? AS UUID) AND T.DUPLICATE_OF IS NULL AND COALESCE(T.REVIEW_STATUS, '') <> 'dismissed' "
			+ "AND T.OCCURRED_ON >= CAST(? AS DATE) GROUP BY T.OCCURRED_ON ORDER BY T.OCCURRED_ON";
}
