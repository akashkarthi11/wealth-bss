package com.wealth.bss.query;

// The SQL that rolls a credit card's billed and unbilled amounts forward.
public final class CardQueryConstants {

	private CardQueryConstants() {
	}

	// Per day since a moment (that day in IST counts only rows with a later time): what was spent on the card, and what was paid into it (a payment to the card, a refund). An own payment sent from the card is a spend. A duplicate and a dismissed row are left out, a row waiting for review counts.
	public static final String FIND_CARD_DAYS = "SELECT TO_CHAR(T.OCCURRED_ON, 'YYYY-MM-DD') AS DAY, SUM(CASE WHEN T.KIND IN ('expense', 'investment') OR (T.KIND = 'own_payment' AND T.CATEGORY <> 'Own payment received') THEN T.AMOUNT ELSE 0 END) AS SPENT, "
			+ "SUM(CASE WHEN T.KIND = 'income' OR (T.KIND = 'own_payment' AND T.CATEGORY = 'Own payment received') OR (T.KIND = 'transfer' AND (COALESCE(T.CATEGORY, '') ~* 'payment' OR COALESCE(T.DESCRIPTION, '') ~* 'payment')) THEN T.AMOUNT ELSE 0 END) AS PAID "
			+ "FROM WEALTH_TRANSACTIONS T CROSS JOIN (SELECT CAST(? AS TIMESTAMPTZ) AS SET_AT) S WHERE T.USER_ID = CAST(? AS UUID) AND T.ACCOUNT_ID = CAST(? AS UUID) AND T.DUPLICATE_OF IS NULL AND COALESCE(T.REVIEW_STATUS, '') <> 'dismissed' "
			+ "AND (T.OCCURRED_ON > CAST(S.SET_AT AT TIME ZONE 'Asia/Kolkata' AS DATE) OR (T.OCCURRED_ON = CAST(S.SET_AT AT TIME ZONE 'Asia/Kolkata' AS DATE) AND T.OCCURRED_AT > S.SET_AT)) GROUP BY T.OCCURRED_ON ORDER BY T.OCCURRED_ON";
}
