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

	// Copies are left out: they are not counted anywhere.
	public static final String FIND_TRANSACTIONS_OF_KIND = "SELECT CAST(ID AS TEXT) AS ID, DESCRIPTION, CATEGORY, KIND FROM WEALTH_TRANSACTIONS "
			+ "WHERE USER_ID = CAST(? AS UUID) AND KIND = ? AND DUPLICATE_OF IS NULL";

	// Rename or merge: every row of the kind whose category matches ignoring case and outer spaces and is not already the new spelling.
	public static final String RENAME_TRANSACTIONS = "UPDATE WEALTH_TRANSACTIONS SET CATEGORY = ? WHERE USER_ID = CAST(? AS UUID) AND KIND = ? AND LOWER(TRIM(CATEGORY)) = LOWER(TRIM(?)) AND CATEGORY <> ?";

	public static final String RENAME_RULES = "UPDATE WEALTH_CATEGORY_RULES SET CATEGORY = ? WHERE USER_ID = CAST(? AS UUID) AND KIND = ? AND LOWER(TRIM(CATEGORY)) = LOWER(TRIM(?)) AND CATEGORY <> ?";

	public static final String SET_CATEGORY = "UPDATE WEALTH_TRANSACTIONS SET CATEGORY = ? WHERE ID = CAST(? AS UUID) AND USER_ID = CAST(? AS UUID)";
}
