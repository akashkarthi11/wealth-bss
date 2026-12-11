package com.wealth.bss.query;

public final class MoviePartyQueryConstants {

	private MoviePartyQueryConstants() {
	}

	private static final String PARTY = "SELECT P.ID, P.MOVIE_ID, M.TITLE AS MOVIE_TITLE, P.HOST_ID, P.STATUS, P.CREATED_AT FROM WEALTH_MOVIE_PARTIES P JOIN WEALTH_MOVIES M ON M.ID = P.MOVIE_ID";

	public static final String FIND_PARTY = PARTY + " WHERE P.ID = ?::uuid";
	public static final String FIND_OPEN_FOR_USER = PARTY + " WHERE P.STATUS = 'open' AND (P.HOST_ID = ?::uuid OR EXISTS (SELECT 1 FROM WEALTH_MOVIE_PARTY_MEMBERS X WHERE X.PARTY_ID = P.ID AND X.USER_ID = ?::uuid)) ORDER BY P.CREATED_AT DESC";
	public static final String MEMBERS = "SELECT PARTY_ID, USER_ID, JOINED_AT FROM WEALTH_MOVIE_PARTY_MEMBERS WHERE PARTY_ID = ?::uuid ORDER BY USER_ID";
	public static final String CREATE = "INSERT INTO WEALTH_MOVIE_PARTIES (MOVIE_ID, HOST_ID) VALUES (?::uuid, ?::uuid) RETURNING ID::text";
	public static final String ADD_MEMBER = "INSERT INTO WEALTH_MOVIE_PARTY_MEMBERS (PARTY_ID, USER_ID) VALUES (?::uuid, ?::uuid) ON CONFLICT DO NOTHING";
	public static final String MARK_JOINED = "UPDATE WEALTH_MOVIE_PARTY_MEMBERS SET JOINED_AT = COALESCE(JOINED_AT, NOW()) WHERE PARTY_ID = ?::uuid AND USER_ID = ?::uuid";
	public static final String CLOSE = "UPDATE WEALTH_MOVIE_PARTIES SET STATUS = 'closed', CLOSED_AT = NOW() WHERE ID = ?::uuid AND STATUS = 'open'";
	public static final String CLOSE_OPEN_OF_HOST = "UPDATE WEALTH_MOVIE_PARTIES SET STATUS = 'closed', CLOSED_AT = NOW() WHERE HOST_ID = ?::uuid AND STATUS = 'open'";
}
