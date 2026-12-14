package com.wealth.bss.query;

public final class MovieQueryConstants {

	private MovieQueryConstants() {
	}

	private static final String COLUMNS = "ID, TITLE, FILE_NAME, CONTENT_TYPE, SIZE_BYTES, UPLOADED_BYTES, WIDTH, HEIGHT, VIDEO_CODEC, SOURCE_TYPE, STATUS, ERROR_TEXT, ARCHIVED_AT, CREATED_AT, OWNER_ID::text AS OWNER_ID, (SELECT COALESCE(NULLIF(U.DISPLAY_NAME, ''), U.EMAIL) FROM WEALTH_USERS U WHERE U.ID = WEALTH_MOVIES.OWNER_ID) AS OWNER_NAME";

	public static final String FIND_ALL = "SELECT " + COLUMNS + " FROM WEALTH_MOVIES WHERE STATUS <> 'deleted' ORDER BY CREATED_AT DESC";
	public static final String FIND_BY_OWNER = "SELECT " + COLUMNS + " FROM WEALTH_MOVIES WHERE OWNER_ID = ?::uuid AND STATUS <> 'deleted' ORDER BY CREATED_AT DESC";
	public static final String COUNT_UPLOADING_BY = "SELECT COUNT(*) FROM WEALTH_MOVIES WHERE STATUS = 'uploading' AND OWNER_ID = ?::uuid";
	public static final String FIND_BY_ID = "SELECT " + COLUMNS + " FROM WEALTH_MOVIES WHERE ID = ?::uuid";
	public static final String USED_BYTES = "SELECT COALESCE(SUM(SIZE_BYTES), 0) FROM WEALTH_MOVIES WHERE STATUS IN ('uploading', 'ready', 'archived')";
	public static final String ARCHIVE = "UPDATE WEALTH_MOVIES SET STATUS = 'archived', ARCHIVED_AT = NOW(), UPDATED_AT = NOW() WHERE ID = ?::uuid AND STATUS = 'ready'";
	public static final String RESTORE = "UPDATE WEALTH_MOVIES SET STATUS = 'ready', ARCHIVED_AT = NULL, UPDATED_AT = NOW() WHERE ID = ?::uuid AND STATUS = 'archived'";
	public static final String MARK_DELETED = "UPDATE WEALTH_MOVIES SET STATUS = 'deleted', UPDATED_AT = NOW() WHERE ID = ?::uuid AND STATUS IN ('uploading', 'ready', 'archived', 'failed')";
	public static final String COUNT_UPLOADING = "SELECT COUNT(*) FROM WEALTH_MOVIES WHERE STATUS = 'uploading'";
	public static final String INSERT = "INSERT INTO WEALTH_MOVIES (OWNER_ID, TITLE, FILE_NAME, CONTENT_TYPE, SIZE_BYTES, SOURCE_TYPE, STATUS) VALUES (?::uuid, ?, ?, ?, ?, 'file', 'uploading') RETURNING ID::text";
	public static final String SET_UPLOADED = "UPDATE WEALTH_MOVIES SET UPLOADED_BYTES = ?, UPDATED_AT = NOW() WHERE ID = ?::uuid AND STATUS = 'uploading'";
	public static final String MARK_READY = "UPDATE WEALTH_MOVIES SET STATUS = 'ready', UPLOADED_BYTES = SIZE_BYTES, WIDTH = ?, HEIGHT = ?, VIDEO_CODEC = ?, UPDATED_AT = NOW() WHERE ID = ?::uuid AND STATUS = 'uploading'";
	public static final String MARK_FAILED = "UPDATE WEALTH_MOVIES SET STATUS = 'failed', ERROR_TEXT = ?, UPDATED_AT = NOW() WHERE ID = ?::uuid AND STATUS = 'uploading'";
	public static final String INSERT_LINK = "INSERT INTO WEALTH_MOVIES (OWNER_ID, TITLE, FILE_NAME, CONTENT_TYPE, SIZE_BYTES, SOURCE_TYPE, SOURCE_URL, STATUS) VALUES (?::uuid, ?, ?, 'video/mp4', 0, 'link', ?, 'uploading') RETURNING ID::text";
	public static final String INSERT_YOUTUBE = "INSERT INTO WEALTH_MOVIES (OWNER_ID, TITLE, FILE_NAME, CONTENT_TYPE, SIZE_BYTES, SOURCE_TYPE, SOURCE_URL, STATUS) VALUES (?::uuid, ?, ?, 'video/x-youtube', 0, 'link', ?, 'ready') RETURNING ID::text";
	public static final String SET_SIZE = "UPDATE WEALTH_MOVIES SET SIZE_BYTES = ?, UPLOADED_BYTES = ?, UPDATED_AT = NOW() WHERE ID = ?::uuid AND STATUS = 'uploading'";
	public static final String SET_CONTENT_TYPE = "UPDATE WEALTH_MOVIES SET CONTENT_TYPE = ?, UPDATED_AT = NOW() WHERE ID = ?::uuid";
	public static final String IS_MEMBER = "SELECT COUNT(*) FROM WEALTH_MOVIE_PARTIES P WHERE P.MOVIE_ID = ?::uuid AND P.STATUS = 'open' AND (P.HOST_ID = ?::uuid OR EXISTS (SELECT 1 FROM WEALTH_MOVIE_PARTY_MEMBERS M WHERE M.PARTY_ID = P.ID AND M.USER_ID = ?::uuid))";
}
