package com.wealth.bss.query;

// The SQL of the "is this money a repayment?" check and of linking a sender to a Lend person.
public final class RepaymentQueryConstants {

	private RepaymentQueryConstants() {
	}

	// Money that came in (an income row), not a duplicate or dismissed one, not interest or an earlier repayment, and not answered yet: no person's line is linked to it, and no No was kept for it
	// (a No is a removed line with the note "Not a repayment").
	private static final String OPEN_INCOME = " FROM WEALTH_TRANSACTIONS T WHERE T.USER_ID = CAST(? AS UUID) AND T.KIND = 'income' AND T.DUPLICATE_OF IS NULL "
			+ "AND COALESCE(T.REVIEW_STATUS, '') <> 'dismissed' AND T.CATEGORY NOT IN ('Interest', 'Lend repayment') "
			+ "AND NOT EXISTS (SELECT 1 FROM WEALTH_PERSON_ENTRIES E WHERE E.TRANSACTION_ID = T.ID AND (E.STATUS <> 'removed' OR E.NOTE = 'Not a repayment'))";
	private static final String COLUMNS = "SELECT CAST(T.ID AS TEXT) AS ID, T.DESCRIPTION, T.CATEGORY, T.AMOUNT, CAST(T.OCCURRED_ON AS TEXT) AS DAY, T.KIND";

	public static final String FIND_POSSIBLE_REPAYMENTS = COLUMNS + OPEN_INCOME + " AND T.OCCURRED_ON >= CAST(? AS DATE) ORDER BY T.OCCURRED_ON DESC, T.CREATED_AT DESC";
	public static final String FIND_REPAYMENT_CANDIDATE = COLUMNS + OPEN_INCOME + " AND T.ID = CAST(? AS UUID)";

	// Any transaction of the user, to read its sender (name and UPI id).
	public static final String FIND_TRANSACTION = COLUMNS + " FROM WEALTH_TRANSACTIONS T WHERE T.USER_ID = CAST(? AS UUID) AND T.ID = CAST(? AS UUID)";

	// A No: a removed line (hidden, never counted) that remembers the answer.
	public static final String INSERT_DECLINED_ENTRY = "INSERT INTO WEALTH_PERSON_ENTRIES (PERSON_ID, DIRECTION, AMOUNT, OCCURRED_ON, TRANSACTION_ID, NOTE, STATUS, STATUS_AT) "
			+ "VALUES (CAST(? AS UUID), 'in', ?, CAST(? AS DATE), CAST(? AS UUID), 'Not a repayment', 'removed', NOW())";

	// A Yes: the incoming money is the person paying back, so it stops being counted as income or spending (the balance still moves: it stays an income row).
	public static final String MARK_REPAYMENT_CATEGORY = "UPDATE WEALTH_TRANSACTIONS SET CATEGORY = 'Lend repayment' WHERE ID = CAST(? AS UUID) AND USER_ID = CAST(? AS UUID) AND KIND = 'income' RETURNING ID";

	public static final String FIND_ALIAS_OWNER = "SELECT CAST(PERSON_ID AS TEXT) FROM WEALTH_PERSON_ALIASES WHERE USER_ID = CAST(? AS UUID) AND ALIAS_KEY = ?";
}
