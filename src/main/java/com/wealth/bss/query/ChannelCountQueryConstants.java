package com.wealth.bss.query;

// The SQL of the YouTube and blog reports, one channel at a time. The searches and origins are stored as JSON.
public final class ChannelCountQueryConstants {

	private ChannelCountQueryConstants() {
	}

	public static final String FIND_SINCE = "SELECT SOURCE, CAST(DAY AS TEXT) AS DAY, ITEMS, VIEWS, LIKES, COMMENTS, SUBSCRIBERS, GOOGLE_CLICKS, GOOGLE_SHOWN, CAST(SEARCHES AS TEXT) AS SEARCHES, "
			+ "CAST(ORIGINS AS TEXT) AS ORIGINS, COUNTED_AT FROM WEALTH_CHANNEL_COUNTS WHERE CHANNEL_ID = CAST(? AS UUID) AND DAY >= ? ORDER BY SOURCE, DAY";

	public static final String FIND_PUBLIC_VIDEO_IDS = "SELECT DISTINCT VIDEO_ID FROM WEALTH_VIDEO_IDEAS WHERE CHANNEL_ID = CAST(? AS UUID) AND STATUS = 'uploaded' AND VIDEO_ID IS NOT NULL "
			+ "AND (PUBLISH_AT IS NULL OR PUBLISH_AT <= NOW())";

	// The searches and origins of the day are left as the laptop sent them. The table's key is still (source, day): a day another channel holds is left alone.
	public static final String SAVE_YOUTUBE = "INSERT INTO WEALTH_CHANNEL_COUNTS (CHANNEL_ID, SOURCE, DAY, ITEMS, VIEWS, LIKES, COMMENTS, SUBSCRIBERS) VALUES (CAST(? AS UUID), 'youtube', ?, ?, ?, ?, ?, ?) "
			+ "ON CONFLICT (SOURCE, DAY) DO UPDATE SET ITEMS = EXCLUDED.ITEMS, VIEWS = EXCLUDED.VIEWS, LIKES = EXCLUDED.LIKES, COMMENTS = EXCLUDED.COMMENTS, "
			+ "SUBSCRIBERS = COALESCE(EXCLUDED.SUBSCRIBERS, WEALTH_CHANNEL_COUNTS.SUBSCRIBERS), COUNTED_AT = NOW() "
			+ "WHERE WEALTH_CHANNEL_COUNTS.CHANNEL_ID = EXCLUDED.CHANNEL_ID";

	// The search phrases and origins go on the channel's newest YouTube count, as the laptop's report wrote them.
	public static final String SAVE_YOUTUBE_LISTS = "UPDATE WEALTH_CHANNEL_COUNTS SET SEARCHES = CAST(? AS JSONB), ORIGINS = CAST(? AS JSONB) WHERE CHANNEL_ID = CAST(? AS UUID) AND SOURCE = 'youtube' "
			+ "AND DAY = (SELECT MAX(DAY) FROM WEALTH_CHANNEL_COUNTS WHERE CHANNEL_ID = CAST(? AS UUID) AND SOURCE = 'youtube')";
}
