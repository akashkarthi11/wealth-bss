package com.wealth.bss.query;

// AI Discover 2: the tables wealth_discover2_stock (one row per share) and wealth_discover2_scans (one row per scan, the ranked list in TOP as JSON).
public final class Discover2QueryConstants {

	private Discover2QueryConstants() {
	}

	private static final String STOCK_COLUMNS = "SYMBOL, NAME, INDUSTRY, ISIN, CLOSE_PRICE, HIGH_52W, LOW_52W, TURNOVER_LACS, DELIVERY_PCT, TRADED_ON, SCREEN_SCORE, STATUS, NOTE, CAST(NOTES AS TEXT) AS NOTES, ATTEMPTS, "
			+ "COLLECTED_AT, RESEARCHED_AT, UPDT_DT AS CHANGED_AT";

	// The list share with this day's figures; the status and the notes of a share already scanned are kept.
	public static final String UPSERT_STOCK = "INSERT INTO WEALTH_DISCOVER2_STOCK (SYMBOL, NAME, INDUSTRY, ISIN, CLOSE_PRICE, HIGH_52W, LOW_52W, TURNOVER_LACS, DELIVERY_PCT, TRADED_ON, SCREEN_SCORE, STATUS, UPDT_DT) "
			+ "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'listed', NOW()) ON CONFLICT (SYMBOL) DO UPDATE SET NAME = EXCLUDED.NAME, INDUSTRY = EXCLUDED.INDUSTRY, ISIN = COALESCE(EXCLUDED.ISIN, WEALTH_DISCOVER2_STOCK.ISIN), "
			+ "CLOSE_PRICE = EXCLUDED.CLOSE_PRICE, HIGH_52W = EXCLUDED.HIGH_52W, LOW_52W = EXCLUDED.LOW_52W, TURNOVER_LACS = EXCLUDED.TURNOVER_LACS, DELIVERY_PCT = EXCLUDED.DELIVERY_PCT, "
			+ "TRADED_ON = EXCLUDED.TRADED_ON, SCREEN_SCORE = EXCLUDED.SCREEN_SCORE, UPDT_DT = NOW()";

	// A new scan starts clean: every share that is not being kept for its evidence goes back to listed, the notes of the last scan are dropped.
	public static final String RESET_FOR_SCAN = "UPDATE WEALTH_DISCOVER2_STOCK SET STATUS = CASE WHEN STATUS IN ('collected', 'researching', 'researched') AND COLLECTED_AT > NOW() - INTERVAL '7 days' THEN 'collected' ELSE 'listed' END, NOTES = '{}'::jsonb, NOTE = NULL, "
			+ "ATTEMPTS = 0, RESEARCHED_AT = NULL, UPDT_DT = NOW()";

	// The shares of the shortlist: the best screened shares that trade enough, at most the number asked for (first parameter).
	public static final String SHORTLIST = "UPDATE WEALTH_DISCOVER2_STOCK SET STATUS = CASE WHEN STATUS = 'collected' THEN 'collected' ELSE 'shortlisted' END, UPDT_DT = NOW() WHERE SYMBOL IN "
			+ "(SELECT SYMBOL FROM WEALTH_DISCOVER2_STOCK WHERE SCREEN_SCORE IS NOT NULL AND TURNOVER_LACS >= ? ORDER BY SCREEN_SCORE DESC, SYMBOL LIMIT ?)";

	// A share left out of the shortlist (status listed) keeps no earlier research; a collected share that fell out of it is only listed again.
	public static final String UNLIST_REST = "UPDATE WEALTH_DISCOVER2_STOCK SET STATUS = 'listed', UPDT_DT = NOW() WHERE STATUS IN ('collected', 'researching', 'researched') AND SYMBOL NOT IN "
			+ "(SELECT SYMBOL FROM WEALTH_DISCOVER2_STOCK WHERE SCREEN_SCORE IS NOT NULL AND TURNOVER_LACS >= ? ORDER BY SCREEN_SCORE DESC, SYMBOL LIMIT ?)";

	public static final String FIND_NEXT_TO_COLLECT = "SELECT " + STOCK_COLUMNS + " FROM WEALTH_DISCOVER2_STOCK WHERE STATUS = 'shortlisted' ORDER BY SCREEN_SCORE DESC, SYMBOL LIMIT 1";

	// A collected share that still lacks a note of a role is researched next; a share whose evidence was collected more than the given days ago is collected again first (second parameter not used here).
	public static final String FIND_NEXT_TO_RESEARCH = "SELECT " + STOCK_COLUMNS + " FROM WEALTH_DISCOVER2_STOCK WHERE STATUS IN ('collected', 'researching') ORDER BY SCREEN_SCORE DESC, SYMBOL LIMIT 1";

	public static final String FIND_BY_STATUS = "SELECT " + STOCK_COLUMNS + " FROM WEALTH_DISCOVER2_STOCK WHERE STATUS = ? ORDER BY SCREEN_SCORE DESC NULLS LAST, SYMBOL";

	public static final String FIND_SHORTLIST = "SELECT " + STOCK_COLUMNS + " FROM WEALTH_DISCOVER2_STOCK WHERE STATUS IN ('shortlisted', 'collected', 'researching', 'researched', 'excluded', 'unavailable') "
			+ "ORDER BY SCREEN_SCORE DESC NULLS LAST, SYMBOL";

	public static final String FIND_ONE = "SELECT " + STOCK_COLUMNS + " FROM WEALTH_DISCOVER2_STOCK WHERE SYMBOL = ?";

	public static final String FIND_ALL = "SELECT " + STOCK_COLUMNS + " FROM WEALTH_DISCOVER2_STOCK";

	public static final String SET_STATUS = "UPDATE WEALTH_DISCOVER2_STOCK SET STATUS = ?, NOTE = ?, UPDT_DT = NOW() WHERE SYMBOL = ?";

	public static final String MARK_COLLECTED = "UPDATE WEALTH_DISCOVER2_STOCK SET STATUS = 'collected', NOTE = ?, COLLECTED_AT = NOW(), ATTEMPTS = 0, UPDT_DT = NOW() WHERE SYMBOL = ?";

	public static final String BUMP_ATTEMPTS = "UPDATE WEALTH_DISCOVER2_STOCK SET ATTEMPTS = ATTEMPTS + 1, NOTE = ?, UPDT_DT = NOW() WHERE SYMBOL = ?";

	// Adds one role's note (JSON text, second parameter) under its key (first parameter).
	public static final String PUT_NOTE = "UPDATE WEALTH_DISCOVER2_STOCK SET NOTES = JSONB_SET(NOTES, ARRAY[?], CAST(? AS JSONB), TRUE), STATUS = 'researching', ATTEMPTS = 0, UPDT_DT = NOW() WHERE SYMBOL = ?";

	public static final String MARK_RESEARCHED = "UPDATE WEALTH_DISCOVER2_STOCK SET STATUS = 'researched', RESEARCHED_AT = NOW(), UPDT_DT = NOW() WHERE SYMBOL = ?";

	// The stored share the evidence is kept under; made when it is not there yet.
	public static final String ENSURE_INSTRUMENT = "INSERT INTO WEALTH_INSTRUMENTS (ASSET_CLASS, SYMBOL, NAME, CURRENCY, UNIT, ISIN, EXCHANGE) VALUES ('indian_equity', ?, ?, 'INR', 'share', ?, 'NSE') "
			+ "ON CONFLICT (ASSET_CLASS, SYMBOL) DO UPDATE SET ISIN = COALESCE(WEALTH_INSTRUMENTS.ISIN, EXCLUDED.ISIN), EXCHANGE = COALESCE(WEALTH_INSTRUMENTS.EXCHANGE, EXCLUDED.EXCHANGE) RETURNING CAST(ID AS TEXT)";

	public static final String FIND_SETTING = "SELECT SETTING_VALUE FROM WEALTH_DISCOVER2_SETTINGS WHERE SETTING_KEY = ?";

	public static final String SAVE_SETTING = "INSERT INTO WEALTH_DISCOVER2_SETTINGS (SETTING_KEY, SETTING_VALUE, UPDT_DT) VALUES (?, ?, NOW()) ON CONFLICT (SETTING_KEY) DO UPDATE SET SETTING_VALUE = EXCLUDED.SETTING_VALUE, UPDT_DT = NOW()";

	public static final String DELETE_SETTING = "DELETE FROM WEALTH_DISCOVER2_SETTINGS WHERE SETTING_KEY = ?";

	public static final String COUNT_BY_STATUS = "SELECT STATUS, COUNT(*) FROM WEALTH_DISCOVER2_STOCK GROUP BY STATUS";

	public static final String INSERT_SCAN = "INSERT INTO WEALTH_DISCOVER2_SCANS (STATUS, UNIVERSE, SHORTLISTED, NOTE) VALUES ('collecting', ?, ?, ?) RETURNING CAST(ID AS TEXT)";

	private static final String SCAN_COLUMNS = "CAST(ID AS TEXT) AS ID, STATUS, UNIVERSE, SHORTLISTED, NOTE, CAST(TOP AS TEXT) AS TOP, STARTED_AT, FINISHED_AT";

	public static final String FIND_OPEN_SCAN = "SELECT " + SCAN_COLUMNS + " FROM WEALTH_DISCOVER2_SCANS WHERE STATUS NOT IN ('done', 'failed') ORDER BY STARTED_AT DESC LIMIT 1";

	public static final String FIND_LATEST_SCAN = "SELECT " + SCAN_COLUMNS + " FROM WEALTH_DISCOVER2_SCANS ORDER BY STARTED_AT DESC LIMIT 1";

	public static final String FIND_LATEST_DONE_SCAN = "SELECT " + SCAN_COLUMNS + " FROM WEALTH_DISCOVER2_SCANS WHERE STATUS = 'done' ORDER BY STARTED_AT DESC LIMIT 1";

	public static final String SET_SCAN_STATUS = "UPDATE WEALTH_DISCOVER2_SCANS SET STATUS = ?, NOTE = ?, UPDT_DT = NOW() WHERE ID = CAST(? AS UUID)";

	public static final String FINISH_SCAN = "UPDATE WEALTH_DISCOVER2_SCANS SET STATUS = ?, NOTE = ?, TOP = CAST(? AS JSONB), FINISHED_AT = NOW(), UPDT_DT = NOW() WHERE ID = CAST(? AS UUID)";

	// How many active holdings the user (first parameter) has in an industry (second) of the scanned list; and whether they hold the symbol (third).
	public static final String COUNT_SAME_INDUSTRY_HELD = "SELECT COUNT(DISTINCT UPPER(I.SYMBOL)) FROM WEALTH_HOLDINGS X JOIN WEALTH_ACCOUNTS A ON A.ID = X.ACCOUNT_ID JOIN WEALTH_INSTRUMENTS I ON I.ID = X.INSTRUMENT_ID "
			+ "JOIN WEALTH_DISCOVER2_STOCK S ON S.SYMBOL = UPPER(I.SYMBOL) WHERE A.USER_ID = CAST(? AS UUID) AND X.STATUS = 'active' AND I.ASSET_CLASS = 'indian_equity' AND S.INDUSTRY = ? AND S.SYMBOL <> ?";

	public static final String COUNT_HELD = "SELECT COUNT(*) FROM WEALTH_HOLDINGS X JOIN WEALTH_ACCOUNTS A ON A.ID = X.ACCOUNT_ID JOIN WEALTH_INSTRUMENTS I ON I.ID = X.INSTRUMENT_ID "
			+ "WHERE A.USER_ID = CAST(? AS UUID) AND X.STATUS = 'active' AND I.ASSET_CLASS = 'indian_equity' AND UPPER(I.SYMBOL) = ?";
}
