package com.wealth.bss.query;

// The Alerts and Subscriptions screens: subscriptions (wealth_subscriptions), the payments waiting for each (wealth_payment_occurrences, with their obligation in wealth_recurring_obligations) and the
// transactions that may have paid them. Every statement is for one user.
public final class BillQueryConstants {

	private static final String SUBSCRIPTIONS = "WEALTH_SUBSCRIPTIONS";
	private static final String OBLIGATIONS = "WEALTH_RECURRING_OBLIGATIONS";
	private static final String OCCURRENCES = "WEALTH_PAYMENT_OCCURRENCES";
	private static final String ACCOUNTS = "WEALTH_ACCOUNTS";
	private static final String TRANSACTIONS = "WEALTH_TRANSACTIONS";
	private static final String ACCOUNT_LABEL = "TRIM(A.ACCOUNT_NAME || ' ' || COALESCE(A.MASKED_IDENTIFIER, ''))";
	private static final String DAY = "'YYYY-MM-DD'";

	private BillQueryConstants() {
	}

	private static final String SUBSCRIPTION_SELECT = "SELECT CAST(S.ID AS TEXT) AS ID, CAST(S.USER_ID AS TEXT) AS USER_ID, S.PROVIDER_KEY, S.PROVIDER_NAME, S.MANDATE_KEY, S.AMOUNT, S.FREQUENCY, S.STATUS, "
			+ "TO_CHAR(S.NEXT_DUE_DATE, " + DAY + ") AS NEXT_DUE_DATE, CAST(S.SOURCE_ACCOUNT_ID AS TEXT) AS SOURCE_ACCOUNT_ID, " + ACCOUNT_LABEL + " AS ACCOUNT, CAST(S.OBLIGATION_ID AS TEXT) AS OBLIGATION_ID FROM "
			+ SUBSCRIPTIONS + " S LEFT JOIN " + ACCOUNTS + " A ON A.ID = S.SOURCE_ACCOUNT_ID WHERE S.USER_ID = CAST(? AS UUID)";

	public static final String FIND_SUBSCRIPTIONS = SUBSCRIPTION_SELECT + " ORDER BY (S.STATUS = 'cancelled'), S.NEXT_DUE_DATE NULLS LAST, S.PROVIDER_NAME";

	public static final String FIND_SUBSCRIPTION = SUBSCRIPTION_SELECT + " AND S.ID = CAST(? AS UUID)";

	// one subscription per provider key and per mandate key for a user (the table has both rules): no row comes back for a name already there
	public static final String INSERT_SUBSCRIPTION = "INSERT INTO " + SUBSCRIPTIONS + " (USER_ID, PROVIDER_KEY, PROVIDER_NAME, MANDATE_KEY, AMOUNT, AMOUNT_TYPE, FREQUENCY, SOURCE_ACCOUNT_ID, STATUS, NEXT_DUE_DATE) "
			+ "VALUES (CAST(? AS UUID), ?, ?, ?, CAST(? AS NUMERIC), CASE WHEN CAST(? AS NUMERIC) IS NULL THEN 'variable' ELSE 'fixed' END, ?, CAST(? AS UUID), 'active', CAST(? AS DATE)) ON CONFLICT DO NOTHING RETURNING CAST(ID AS TEXT)";

	public static final String UPDATE_SUBSCRIPTION = "UPDATE " + SUBSCRIPTIONS + " SET PROVIDER_NAME = ?, AMOUNT = CAST(? AS NUMERIC), AMOUNT_TYPE = CASE WHEN CAST(? AS NUMERIC) IS NULL THEN 'variable' ELSE 'fixed' END, FREQUENCY = ?, SOURCE_ACCOUNT_ID = CAST(? AS UUID), NEXT_DUE_DATE = CAST(? AS DATE), UPDATED_AT = NOW() "
			+ "WHERE USER_ID = CAST(? AS UUID) AND ID = CAST(? AS UUID)";

	public static final String UPDATE_SUBSCRIPTION_STATUS = "UPDATE " + SUBSCRIPTIONS + " SET STATUS = ?, UPDATED_AT = NOW() WHERE USER_ID = CAST(? AS UUID) AND ID = CAST(? AS UUID)";

	public static final String ADVANCE_SUBSCRIPTION = "UPDATE " + SUBSCRIPTIONS + " SET NEXT_DUE_DATE = CAST(? AS DATE), UPDATED_AT = NOW() WHERE USER_ID = CAST(? AS UUID) AND ID = CAST(? AS UUID)";

	// the obligation a card's payment dates hang on (the subscriptions get theirs from a trigger)
	public static final String ENSURE_CARD_OBLIGATION = "INSERT INTO " + OBLIGATIONS + " (USER_ID, OBLIGATION_KEY, TITLE, OBLIGATION_TYPE, FREQUENCY, ACCOUNT_ID, SOURCE_TYPE, STATUS) "
			+ "VALUES (CAST(? AS UUID), ?, ?, 'other', 'monthly', CAST(? AS UUID), 'manual', 'active') ON CONFLICT (USER_ID, OBLIGATION_KEY) DO NOTHING";

	public static final String FIND_OBLIGATION_ID = "SELECT CAST(ID AS TEXT) FROM " + OBLIGATIONS + " WHERE USER_ID = CAST(? AS UUID) AND OBLIGATION_KEY = ?";

	// one waiting payment per obligation and due date
	public static final String INSERT_OCCURRENCE = "INSERT INTO " + OCCURRENCES + " (USER_ID, OBLIGATION_ID, DUE_DATE, EXPECTED_AMOUNT, STATUS) VALUES (CAST(? AS UUID), CAST(? AS UUID), CAST(? AS DATE), ?, 'planned') "
			+ "ON CONFLICT (OBLIGATION_ID, DUE_DATE) DO NOTHING";

	private static final String OCCURRENCE_SELECT = "SELECT CAST(P.ID AS TEXT) AS ID, CAST(P.OBLIGATION_ID AS TEXT) AS OBLIGATION_ID, TO_CHAR(P.DUE_DATE, " + DAY + ") AS DUE_DATE, P.EXPECTED_AMOUNT, "
			+ "CASE WHEN S.ID IS NOT NULL THEN 'subscription' ELSE 'card' END AS KIND, O.TITLE, CAST(O.ACCOUNT_ID AS TEXT) AS ACCOUNT_ID, " + ACCOUNT_LABEL + " AS ACCOUNT, CAST(S.ID AS TEXT) AS SUBSCRIPTION_ID FROM "
			+ OCCURRENCES + " P JOIN " + OBLIGATIONS + " O ON O.ID = P.OBLIGATION_ID LEFT JOIN " + SUBSCRIPTIONS + " S ON S.OBLIGATION_ID = O.ID LEFT JOIN " + ACCOUNTS
			+ " A ON A.ID = O.ACCOUNT_ID WHERE P.USER_ID = CAST(? AS UUID) AND P.STATUS = 'planned' AND O.STATUS = 'active' AND (S.ID IS NOT NULL OR O.OBLIGATION_KEY LIKE 'card-due:%') AND (S.ID IS NULL OR S.STATUS = 'active')";

	// the payments waiting on or before the last day (the alert window), oldest first
	public static final String FIND_OPEN_OCCURRENCES = OCCURRENCE_SELECT + " AND P.DUE_DATE <= CAST(? AS DATE) ORDER BY P.DUE_DATE, O.TITLE";

	public static final String FIND_OCCURRENCE = OCCURRENCE_SELECT + " AND P.ID = CAST(? AS UUID)";

	public static final String SKIP_OCCURRENCE = "UPDATE " + OCCURRENCES + " SET STATUS = 'skipped', UPDATED_AT = NOW() WHERE USER_ID = CAST(? AS UUID) AND ID = CAST(? AS UUID) AND STATUS = 'planned'";

	public static final String SKIP_WAITING_BEFORE = "UPDATE " + OCCURRENCES + " SET STATUS = 'skipped', UPDATED_AT = NOW() WHERE USER_ID = CAST(? AS UUID) AND OBLIGATION_ID = CAST(? AS UUID) "
			+ "AND STATUS = 'planned' AND DUE_DATE < CAST(? AS DATE)";

	private static final String CANDIDATE_SELECT = "SELECT CAST(T.ID AS TEXT) AS TRANSACTION_ID, TO_CHAR(T.OCCURRED_ON, " + DAY + ") AS DAY, T.DESCRIPTION, T.AMOUNT, " + ACCOUNT_LABEL + " AS ACCOUNT FROM "
			+ TRANSACTIONS + " T JOIN " + ACCOUNTS + " A ON A.ID = T.ACCOUNT_ID WHERE T.USER_ID = CAST(? AS UUID) AND T.DUPLICATE_OF IS NULL AND COALESCE(T.REVIEW_STATUS, '') <> 'dismissed' "
			+ "AND NOT EXISTS (SELECT 1 FROM " + OCCURRENCES + " X WHERE X.TRANSACTION_ID = T.ID) ";

	// A card payment: a transfer on the card whose category or text says payment (how a repayment is saved), on or after the bill date.
	public static final String FIND_CARD_PAYMENTS = CANDIDATE_SELECT + "AND T.ACCOUNT_ID = CAST(? AS UUID) AND T.OCCURRED_ON >= CAST(? AS DATE) AND T.KIND = 'transfer' "
			+ "AND (COALESCE(T.CATEGORY, '') ~* 'payment' OR COALESCE(T.DESCRIPTION, '') ~* 'payment') ORDER BY T.OCCURRED_ON, T.CREATED_AT LIMIT 10";

	// A subscription payment (an expense, or an investment such as a mandate or SIP): money out from the days before its date until today, on its account when it has one, for the same amount or with its name in the text.
	// Also a match, on any account and for any amount: the same text as a transaction the user already linked to this subscription (learned from a manual "I paid").
	public static final String FIND_SUBSCRIPTION_PAYMENTS = CANDIDATE_SELECT + "AND T.OCCURRED_ON BETWEEN CAST(? AS DATE) AND CAST(? AS DATE) AND T.KIND IN ('expense', 'investment') "
			+ "AND (((CAST(? AS UUID) IS NULL OR T.ACCOUNT_ID = CAST(? AS UUID)) AND (T.AMOUNT = ? OR LOWER(COALESCE(T.DESCRIPTION, '') || ' ' || COALESCE(T.CATEGORY, '')) LIKE ? ESCAPE '\\')) "
			+ "OR LOWER(TRIM(COALESCE(T.DESCRIPTION, ''))) IN (SELECT LOWER(TRIM(T2.DESCRIPTION)) FROM " + OCCURRENCES + " X JOIN " + SUBSCRIPTIONS + " S ON S.OBLIGATION_ID = X.OBLIGATION_ID JOIN " + TRANSACTIONS
			+ " T2 ON T2.ID = X.TRANSACTION_ID WHERE S.ID = CAST(? AS UUID) AND S.USER_ID = T.USER_ID AND X.STATUS = 'paid' AND TRIM(COALESCE(T2.DESCRIPTION, '')) <> '' AND T2.DESCRIPTION !~* '^bank sms$')) "
			+ "ORDER BY T.OCCURRED_ON, T.CREATED_AT LIMIT 10";

	// Recent money out not yet linked to a payment, for the user to pick from: those for the subscription's amount first, then newest first.
	// Also the ones already paid against another bill of this same obligation (LINKED_ON = that bill's date), so a wrong link can be moved.
	public static final String FIND_RECENT_PAYMENTS = "SELECT CAST(T.ID AS TEXT) AS TRANSACTION_ID, TO_CHAR(T.OCCURRED_ON, " + DAY + ") AS DAY, T.DESCRIPTION, T.AMOUNT, " + ACCOUNT_LABEL + " AS ACCOUNT, "
			+ "(SELECT TO_CHAR(L.DUE_DATE, " + DAY + ") FROM " + OCCURRENCES + " L WHERE L.TRANSACTION_ID = T.ID AND L.OBLIGATION_ID = CAST(? AS UUID) AND L.STATUS = 'paid' LIMIT 1) AS LINKED_ON FROM "
			+ TRANSACTIONS + " T JOIN " + ACCOUNTS + " A ON A.ID = T.ACCOUNT_ID WHERE T.USER_ID = CAST(? AS UUID) AND T.DUPLICATE_OF IS NULL AND COALESCE(T.REVIEW_STATUS, '') <> 'dismissed' "
			+ "AND NOT EXISTS (SELECT 1 FROM " + OCCURRENCES + " X WHERE X.TRANSACTION_ID = T.ID AND (X.OBLIGATION_ID IS DISTINCT FROM CAST(? AS UUID) OR X.STATUS <> 'paid')) "
			+ "AND T.OCCURRED_ON >= CAST(? AS DATE) AND T.KIND IN ('expense', 'investment') "
			+ "ORDER BY (T.AMOUNT = CAST(? AS NUMERIC)) DESC NULLS LAST, T.OCCURRED_ON DESC, T.CREATED_AT DESC LIMIT 50";

	// Frees a payment linked to a bill of this obligation, so it can be linked to the right bill.
	public static final String RELEASE_PAYMENT = "UPDATE " + OCCURRENCES + " SET STATUS = 'skipped', TRANSACTION_ID = NULL, ACTUAL_AMOUNT = NULL, PAID_AT = NULL, UPDATED_AT = NOW() "
			+ "WHERE USER_ID = CAST(? AS UUID) AND OBLIGATION_ID = CAST(? AS UUID) AND TRANSACTION_ID = CAST(? AS UUID) AND STATUS = 'paid'";

	// A bill already closed is opened again, so another payment (or the same one) can be linked to it.
	public static final String REOPEN_OCCURRENCE = "UPDATE " + OCCURRENCES + " SET STATUS = 'planned', TRANSACTION_ID = NULL, ACTUAL_AMOUNT = NULL, PAID_AT = NULL, UPDATED_AT = NOW() "
			+ "WHERE USER_ID = CAST(? AS UUID) AND OBLIGATION_ID = CAST(? AS UUID) AND DUE_DATE = CAST(? AS DATE) AND STATUS IN ('paid', 'skipped')";

	public static final String COUNT_CLOSED_OCCURRENCE = "SELECT COUNT(*) FROM " + OCCURRENCES + " WHERE USER_ID = CAST(? AS UUID) AND OBLIGATION_ID = CAST(? AS UUID) AND DUE_DATE = CAST(? AS DATE) "
			+ "AND STATUS IN ('paid', 'skipped')";

	public static final String MARK_PAID = "UPDATE " + OCCURRENCES + " SET STATUS = 'paid', TRANSACTION_ID = CAST(? AS UUID), ACTUAL_AMOUNT = ?, PAID_AT = NOW(), UPDATED_AT = NOW() "
			+ "WHERE USER_ID = CAST(? AS UUID) AND ID = CAST(? AS UUID) AND STATUS = 'planned'";

	// Charges of the same text and amount seen at least three times about a month apart, the last one recently: what a subscription looks like in the transactions.
	public static final String FIND_SUGGESTIONS = "SELECT S.NAME, S.AMOUNT, S.COUNT, S.LAST_ON, CAST(S.ACCOUNT_ID AS TEXT) AS ACCOUNT_ID, " + ACCOUNT_LABEL + " AS ACCOUNT FROM (SELECT MAX(T.DESCRIPTION) AS NAME, T.AMOUNT, COUNT(*) AS COUNT, "
			+ "TO_CHAR(MAX(T.OCCURRED_ON), " + DAY + ") AS LAST_ON, (ARRAY_AGG(T.ACCOUNT_ID ORDER BY T.OCCURRED_ON DESC))[1] AS ACCOUNT_ID FROM " + TRANSACTIONS + " T WHERE T.USER_ID = CAST(? AS UUID) AND T.KIND = 'expense' "
			+ "AND T.DUPLICATE_OF IS NULL AND COALESCE(T.REVIEW_STATUS, '') <> 'dismissed' AND T.OCCURRED_ON >= CAST(? AS DATE) AND TRIM(COALESCE(T.DESCRIPTION, '')) <> '' AND T.DESCRIPTION !~* '^bank sms$' "
			+ "GROUP BY LOWER(TRIM(T.DESCRIPTION)), T.AMOUNT HAVING COUNT(*) >= 3 AND MAX(T.OCCURRED_ON) >= CAST(? AS DATE) AND (MAX(T.OCCURRED_ON) - MIN(T.OCCURRED_ON)) / (COUNT(*) - 1) BETWEEN 26 AND 35) S "
			+ "LEFT JOIN " + ACCOUNTS + " A ON A.ID = S.ACCOUNT_ID ORDER BY S.LAST_ON DESC LIMIT 20";
}
