package com.wealth.bss.query;

// The SQL of the AI keys and of the log of their calls. Ids are passed as text and cast to a UUID; times are shown in India.
public final class AiKeyQueryConstants {

	private AiKeyQueryConstants() {
	}

	// The user's keys, those still working first; each with its calls since the time given (the start of today).
	public static final String FIND_BY_USER = "SELECT CAST(K.ID AS TEXT) AS ID, K.NAME, K.KEY_HINT, ARRAY_TO_STRING(K.CHANNEL_IDS, ',') AS CHANNEL_IDS, "
			+ "TO_CHAR(K.CREATED_AT AT TIME ZONE 'Asia/Kolkata', 'YYYY-MM-DD\"T\"HH24:MI') AS CREATED_AT, TO_CHAR(K.LAST_USED_AT AT TIME ZONE 'Asia/Kolkata', 'YYYY-MM-DD\"T\"HH24:MI') AS LAST_USED_AT, "
			+ "TO_CHAR(K.REVOKED_AT AT TIME ZONE 'Asia/Kolkata', 'YYYY-MM-DD\"T\"HH24:MI') AS REVOKED_AT, "
			+ "(SELECT COUNT(*) FROM WEALTH_AI_KEY_CALLS L WHERE L.KEY_ID = K.ID AND L.CALLED_AT >= ?) AS CALLS_TODAY "
			+ "FROM WEALTH_AI_KEYS K WHERE K.USER_ID = CAST(? AS UUID) ORDER BY (K.REVOKED_AT IS NOT NULL), K.CREATED_AT DESC, K.ID LIMIT 60";

	// Channel ids arrive as an array text such as {id,id}; null = every channel of the user.
	public static final String INSERT = "INSERT INTO WEALTH_AI_KEYS (USER_ID, NAME, KEY_HASH, KEY_HINT, CHANNEL_IDS) VALUES (CAST(? AS UUID), ?, ?, ?, CAST(? AS UUID[])) RETURNING CAST(ID AS TEXT)";

	// Only the user's own key, and only once.
	public static final String REVOKE = "UPDATE WEALTH_AI_KEYS SET REVOKED_AT = NOW() WHERE ID = CAST(? AS UUID) AND USER_ID = CAST(? AS UUID) AND REVOKED_AT IS NULL";

	// Only the user's own key. The log of its calls goes with it; an upload record made with it stays, without a key.
	public static final String REMOVE = "DELETE FROM WEALTH_AI_KEYS WHERE ID = CAST(? AS UUID) AND USER_ID = CAST(? AS UUID)";

	// The key a caller shows, by its SHA-256, with what decides whether it still works.
	public static final String FIND_BY_HASH = "SELECT CAST(K.ID AS TEXT) AS ID, CAST(K.USER_ID AS TEXT) AS USER_ID, K.NAME, K.CHANNEL_IDS IS NULL AS ALL_CHANNELS, ARRAY_TO_STRING(K.CHANNEL_IDS, ',') AS CHANNEL_IDS, "
			+ "K.REVOKED_AT IS NOT NULL AS CUT, U.ACTIVE AS USER_ACTIVE, U.ROLE AS USER_ROLE FROM WEALTH_AI_KEYS K JOIN WEALTH_USERS U ON U.ID = K.USER_ID WHERE K.KEY_HASH = ?";

	public static final String TOUCH = "UPDATE WEALTH_AI_KEYS SET LAST_USED_AT = NOW() WHERE ID = CAST(? AS UUID)";

	public static final String INSERT_CALL = "INSERT INTO WEALTH_AI_KEY_CALLS (KEY_ID, CHANNEL_ID, IDEA_ID, CALL, OK, NOTE) VALUES (CAST(? AS UUID), CAST(? AS UUID), CAST(? AS UUID), ?, ?, ?)";

	// The newest calls of the user's keys; the key id is sent twice, empty = every key.
	public static final String FIND_CALLS = "SELECT CAST(L.ID AS TEXT) AS ID, CAST(L.KEY_ID AS TEXT) AS KEY_ID, K.NAME AS KEY_NAME, CAST(L.CHANNEL_ID AS TEXT) AS CHANNEL_ID, C.TITLE AS CHANNEL_NAME, "
			+ "CAST(L.IDEA_ID AS TEXT) AS IDEA_ID, L.CALL, L.OK, L.NOTE, TO_CHAR(L.CALLED_AT AT TIME ZONE 'Asia/Kolkata', 'YYYY-MM-DD\"T\"HH24:MI:SS') AS CALLED_AT "
			+ "FROM WEALTH_AI_KEY_CALLS L JOIN WEALTH_AI_KEYS K ON K.ID = L.KEY_ID LEFT JOIN WEALTH_VIDEO_CHANNELS C ON C.ID = L.CHANNEL_ID "
			+ "WHERE K.USER_ID = CAST(? AS UUID) AND (? = '' OR L.KEY_ID = CAST(NULLIF(?, '') AS UUID)) ORDER BY L.CALLED_AT DESC, L.ID LIMIT 200";

	// How often a key did one call (not counting refusals) since the time given.
	public static final String COUNT_CALLS = "SELECT COUNT(*) FROM WEALTH_AI_KEY_CALLS WHERE KEY_ID = CAST(? AS UUID) AND CALL = ? AND OK AND CALLED_AT >= ?";

	public static final String DELETE_CALLS_BEFORE = "DELETE FROM WEALTH_AI_KEY_CALLS WHERE CALLED_AT < ?";
}
