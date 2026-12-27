package com.wealth.bss.query;

// The SQL of the video channels. Ids are passed as text and cast to a UUID; the languages and search words are stored as JSON, the weekdays as an array.
public final class VideoChannelQueryConstants {

	private VideoChannelQueryConstants() {
	}

	private static final String COLUMNS = "CAST(C.ID AS TEXT) AS ID, C.TITLE, C.YOUTUBE_CHANNEL_ID, CAST(C.LANGUAGES AS TEXT) AS LANGUAGES, C.TOPIC, CAST(C.SEARCH_WORDS AS TEXT) AS SEARCH_WORDS, "
			+ "ARRAY_TO_STRING(C.LONG_DAYS, ',') AS LONG_DAYS, ARRAY_TO_STRING(C.SHORT_DAYS, ',') AS SHORT_DAYS, TO_CHAR(C.LONG_TIME, 'HH24:MI') AS LONG_TIME, "
			+ "TO_CHAR(C.SHORT_TIME, 'HH24:MI') AS SHORT_TIME, C.DESCRIPTION_LINE, C.ACTIVE";

	public static final String FIND_BY_USER = "SELECT " + COLUMNS + " FROM WEALTH_VIDEO_CHANNELS C WHERE C.USER_ID = CAST(? AS UUID) ORDER BY C.CREATED_AT, C.ID";

	public static final String FIND_ACTIVE = "SELECT " + COLUMNS + " FROM WEALTH_VIDEO_CHANNELS C JOIN WEALTH_USERS U ON U.ID = C.USER_ID WHERE C.ACTIVE AND U.ACTIVE ORDER BY C.CREATED_AT, C.ID";

	public static final String SAVE_YOUTUBE_CHANNEL_ID = "UPDATE WEALTH_VIDEO_CHANNELS SET YOUTUBE_CHANNEL_ID = ? WHERE ID = CAST(? AS UUID) AND YOUTUBE_CHANNEL_ID IS NULL";
}
