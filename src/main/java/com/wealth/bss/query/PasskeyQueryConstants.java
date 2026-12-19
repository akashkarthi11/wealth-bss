package com.wealth.bss.query;

// The passkey table's SQL. Ids are passed as text and cast to a UUID; times are read as ISO text in UTC.
public final class PasskeyQueryConstants {

	private PasskeyQueryConstants() {
	}

	private static final String COLUMNS = "SELECT CAST(ID AS TEXT) AS ID, CAST(USER_ID AS TEXT) AS USER_ID, CREDENTIAL_ID, USER_HANDLE, PUBLIC_KEY, SIGN_COUNT, LABEL, RP_ID, "
			+ "TO_CHAR(CRTD_DT AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') AS CREATED_AT, TO_CHAR(LAST_USED_AT AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') AS LAST_USED_AT FROM WEALTH_USER_PASSKEYS ";

	public static final String FIND_BY_USER = COLUMNS + "WHERE USER_ID = CAST(? AS UUID) ORDER BY CRTD_DT DESC NULLS LAST, ID";
	public static final String FIND_BY_CREDENTIAL = COLUMNS + "WHERE CREDENTIAL_ID = ?";
	public static final String FIND_BY_HANDLE = COLUMNS + "WHERE USER_HANDLE = ?";

	public static final String INSERT = "INSERT INTO WEALTH_USER_PASSKEYS (USER_ID, CREDENTIAL_ID, USER_HANDLE, PUBLIC_KEY, SIGN_COUNT, LABEL, RP_ID) VALUES (CAST(? AS UUID), ?, ?, ?, ?, ?, ?)";
	public static final String UPDATE_USAGE = "UPDATE WEALTH_USER_PASSKEYS SET SIGN_COUNT = ?, LAST_USED_AT = NOW() WHERE ID = CAST(? AS UUID)";
	public static final String DELETE_OWN = "DELETE FROM WEALTH_USER_PASSKEYS WHERE ID = CAST(? AS UUID) AND USER_ID = CAST(? AS UUID)";
}
