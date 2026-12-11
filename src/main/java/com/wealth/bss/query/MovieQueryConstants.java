package com.wealth.bss.query;

public final class MovieQueryConstants {

	private MovieQueryConstants() {
	}

	private static final String COLUMNS = "ID, TITLE, FILE_NAME, CONTENT_TYPE, SIZE_BYTES, UPLOADED_BYTES, WIDTH, HEIGHT, VIDEO_CODEC, SOURCE_TYPE, STATUS, ERROR_TEXT, ARCHIVED_AT, CREATED_AT";

	public static final String FIND_ALL = "SELECT " + COLUMNS + " FROM WEALTH_MOVIES WHERE STATUS <> 'deleted' ORDER BY CREATED_AT DESC";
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
}
