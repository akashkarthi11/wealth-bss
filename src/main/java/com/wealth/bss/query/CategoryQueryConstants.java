package com.wealth.bss.query;

// SQL of the category rules and of changing a transaction's category. Every statement filters by the caller's user.
public final class CategoryQueryConstants {

	private CategoryQueryConstants() {
	}

	public static final String FIND_RULES = "SELECT CAST(ID AS TEXT) AS ID, PAYEE_KEY AS PAYEE, KIND, CATEGORY FROM WEALTH_CATEGORY_RULES WHERE USER_ID = CAST(? AS UUID) ORDER BY PAYEE_KEY, KIND";

	public static final String FIND_RULE_CATEGORY = "SELECT CATEGORY FROM WEALTH_CATEGORY_RULES WHERE USER_ID = CAST(? AS UUID) AND PAYEE_KEY = ? AND KIND = ?";

	public static final String UPSERT_RULE = "INSERT INTO WEALTH_CATEGORY_RULES (USER_ID, PAYEE_KEY, KIND, CATEGORY) VALUES (CAST(? AS UUID), ?, ?, ?) "
			+ "ON CONFLICT (USER_ID, PAYEE_KEY, KIND) DO UPDATE SET CATEGORY = EXCLUDED.CATEGORY";

	public static final String DELETE_RULE = "DELETE FROM WEALTH_CATEGORY_RULES WHERE ID = CAST(? AS UUID) AND USER_ID = CAST(? AS UUID)";

	public static final String FIND_OWN_TRANSACTION = "SELECT CAST(ID AS TEXT) AS ID, DESCRIPTION, CATEGORY, KIND FROM WEALTH_TRANSACTIONS WHERE ID = CAST(? AS UUID) AND USER_ID = CAST(? AS UUID)";

	// The two groups a payment going out can sit in: a category belongs to one of them and can be moved to the other.
	private static final String MONEY_OUT = "('expense', 'investment')";
	// The names an import gives when it knows no category (WealthServiceConstants.IMPORT_CATEGORIES).
	public static final String IMPORT_DEFAULTS = "('Bank SMS', 'Bank alert', 'Bank statement')";

	// Copies are left out: they are not counted anywhere.
	public static final String FIND_TRANSACTIONS_OF_KIND = "SELECT CAST(ID AS TEXT) AS ID, DESCRIPTION, CATEGORY, KIND FROM WEALTH_TRANSACTIONS "
			+ "WHERE USER_ID = CAST(? AS UUID) AND KIND = ? AND DUPLICATE_OF IS NULL";

	// Rename, merge or move: every row of the kind whose category matches ignoring case and outer spaces and is not already the new spelling in the new kind.
	public static final String RENAME_TRANSACTIONS = "UPDATE WEALTH_TRANSACTIONS SET CATEGORY = ?, KIND = ? WHERE USER_ID = CAST(? AS UUID) AND KIND = ? AND LOWER(TRIM(CATEGORY)) = LOWER(TRIM(?)) "
			+ "AND (CATEGORY <> ? OR KIND <> ?)";

	public static final String RENAME_RULES = "UPDATE WEALTH_CATEGORY_RULES SET CATEGORY = ? WHERE USER_ID = CAST(? AS UUID) AND KIND = ? AND LOWER(TRIM(CATEGORY)) = LOWER(TRIM(?)) AND CATEGORY <> ?";

	public static final String SET_CATEGORY = "UPDATE WEALTH_TRANSACTIONS SET CATEGORY = ?, KIND = ? WHERE ID = CAST(? AS UUID) AND USER_ID = CAST(? AS UUID)";

	// Which of the two money-out groups carry this category name (ignoring case and outer spaces): one row per group.
	public static final String FIND_CATEGORY_KINDS = "SELECT KIND FROM WEALTH_TRANSACTIONS WHERE USER_ID = CAST(? AS UUID) AND KIND IN " + MONEY_OUT
			+ " AND DUPLICATE_OF IS NULL AND LOWER(TRIM(CATEGORY)) = LOWER(TRIM(?)) GROUP BY KIND ORDER BY KIND";

	// The categories the user has in the given kinds (comma separated), the most used first; names that differ only in case or outer spaces are one; import defaults are left out.
	public static final String FIND_CATEGORY_NAMES = "SELECT MAX(TRIM(CATEGORY)) AS NAME, KIND, COUNT(*) AS COUNT FROM WEALTH_TRANSACTIONS WHERE USER_ID = CAST(? AS UUID) "
			+ "AND KIND = ANY (STRING_TO_ARRAY(?, ',')) AND DUPLICATE_OF IS NULL AND CATEGORY NOT IN " + IMPORT_DEFAULTS
			+ " GROUP BY LOWER(TRIM(CATEGORY)), KIND ORDER BY COUNT(*) DESC, 1 LIMIT 300";

	// The group follows the category: of the given new payments, those stored as spending whose category is one of the user's Investments categories, and is carried by no other
	// spending payment, become investments. Parameters: user, ids, ids (comma separated).
	public static final String GROUP_BY_CATEGORY = "UPDATE WEALTH_TRANSACTIONS T SET KIND = 'investment' WHERE T.USER_ID = CAST(? AS UUID) "
			+ "AND T.ID = ANY (CAST(STRING_TO_ARRAY(?, ',') AS UUID[])) AND T.KIND = 'expense' AND T.CATEGORY NOT IN " + IMPORT_DEFAULTS
			+ " AND EXISTS (SELECT 1 FROM WEALTH_TRANSACTIONS I WHERE I.USER_ID = T.USER_ID AND I.KIND = 'investment' AND I.DUPLICATE_OF IS NULL AND LOWER(TRIM(I.CATEGORY)) = LOWER(TRIM(T.CATEGORY))) "
			+ "AND NOT EXISTS (SELECT 1 FROM WEALTH_TRANSACTIONS E WHERE E.USER_ID = T.USER_ID AND E.KIND = 'expense' AND E.DUPLICATE_OF IS NULL AND LOWER(TRIM(E.CATEGORY)) = LOWER(TRIM(T.CATEGORY)) "
			+ "AND E.ID <> ALL (CAST(STRING_TO_ARRAY(?, ',') AS UUID[])))";
}
