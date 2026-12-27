package com.wealth.bss.query;

// The SQL of the blog posts. The owner's laptop writes them; the BSS only reads.
public final class BlogPostQueryConstants {

	private BlogPostQueryConstants() {
	}

	private static final String COLUMNS = "SLUG, TITLE, CAST(LABELS AS TEXT) AS LABELS, URL, VIDEO_ID, VIDEO_TALL, ONLINE_AT";

	public static final String FIND_ALL = "SELECT " + COLUMNS + ", NULL AS HTML FROM WEALTH_BLOG_POSTS ORDER BY ONLINE_AT DESC, SLUG";

	public static final String FIND_ONE = "SELECT " + COLUMNS + ", HTML FROM WEALTH_BLOG_POSTS WHERE SLUG = ?";
}
