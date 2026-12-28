package com.wealth.bss.query;

// The SQL of the blog posts. They are written through an AI key (the owner's laptop holds one); the screens only read.
public final class BlogPostQueryConstants {

	private BlogPostQueryConstants() {
	}

	private static final String COLUMNS = "SLUG, TITLE, CAST(LABELS AS TEXT) AS LABELS, URL, VIDEO_ID, VIDEO_TALL, ONLINE_AT";

	// The list carries only the first paragraph, for the few lines on each card.
	public static final String FIND_ALL = "SELECT " + COLUMNS + ", SUBSTRING(HTML FROM '<p[ >].*?</p>') AS HTML FROM WEALTH_BLOG_POSTS ORDER BY ONLINE_AT DESC, SLUG";

	public static final String FIND_ONE = "SELECT " + COLUMNS + ", HTML FROM WEALTH_BLOG_POSTS WHERE SLUG = ?";

	// For an AI key: no text, but its size and fingerprint, so the sender sees which posts differ.
	public static final String FIND_LISTED = "SELECT " + COLUMNS + ", OCTET_LENGTH(HTML) AS HTML_BYTES, ENCODE(SHA256(CONVERT_TO(HTML, 'UTF8')), 'hex') AS HTML_SHA256 FROM WEALTH_BLOG_POSTS ORDER BY ONLINE_AT DESC, SLUG";

	public static final String COUNT = "SELECT COUNT(*) FROM WEALTH_BLOG_POSTS";

	// One row comes back when the post was written: INSERTED says new or changed. No row = it was already the same.
	public static final String SAVE = "INSERT INTO WEALTH_BLOG_POSTS AS B (SLUG, TITLE, LABELS, URL, VIDEO_ID, VIDEO_TALL, ONLINE_AT, HTML) VALUES (?, ?, CAST(? AS JSONB), ?, ?, ?, ?, ?) "
			+ "ON CONFLICT (SLUG) DO UPDATE SET TITLE = EXCLUDED.TITLE, LABELS = EXCLUDED.LABELS, URL = EXCLUDED.URL, VIDEO_ID = EXCLUDED.VIDEO_ID, VIDEO_TALL = EXCLUDED.VIDEO_TALL, "
			+ "ONLINE_AT = EXCLUDED.ONLINE_AT, HTML = EXCLUDED.HTML "
			+ "WHERE (B.TITLE, B.LABELS, B.URL, B.VIDEO_ID, B.VIDEO_TALL, B.ONLINE_AT, B.HTML) IS DISTINCT FROM (EXCLUDED.TITLE, EXCLUDED.LABELS, EXCLUDED.URL, EXCLUDED.VIDEO_ID, EXCLUDED.VIDEO_TALL, "
			+ "EXCLUDED.ONLINE_AT, EXCLUDED.HTML) RETURNING (XMAX = 0) AS INSERTED";

	// The last post is never taken out: an empty page is a fault of the sender, not a wish.
	public static final String REMOVE = "DELETE FROM WEALTH_BLOG_POSTS WHERE SLUG = ? AND (SELECT COUNT(*) FROM WEALTH_BLOG_POSTS) > 1";

	// The blog has no channel column: it belongs to the oldest channel, as rows without a channel do since 0156.
	public static final String FIRST_CHANNEL = "SELECT CAST(WEALTH_FIRST_VIDEO_CHANNEL() AS TEXT) AS ID";
}
