package com.wealth.bss.query;

// The SQL of the guides an AI reads for a channel. Every save is a new version; the highest version of a kind is the one in use.
public final class VideoGuideQueryConstants {

	private VideoGuideQueryConstants() {
	}

	private static final String HEAD = "CAST(G.ID AS TEXT) AS ID, CAST(G.CHANNEL_ID AS TEXT) AS CHANNEL_ID, G.KIND, G.VERSION, G.SAVED_BY, "
			+ "TO_CHAR(G.CREATED_AT AT TIME ZONE 'Asia/Kolkata', 'YYYY-MM-DD\"T\"HH24:MI') AS CREATED_AT";

	// The version in use of each kind, with its text.
	public static final String FIND_CURRENT = "SELECT DISTINCT ON (G.KIND) " + HEAD + ", G.BODY FROM WEALTH_VIDEO_GUIDES G WHERE G.CHANNEL_ID = CAST(? AS UUID) ORDER BY G.KIND, G.VERSION DESC";

	// Every version of one kind, newest first, without the text.
	public static final String FIND_VERSIONS = "SELECT " + HEAD + ", NULL AS BODY FROM WEALTH_VIDEO_GUIDES G WHERE G.CHANNEL_ID = CAST(? AS UUID) AND G.KIND = ? ORDER BY G.VERSION DESC LIMIT 200";

	public static final String FIND_VERSION = "SELECT " + HEAD + ", G.BODY FROM WEALTH_VIDEO_GUIDES G WHERE G.CHANNEL_ID = CAST(? AS UUID) AND G.KIND = ? AND G.VERSION = ?";

	// The next version of a kind. Two saves at once ask for the same number: the second is refused by the unique key and is tried again.
	public static final String INSERT_NEXT = "INSERT INTO WEALTH_VIDEO_GUIDES (CHANNEL_ID, KIND, VERSION, BODY, SAVED_BY) SELECT CAST(? AS UUID), ?, COALESCE(MAX(VERSION), 0) + 1, ?, ? "
			+ "FROM WEALTH_VIDEO_GUIDES WHERE CHANNEL_ID = CAST(? AS UUID) AND KIND = ? RETURNING VERSION";

	// The first version of a kind for a channel that has none; nothing happens when it has one by now.
	public static final String INSERT_FIRST = "INSERT INTO WEALTH_VIDEO_GUIDES (CHANNEL_ID, KIND, VERSION, BODY, SAVED_BY) VALUES (CAST(? AS UUID), ?, 1, ?, ?) ON CONFLICT (CHANNEL_ID, KIND, VERSION) DO NOTHING";

	// The user's oldest channel that has guides: a new channel starts with a copy of them.
	public static final String FIND_SOURCE_CHANNEL = "SELECT CAST(C.ID AS TEXT) AS ID FROM WEALTH_VIDEO_CHANNELS C WHERE C.USER_ID = CAST(? AS UUID) AND C.ID <> CAST(? AS UUID) "
			+ "AND EXISTS (SELECT 1 FROM WEALTH_VIDEO_GUIDES G WHERE G.CHANNEL_ID = C.ID) ORDER BY C.CREATED_AT, C.ID LIMIT 1";

	public static final String FIND_USER_NAME = "SELECT COALESCE(DISPLAY_NAME, '') AS DISPLAY_NAME FROM WEALTH_USERS WHERE ID = CAST(? AS UUID)";
}
