package com.wealth.bss.query;

// AI Discover: the shares the search goes through (wealth_discovery_universe) and the ones that passed (wealth_discovery_ideas).
public final class DiscoveryQueryConstants {

	private DiscoveryQueryConstants() {
	}

	// One share of the index list with the figures it was ranked by; a share already in the table keeps where it stands in the search.
	public static final String UPSERT_UNIVERSE = "INSERT INTO WEALTH_DISCOVERY_UNIVERSE (SYMBOL, NAME, INDUSTRY, ISIN, IN_INDEX, CLOSE_PRICE, HIGH_52W, LOW_52W, SCORE, SCREENED_AT) "
			+ "VALUES (?, ?, ?, ?, TRUE, ?, ?, ?, ?, NOW()) ON CONFLICT (SYMBOL) DO UPDATE SET NAME = EXCLUDED.NAME, INDUSTRY = EXCLUDED.INDUSTRY, ISIN = EXCLUDED.ISIN, IN_INDEX = TRUE, "
			+ "CLOSE_PRICE = EXCLUDED.CLOSE_PRICE, HIGH_52W = EXCLUDED.HIGH_52W, LOW_52W = EXCLUDED.LOW_52W, SCORE = EXCLUDED.SCORE, SCREENED_AT = NOW()";
	// the parameter is the comma-separated symbols of the list just read: a share that left the index is no longer picked
	public static final String MARK_LEFT_INDEX = "UPDATE WEALTH_DISCOVERY_UNIVERSE SET IN_INDEX = FALSE WHERE IN_INDEX AND NOT (SYMBOL = ANY (STRING_TO_ARRAY(?, ',')))";
	public static final String FIND_LAST_SCREENED_AT = "SELECT MAX(SCREENED_AT) FROM WEALTH_DISCOVERY_UNIVERSE";
	// The Indian shares held now by anyone, with the industry when the index list has it.
	public static final String FIND_HELD_SHARES = "SELECT UPPER(I.SYMBOL) AS SYMBOL, MAX(I.NAME) AS NAME, COALESCE(MAX(U.INDUSTRY), '') AS INDUSTRY FROM WEALTH_INSTRUMENTS I "
			+ "JOIN WEALTH_HOLDINGS H ON H.INSTRUMENT_ID = I.ID AND H.STATUS = 'active' LEFT JOIN WEALTH_DISCOVERY_UNIVERSE U ON U.SYMBOL = UPPER(I.SYMBOL) "
			+ "WHERE I.ASSET_CLASS = 'indian_equity' GROUP BY UPPER(I.SYMBOL) ORDER BY UPPER(I.SYMBOL)";
	public static final String FIND_INDEX_UNIVERSE = "SELECT SYMBOL, NAME, INDUSTRY FROM WEALTH_DISCOVERY_UNIVERSE WHERE IN_INDEX ORDER BY SYMBOL";

	// UPDT_DT is set by each change of where a share stands (this database has no trigger that does it), so it tells how long a share has been in its state; the daily ranking leaves it alone.
	private static final String STOCK_COLUMNS = "U.SYMBOL, U.NAME, U.INDUSTRY, U.ISIN, U.SCORE, U.STATUS, CAST(U.RUN_ID AS TEXT) AS RUN_ID, U.EXAMINED_AT, U.RESULT, U.UPDT_DT AS CHANGED_AT";
	public static final String FIND_IN_PROGRESS = "SELECT " + STOCK_COLUMNS + " FROM WEALTH_DISCOVERY_UNIVERSE U WHERE U.STATUS <> 'waiting' ORDER BY U.SYMBOL";
	// When a share that was looked at may be looked at again. Parameters, in order: hours for one whose evidence was not complete, days for one whose debate still asked for more data, days for one
	// whose debate stopped or was lost (none of these is written off), days for one that was decided.
	private static final String DUE_AT = "(U.EXAMINED_AT + CASE WHEN U.RESULT LIKE 'Evidence not complete%' THEN ? * INTERVAL '1 hour' WHEN U.RESULT LIKE 'DATA REQUIRED%' THEN ? * INTERVAL '1 day' "
			+ "WHEN U.RESULT LIKE 'The debate %' THEN ? * INTERVAL '1 day' ELSE ? * INTERVAL '1 day' END)";
	// The shares the search may take: in the index, waiting, ranked, held by nobody and not already listed.
	private static final String SEARCHABLE = "FROM WEALTH_DISCOVERY_UNIVERSE U WHERE U.IN_INDEX AND U.STATUS = 'waiting' AND U.SCORE IS NOT NULL "
			+ "AND NOT EXISTS (SELECT 1 FROM WEALTH_INSTRUMENTS I JOIN WEALTH_HOLDINGS H ON H.INSTRUMENT_ID = I.ID AND H.STATUS = 'active' WHERE I.ASSET_CLASS = 'indian_equity' AND UPPER(I.SYMBOL) = U.SYMBOL) "
			+ "AND NOT EXISTS (SELECT 1 FROM WEALTH_DISCOVERY_IDEAS D WHERE D.SYMBOL = U.SYMBOL AND D.STATUS = 'open')";
	// The next share to look at: the best ranked one that was never looked at or is due again (the parameters of DUE_AT).
	public static final String FIND_NEXT = "SELECT " + STOCK_COLUMNS + " " + SEARCHABLE + " AND (U.EXAMINED_AT IS NULL OR " + DUE_AT + " < NOW()) ORDER BY U.SCORE DESC, U.SYMBOL LIMIT 1";
	// When the next share is due (the parameters of DUE_AT); a moment in the past when one is due now, null when there is no share to search.
	public static final String FIND_NEXT_DUE_AT = "SELECT MIN(COALESCE(" + DUE_AT + ", U.CRTD_DT)) " + SEARCHABLE;
	public static final String MARK_PREPARING = "UPDATE WEALTH_DISCOVERY_UNIVERSE SET STATUS = 'preparing', RUN_ID = NULL, UPDT_DT = NOW() WHERE SYMBOL = ? AND STATUS = 'waiting'";
	public static final String MARK_DEBATING = "UPDATE WEALTH_DISCOVERY_UNIVERSE SET STATUS = 'debating', RUN_ID = CAST(? AS UUID), UPDT_DT = NOW() WHERE SYMBOL = ?";
	// parameters: the result text, the symbol
	public static final String MARK_EXAMINED = "UPDATE WEALTH_DISCOVERY_UNIVERSE SET STATUS = 'waiting', EXAMINED_AT = NOW(), RESULT = ?, UPDT_DT = NOW() WHERE SYMBOL = ?";
	// back in the queue without counting as looked at (the debate could not start)
	public static final String RELEASE = "UPDATE WEALTH_DISCOVERY_UNIVERSE SET STATUS = 'waiting', RUN_ID = NULL, UPDT_DT = NOW() WHERE SYMBOL = ?";

	// The share is added to wealth_instruments when it is not there yet, so its prices and evidence have somewhere to go; an existing one is left as it is.
	public static final String ENSURE_INSTRUMENT = "INSERT INTO WEALTH_INSTRUMENTS (ASSET_CLASS, SYMBOL, NAME, CURRENCY, UNIT, ISIN, EXCHANGE) VALUES ('indian_equity', ?, ?, 'INR', 'share', ?, 'NSE') "
			+ "ON CONFLICT (ASSET_CLASS, SYMBOL) DO UPDATE SET ISIN = COALESCE(WEALTH_INSTRUMENTS.ISIN, EXCLUDED.ISIN), EXCHANGE = COALESCE(WEALTH_INSTRUMENTS.EXCHANGE, EXCLUDED.EXCHANGE) RETURNING CAST(ID AS TEXT)";

	// A run with what its report decided; the buy price and the portfolio share are filled by the AI agent only for a BUY.
	public static final String FIND_RUN_RESULT = "SELECT R.TICKER AS SYMBOL, R.STOCK_NAME AS NAME, CAST(R.ID AS TEXT) AS RUN_ID, R.STATUS AS STATUS, R.UPDATED_AT AS CHANGED_AT, P.REPORT_JSON->>'decision' AS DECISION, "
			+ "P.REPORT_JSON->>'evidence_gate' AS EVIDENCE_GATE, CAST(NULLIF(P.REPORT_JSON->'cio'->>'confidence', '') AS NUMERIC) AS CONFIDENCE, "
			+ "CAST(NULLIF(P.REPORT_JSON->'cio'->>'buy_price', '') AS NUMERIC) AS BUY_PRICE, CAST(NULLIF(P.REPORT_JSON->'cio'->>'allocation_pct', '') AS NUMERIC) AS ALLOCATION_PCT, "
			+ "P.REPORT_JSON->'cio'->>'main_reason' AS REASON, P.REPORT_JSON->'cio'->>'biggest_risk' AS RISK, "
			+ "(SELECT STRING_AGG(M.ITEM, ', ') FROM JSONB_ARRAY_ELEMENTS_TEXT(CASE WHEN JSONB_TYPEOF(P.REPORT_JSON->'cio'->'missing_evidence') = 'array' THEN P.REPORT_JSON->'cio'->'missing_evidence' ELSE '[]' END) AS M(ITEM)) AS MISSING "
			+ "FROM WEALTH_STOCK_ADVISOR_RUNS R "
			+ "LEFT JOIN WEALTH_STOCK_ADVISOR_REPORTS P ON P.RUN_ID = R.ID WHERE R.ID = CAST(? AS UUID)";
	// the newest stored price of a share, by symbol
	public static final String FIND_LATEST_PRICE = "SELECT P.PRICE FROM WEALTH_INSTRUMENT_PRICES P JOIN WEALTH_INSTRUMENTS I ON I.ID = P.INSTRUMENT_ID WHERE I.ASSET_CLASS = 'indian_equity' "
			+ "AND UPPER(I.SYMBOL) = ? AND P.REJECTED_AT IS NULL ORDER BY P.AS_OF DESC LIMIT 1";

	// parameters: symbol, name, run id, confidence, buy price, portfolio share, reason, risk, days it stays listed
	public static final String INSERT_IDEA = "INSERT INTO WEALTH_DISCOVERY_IDEAS (SYMBOL, NAME, RUN_ID, CONFIDENCE, BUY_PRICE, ALLOCATION_PCT, REASON, RISK, EXPIRES_AT) "
			+ "VALUES (?, ?, CAST(? AS UUID), ?, ?, ?, ?, ?, NOW() + (? * INTERVAL '1 day')) ON CONFLICT DO NOTHING";
	public static final String EXPIRE_IDEAS = "UPDATE WEALTH_DISCOVERY_IDEAS SET STATUS = 'expired', UPDT_DT = NOW() WHERE STATUS = 'open' AND EXPIRES_AT < NOW()";
	public static final String COUNT_OPEN_IDEAS = "SELECT COUNT(*) FROM WEALTH_DISCOVERY_IDEAS WHERE STATUS = 'open'";
	public static final String FIND_OPEN_IDEAS = "SELECT D.SYMBOL, D.NAME, CAST(D.RUN_ID AS TEXT) AS RUN_ID, D.FOUND_AT, D.EXPIRES_AT, D.CONFIDENCE, D.BUY_PRICE, D.ALLOCATION_PCT, D.REASON, D.RISK "
			+ "FROM WEALTH_DISCOVERY_IDEAS D WHERE D.STATUS = 'open' ORDER BY D.FOUND_AT DESC";

	// How far the search is: the shares in the index, those looked at so far and today (the parameter is today's first moment), when the last one finished, and those waiting for data. A share
	// whose evidence was not complete is waiting, not looked at.
	public static final String FIND_PROGRESS = "SELECT COUNT(*) FILTER (WHERE IN_INDEX) AS UNIVERSE, "
			+ "COUNT(*) FILTER (WHERE EXAMINED_AT IS NOT NULL AND RESULT NOT LIKE 'Evidence not complete%') AS EXAMINED_TOTAL, "
			+ "COUNT(*) FILTER (WHERE EXAMINED_AT >= ? AND RESULT NOT LIKE 'Evidence not complete%') AS EXAMINED_TODAY, "
			+ "COUNT(*) FILTER (WHERE IN_INDEX AND RESULT LIKE 'Evidence not complete%') AS WAITING_FOR_DATA, "
			+ "MAX(EXAMINED_AT) FILTER (WHERE RESULT NOT LIKE 'Evidence not complete%') AS LAST_EXAMINED_AT FROM WEALTH_DISCOVERY_UNIVERSE";
	// the debates looked at since a moment (the parameter) that used the AI model: a share whose evidence was not complete costs no model call, so it is not counted
	public static final String COUNT_DEBATED_SINCE = "SELECT COUNT(*) FROM WEALTH_DISCOVERY_UNIVERSE WHERE EXAMINED_AT >= ? AND RESULT IS NOT NULL AND RESULT NOT LIKE 'Evidence not complete%'";
	// a Stock Advisor run of a held share that is still going (moved in the last minutes, the parameter): the search waits for it
	public static final String COUNT_OTHER_ACTIVE_RUNS = "SELECT COUNT(*) FROM WEALTH_STOCK_ADVISOR_RUNS R WHERE R.STATUS IN ('queued', 'running') AND R.UPDATED_AT > NOW() - (? * INTERVAL '1 minute') "
			+ "AND NOT EXISTS (SELECT 1 FROM WEALTH_DISCOVERY_UNIVERSE U WHERE U.RUN_ID = R.ID)";

	// The caller's own priced holdings in rupees (quantity x latest price), the base of an idea's quantity; 0 when nothing is held or priced.
	public static final String FIND_PORTFOLIO_VALUE = "SELECT COALESCE(SUM(X.QUANTITY * P.PRICE * CASE WHEN I.CURRENCY = 'INR' THEN 1 ELSE P.FX_TO_INR END), 0) FROM WEALTH_HOLDINGS X "
			+ "JOIN WEALTH_ACCOUNTS A ON A.ID = X.ACCOUNT_ID JOIN WEALTH_INSTRUMENTS I ON I.ID = X.INSTRUMENT_ID JOIN WEALTH_V_LATEST_PRICES P ON P.INSTRUMENT_ID = X.INSTRUMENT_ID "
			+ "WHERE A.USER_ID = CAST(? AS UUID) AND X.STATUS = 'active'";
}
