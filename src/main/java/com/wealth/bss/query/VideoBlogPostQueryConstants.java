package com.wealth.bss.query;

// The SQL of the blog posts the app itself sends to a channel's blog: one row per uploaded video.
public final class VideoBlogPostQueryConstants {

	private VideoBlogPostQueryConstants() {
	}

	private static final String AT = " AT TIME ZONE 'Asia/Kolkata', 'YYYY-MM-DD\"T\"HH24:MI')";

	// The channel's videos that are on YouTube, newest first, each with its post when it has one.
	public static final String FIND_FOR_CHANNEL = "SELECT COALESCE(P.TITLE, U.TITLE, '') AS TITLE, COALESCE(P.STATE, 'none') AS STATE, P.URL, TO_CHAR(U.PUBLISH_AT" + AT + " AS VIDEO_AT, "
			+ "TO_CHAR(P.ONLINE_AT" + AT + " AS ONLINE_AT, COALESCE(P.ONLINE_AT <= NOW(), FALSE) AS ONLINE, COALESCE(P.LINK_ADDED, FALSE) AS LINK_ADDED, COALESCE(JSONB_ARRAY_LENGTH(P.FAILED), 0) AS POINTS "
			+ "FROM WEALTH_VIDEO_UPLOADS U LEFT JOIN WEALTH_VIDEO_BLOG_POSTS P ON P.UPLOAD_ID = U.ID WHERE U.CHANNEL_ID = CAST(? AS UUID) AND U.STATE IN ('uploaded', 'done') "
			+ "ORDER BY U.PUBLISH_AT DESC, U.ID LIMIT 50";

	public static final String FIND_BY_UPLOAD = "SELECT CAST(ID AS TEXT) AS ID, STATE, TITLE, CAST(LABELS AS TEXT) AS LABELS, HTML, POST_ID, URL, ONLINE_AT, LINK_ADDED FROM WEALTH_VIDEO_BLOG_POSTS "
			+ "WHERE UPLOAD_ID = CAST(? AS UUID)";

	// The result of a check. A post that is already on the blog keeps its row: its text there is changed only by a publish.
	public static final String SAVE_CHECK = "INSERT INTO WEALTH_VIDEO_BLOG_POSTS AS P (CHANNEL_ID, UPLOAD_ID, STATE, TITLE, LABELS, HTML, FAILED) VALUES (CAST(? AS UUID), CAST(? AS UUID), ?, ?, CAST(? AS JSONB), ?, "
			+ "CAST(? AS JSONB)) ON CONFLICT (UPLOAD_ID) DO UPDATE SET STATE = EXCLUDED.STATE, TITLE = EXCLUDED.TITLE, LABELS = EXCLUDED.LABELS, HTML = EXCLUDED.HTML, FAILED = EXCLUDED.FAILED "
			+ "WHERE P.STATE <> 'sent'";

	// After a passed check of a post that is already on the blog: the new text waits in the row until it is published again.
	public static final String SAVE_TEXT = "UPDATE WEALTH_VIDEO_BLOG_POSTS SET TITLE = ?, LABELS = CAST(? AS JSONB), HTML = ? WHERE UPLOAD_ID = CAST(? AS UUID) AND STATE = 'sent'";

	// The post exists on Blogger as a draft; kept so that a second try changes it and does not make a second one.
	public static final String SAVE_DRAFT = "UPDATE WEALTH_VIDEO_BLOG_POSTS SET POST_ID = ? WHERE ID = CAST(? AS UUID) AND STATE <> 'sent'";

	public static final String SAVE_SENT = "UPDATE WEALTH_VIDEO_BLOG_POSTS SET STATE = 'sent', POST_ID = ?, URL = ?, SLUG = ?, ONLINE_AT = ?, FAILED = '[]' WHERE ID = CAST(? AS UUID)";

	public static final String SAVE_LINK_ADDED = "UPDATE WEALTH_VIDEO_BLOG_POSTS SET LINK_ADDED = TRUE WHERE ID = CAST(? AS UUID)";

	public static final String COUNT_ONLINE = "SELECT COUNT(*) FROM WEALTH_VIDEO_BLOG_POSTS WHERE CHANNEL_ID = CAST(? AS UUID) AND STATE = 'sent' AND ONLINE_AT <= NOW()";

	private static final String SHOWN = "P.SLUG, P.TITLE, CAST(P.LABELS AS TEXT) AS LABELS, P.URL, U.YOUTUBE_VIDEO_ID AS VIDEO_ID, (U.FORMAT = 'short') AS VIDEO_TALL, P.ONLINE_AT, CAST(P.CHANNEL_ID AS TEXT) AS CHANNEL_ID, "
			+ "C.TITLE AS CHANNEL_TITLE";
	private static final String SHOWN_FROM = " FROM WEALTH_VIDEO_BLOG_POSTS P JOIN WEALTH_VIDEO_UPLOADS U ON U.ID = P.UPLOAD_ID JOIN WEALTH_VIDEO_CHANNELS C ON C.ID = P.CHANNEL_ID WHERE P.STATE = 'sent' "
			+ "AND C.USER_ID = CAST(? AS UUID)";

	// The Blog screen: every sent post of the user's own channels, newest first, with its first paragraph only.
	public static final String FIND_SHOWN = "SELECT " + SHOWN + ", SUBSTRING(P.HTML FROM '<p[ >].*?</p>') AS HTML" + SHOWN_FROM + " ORDER BY P.ONLINE_AT DESC, P.SLUG";

	public static final String FIRST_CHANNEL = "SELECT CAST(ID AS TEXT) AS ID, TITLE FROM WEALTH_VIDEO_CHANNELS WHERE ID = WEALTH_FIRST_VIDEO_CHANNEL()";

	// The app plays the video itself, so the post's own frame is left out of the text shown here.
	public static final String FIND_SHOWN_ONE = "SELECT " + SHOWN + ", REGEXP_REPLACE(P.HTML, '<iframe[^>]*>[^<]*</iframe>', '', 'i') AS HTML" + SHOWN_FROM
			+ " AND P.CHANNEL_ID = CAST(? AS UUID) AND P.SLUG = ?";
}
