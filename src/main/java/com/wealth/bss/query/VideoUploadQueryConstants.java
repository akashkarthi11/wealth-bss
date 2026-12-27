package com.wealth.bss.query;

// The SQL of the videos an AI makes with its key. Ids are passed as text and cast to a UUID; tags, texts and failed rules are stored as JSON.
public final class VideoUploadQueryConstants {

	private VideoUploadQueryConstants() {
	}

	private static final String COLUMNS = "CAST(ID AS TEXT) AS ID, CAST(CHANNEL_ID AS TEXT) AS CHANNEL_ID, CAST(IDEA_ID AS TEXT) AS IDEA_ID, CAST(KEY_ID AS TEXT) AS KEY_ID, KEY_NAME, LANGUAGE, FORMAT, STATE, "
			+ "TITLE, DESCRIPTION, CAST(TAGS AS TEXT) AS TAGS, CAST(TEXTS AS TEXT) AS TEXTS, THUMBNAIL_TEXT, SEO_PASSED, PUBLISH_AT, SESSION_ENC, SESSIONS, YOUTUBE_VIDEO_ID, COMMENT_ID, TOUCHED_AT";
	private static final String UNFINISHED = "('claimed', 'checked', 'open')";

	// The idea's claim that is not given up; an idea has at most one.
	public static final String FIND_LIVE = "SELECT " + COLUMNS + " FROM WEALTH_VIDEO_UPLOADS WHERE IDEA_ID = CAST(? AS UUID) AND STATE <> 'released'";

	// A claim is made only for an approved idea of that channel that has no claim; the new claim's id, or no row.
	public static final String CLAIM = "INSERT INTO WEALTH_VIDEO_UPLOADS (CHANNEL_ID, IDEA_ID, KEY_ID, KEY_NAME, LANGUAGE, FORMAT, PUBLISH_AT) "
			+ "SELECT I.CHANNEL_ID, I.ID, CAST(? AS UUID), ?, ?, I.FORMAT, ? FROM WEALTH_VIDEO_IDEAS I WHERE I.ID = CAST(? AS UUID) AND I.CHANNEL_ID = CAST(? AS UUID) AND I.STATUS IN ('approved', 'built') "
			+ "AND NOT EXISTS (SELECT 1 FROM WEALTH_VIDEO_UPLOADS U WHERE U.IDEA_ID = I.ID AND U.STATE <> 'released') RETURNING CAST(ID AS TEXT)";

	public static final String COUNT_UNFINISHED = "SELECT COUNT(*) FROM WEALTH_VIDEO_UPLOADS WHERE CHANNEL_ID = CAST(? AS UUID) AND STATE IN " + UNFINISHED;

	// The days in India, from the day given, that already hold a video of the channel: planned for another idea, uploaded with that public day, or claimed for it.
	public static final String FIND_TAKEN_DAYS = "SELECT CAST(PLANNED_ON AS TEXT) AS DAY FROM WEALTH_VIDEO_IDEAS WHERE CHANNEL_ID = CAST(? AS UUID) AND ID <> CAST(? AS UUID) AND STATUS IN ('approved', 'built') AND PLANNED_ON >= ? "
			+ "UNION SELECT CAST(CAST(PUBLISH_AT AT TIME ZONE 'Asia/Kolkata' AS DATE) AS TEXT) FROM WEALTH_VIDEO_IDEAS WHERE CHANNEL_ID = CAST(? AS UUID) AND ID <> CAST(? AS UUID) AND STATUS = 'uploaded' "
			+ "AND CAST(PUBLISH_AT AT TIME ZONE 'Asia/Kolkata' AS DATE) >= ? "
			+ "UNION SELECT CAST(CAST(PUBLISH_AT AT TIME ZONE 'Asia/Kolkata' AS DATE) AS TEXT) FROM WEALTH_VIDEO_UPLOADS WHERE CHANNEL_ID = CAST(? AS UUID) AND IDEA_ID <> CAST(? AS UUID) AND STATE <> 'released' "
			+ "AND CAST(PUBLISH_AT AT TIME ZONE 'Asia/Kolkata' AS DATE) >= ?";

	public static final String TOUCH = "UPDATE WEALTH_VIDEO_UPLOADS SET TOUCHED_AT = NOW() WHERE ID = CAST(? AS UUID)";

	// The texts of an SEO check; a passed check moves the claim on, a failed one sets it back. Not after the upload was opened: YouTube already has the texts.
	public static final String SAVE_CHECK = "UPDATE WEALTH_VIDEO_UPLOADS SET TITLE = ?, DESCRIPTION = ?, TAGS = CAST(? AS JSONB), TEXTS = CAST(? AS JSONB), THUMBNAIL_TEXT = ?, SEO_PASSED = ?, SEO_FAILED = CAST(? AS JSONB), "
			+ "STATE = CASE WHEN ? THEN 'checked' ELSE 'claimed' END, TOUCHED_AT = NOW() WHERE ID = CAST(? AS UUID) AND STATE IN ('claimed', 'checked')";

	// The upload address (encrypted) and the public time it was opened with; only after a passed check.
	public static final String SAVE_SESSION = "UPDATE WEALTH_VIDEO_UPLOADS SET SESSION_ENC = ?, SESSION_AT = NOW(), SESSIONS = SESSIONS + 1, PUBLISH_AT = ?, STATE = 'open', TOUCHED_AT = NOW() "
			+ "WHERE ID = CAST(? AS UUID) AND STATE IN ('checked', 'open') AND SEO_PASSED";

	// In one statement: the claim holds the video, and its idea moves to uploaded with the video's id and public time (as the laptop's move-to-history did).
	public static final String MARK_UPLOADED = "WITH UP AS (UPDATE WEALTH_VIDEO_UPLOADS SET STATE = 'uploaded', YOUTUBE_VIDEO_ID = ?, SESSION_ENC = NULL, UPLOADED_AT = NOW(), TOUCHED_AT = NOW() "
			+ "WHERE ID = CAST(? AS UUID) AND STATE = 'open' RETURNING IDEA_ID, YOUTUBE_VIDEO_ID, PUBLISH_AT), "
			+ "MOVED AS (UPDATE WEALTH_VIDEO_IDEAS I SET STATUS = 'uploaded', VIDEO_ID = UP.YOUTUBE_VIDEO_ID, PUBLISH_AT = UP.PUBLISH_AT FROM UP WHERE I.ID = UP.IDEA_ID AND I.STATUS IN ('approved', 'built') RETURNING I.ID) "
			+ "SELECT (SELECT COUNT(*) FROM UP) AS UPLOADS, (SELECT COUNT(*) FROM MOVED) AS IDEAS";

	public static final String MARK_DONE = "UPDATE WEALTH_VIDEO_UPLOADS SET STATE = 'done', COMMENT_ID = ?, DONE_AT = NOW(), TOUCHED_AT = NOW() WHERE ID = CAST(? AS UUID) AND STATE = 'uploaded'";

	// Gives a claim up before its video is on YouTube; the idea is free again.
	public static final String RELEASE = "UPDATE WEALTH_VIDEO_UPLOADS SET STATE = 'released', SESSION_ENC = NULL, TOUCHED_AT = NOW() WHERE ID = CAST(? AS UUID) AND STATE IN " + UNFINISHED;

	// Claims of a channel that nobody touched since the time given and that hold no video yet.
	public static final String FIND_STALE = "SELECT " + COLUMNS + " FROM WEALTH_VIDEO_UPLOADS WHERE CHANNEL_ID = CAST(? AS UUID) AND STATE IN " + UNFINISHED + " AND TOUCHED_AT < ? ORDER BY TOUCHED_AT";
}
