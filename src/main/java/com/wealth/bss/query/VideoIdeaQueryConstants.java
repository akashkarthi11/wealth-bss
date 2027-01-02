package com.wealth.bss.query;

// The Video ideas screen's SQL. Ids are passed as text and cast to a UUID; the sources and the trend are stored as JSON.
public final class VideoIdeaQueryConstants {

	private VideoIdeaQueryConstants() {
	}

	private static final String IDEA_COLUMNS = "CAST(ID AS TEXT) AS ID, CAST(CHANNEL_ID AS TEXT) AS CHANNEL_ID, TITLE, ANGLE, WHY_NOW, FORMAT, URGENCY, CAST(SOURCES AS TEXT) AS SOURCES, STATUS, ORIGIN, CAST(FOUND_ON AS TEXT) AS FOUND_ON, "
			+ "CAST(PLANNED_ON AS TEXT) AS PLANNED_ON, VIDEO_ID, "
			+ "TO_CHAR(PUBLISH_AT AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') AS PUBLISH_AT, CAST(TREND AS TEXT) AS TREND";

	// One channel's ideas: those waiting, under way or uploaded (kept for good), then the rejected ones found since the day given; expired ideas are never listed.
	public static final String FIND_IDEAS = "SELECT " + IDEA_COLUMNS + " FROM WEALTH_VIDEO_IDEAS WHERE CHANNEL_ID = CAST(? AS UUID) AND STATUS <> 'expired' AND (STATUS IN ('proposed', 'approved', 'built', 'uploaded') OR FOUND_ON >= ?) "
			+ "ORDER BY CASE STATUS WHEN 'proposed' THEN 0 WHEN 'approved' THEN 1 WHEN 'built' THEN 2 WHEN 'uploaded' THEN 3 ELSE 4 END, FOUND_ON DESC, TITLE LIMIT ?";

	public static final String FIND_IDEA = "SELECT " + IDEA_COLUMNS + " FROM WEALTH_VIDEO_IDEAS WHERE ID = CAST(? AS UUID)";

	// Titles found since the day given, whatever became of them: the next run is told not to repeat them.
	public static final String FIND_COVERED_TITLES = "SELECT TITLE FROM WEALTH_VIDEO_IDEAS WHERE CHANNEL_ID = CAST(? AS UUID) AND FOUND_ON >= ? ORDER BY FOUND_ON DESC, TITLE LIMIT ?";

	// TREND is the idea's trend as JSON, or null when it has none.
	public static final String INSERT_IDEA = "INSERT INTO WEALTH_VIDEO_IDEAS (CHANNEL_ID, TITLE, ANGLE, WHY_NOW, FORMAT, URGENCY, SOURCES, TREND, FOUND_ON) "
			+ "VALUES (CAST(? AS UUID), ?, ?, ?, ?, ?, CAST(? AS JSONB), CAST(? AS JSONB), ?)";

	// The owner's own idea: no news behind it, straight onto the plan (the day may be empty).
	public static final String INSERT_OWN_IDEA = "INSERT INTO WEALTH_VIDEO_IDEAS (CHANNEL_ID, TITLE, ANGLE, FORMAT, URGENCY, ORIGIN, STATUS, FOUND_ON, PLANNED_ON, DECIDED_AT) "
			+ "VALUES (CAST(? AS UUID), ?, ?, ?, 'evergreen', 'manual', 'approved', ?, CAST(? AS DATE), NOW())";

	// A gathered idea nobody decided on goes stale with its news; the owner's own ideas stay.
	public static final String EXPIRE_IDEAS = "UPDATE WEALTH_VIDEO_IDEAS SET STATUS = 'expired' WHERE CHANNEL_ID = CAST(? AS UUID) AND STATUS = 'proposed' AND ORIGIN = 'ai' AND FOUND_ON < ?";

	// Changes the status only when it is still the one the decision was made on.
	public static final String DECIDE_IDEA = "UPDATE WEALTH_VIDEO_IDEAS SET STATUS = ?, PLANNED_ON = ?, DECIDED_AT = NOW() WHERE ID = CAST(? AS UUID) AND STATUS = ?";

	// Only an idea still to decide or planned: a made or rejected one keeps its words.
	public static final String EDIT_IDEA = "UPDATE WEALTH_VIDEO_IDEAS SET TITLE = ?, ANGLE = ? WHERE ID = CAST(? AS UUID) AND STATUS IN ('proposed', 'approved')";

	public static final String FIND_PLANNED_DAYS = "SELECT CAST(PLANNED_ON AS TEXT) FROM WEALTH_VIDEO_IDEAS WHERE CHANNEL_ID = CAST(? AS UUID) AND STATUS IN ('approved', 'built') AND PLANNED_ON >= ?";

	// Starts a channel's run unless one of its own is going; the new run's id, or no row.
	public static final String START_RUN = "INSERT INTO WEALTH_VIDEO_IDEA_RUNS (CHANNEL_ID, RUN_DAY) SELECT CAST(? AS UUID), CAST(? AS DATE) "
			+ "WHERE NOT EXISTS (SELECT 1 FROM WEALTH_VIDEO_IDEA_RUNS WHERE STATUS = 'running' AND CHANNEL_ID = CAST(? AS UUID)) RETURNING CAST(ID AS TEXT)";

	public static final String FINISH_RUN = "UPDATE WEALTH_VIDEO_IDEA_RUNS SET STATUS = ?, HEADLINES = ?, KEPT = ?, NOTE = ?, FINISHED_AT = NOW() WHERE ID = CAST(? AS UUID) AND STATUS = 'running'";

	// A run still marked as going after this many seconds never finished (a restart).
	public static final String EXPIRE_RUNS = "UPDATE WEALTH_VIDEO_IDEA_RUNS SET STATUS = 'failed', NOTE = ?, FINISHED_AT = NOW() WHERE STATUS = 'running' AND STARTED_AT < NOW() - (? * INTERVAL '1 second')";

	public static final String FIND_LAST_RUN = "SELECT STATUS, HEADLINES, KEPT, NOTE, STARTED_AT FROM WEALTH_VIDEO_IDEA_RUNS WHERE CHANNEL_ID = CAST(? AS UUID) ORDER BY STARTED_AT DESC LIMIT 1";

	// The day's runs: how many worked or are going, how many failed, and when the newest started.
	public static final String COUNT_RUNS_ON = "SELECT COUNT(*) FILTER (WHERE STATUS IN ('running', 'done')) AS GOOD, COUNT(*) FILTER (WHERE STATUS = 'failed') AS FAILED, MAX(STARTED_AT) AS LAST_AT "
			+ "FROM WEALTH_VIDEO_IDEA_RUNS WHERE CHANNEL_ID = CAST(? AS UUID) AND RUN_DAY = ?";
}
