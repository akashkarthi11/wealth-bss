package com.wealth.bss.query;

// SQL for online graphics (Kaggle, Modal) that render waiting video parts (migrations 0179, 0180 and 0186).
public final class RenderCloudQueryConstants {

	private RenderCloudQueryConstants() {
	}

	private static final String IST = " AT TIME ZONE 'Asia/Kolkata', 'YYYY-MM-DD\"T\"HH24:MI')";

	// USED_MINUTES: the sessions of the last 7 days. RUN_SECONDS: the open session's age, -1 when none. SILENT_SECONDS: since its laptop row last called, -1 when never.
	private static final String COLUMNS = "c.id::text AS ID, c.user_id::text AS USER_ID, c.account AS ACCOUNT, c.key_enc AS KEY_ENC, c.key_hint AS KEY_HINT, c.hours_max AS HOURS_MAX, c.video AS VIDEO, "
			+ "c.state AS STATE, coalesce(c.note, '') AS NOTE, c.laptop_id::text AS LAPTOP_ID, c.person AS PERSON, c.provider AS PROVIDER, c.money_max AS MONEY_MAX, to_char(c.created_at" + IST + " AS CREATED_AT, "
			+ "coalesce((SELECT round(sum(extract(epoch FROM coalesce(r.ended_at, now()) - r.started_at)) / 60) FROM wealth_render_cloud_runs r "
			+ "WHERE r.cloud_id = c.id AND r.started_at > now() - interval '7 days'), 0)::bigint AS USED_MINUTES, "
			+ "coalesce((SELECT ceil(sum(extract(epoch FROM coalesce(r.ended_at, now()) - r.started_at) * r.cost_times) / 60) FROM wealth_render_cloud_runs r "
			+ "WHERE r.cloud_id = c.id AND r.started_at >= date_trunc('month', now() AT TIME ZONE 'Asia/Kolkata') AT TIME ZONE 'Asia/Kolkata'), 0)::bigint AS MONTH_MINUTES, "
			+ "coalesce((SELECT round(extract(epoch FROM now() - r.started_at)) FROM wealth_render_cloud_runs r WHERE r.cloud_id = c.id AND r.ended_at IS NULL), -1)::bigint AS RUN_SECONDS, "
			+ "coalesce((SELECT round(extract(epoch FROM now() - l.last_used_at)) FROM wealth_render_laptops l WHERE l.id = c.laptop_id AND l.revoked_at IS NULL), -1)::bigint AS SILENT_SECONDS ";

	public static final String FIND_BY_USER = "SELECT " + COLUMNS + "FROM wealth_render_clouds c WHERE c.user_id = ?::uuid AND c.provider = 'kaggle' ORDER BY c.created_at, c.id";

	public static final String FIND_MODAL = "SELECT " + COLUMNS + "FROM wealth_render_clouds c WHERE c.user_id = ?::uuid AND c.provider = 'modal' ORDER BY c.created_at, c.id";

	public static final String FIND_ONE = "SELECT " + COLUMNS + "FROM wealth_render_clouds c WHERE c.user_id = ?::uuid AND c.id = ?::uuid";

	public static final String FIND_ALL = "SELECT " + COLUMNS + "FROM wealth_render_clouds c JOIN wealth_users u ON u.id = c.user_id WHERE u.active ORDER BY c.user_id, c.provider, c.created_at, c.id";

	public static final String INSERT = "INSERT INTO wealth_render_clouds (user_id, provider, account, key_enc, key_hint, hours_max, video, person) VALUES (?::uuid, 'kaggle', ?, ?, ?, ?, ?, ?)";

	// A key put in again: the account starts clean.
	public static final String REPLACE = "UPDATE wealth_render_clouds SET account = ?, key_enc = ?, key_hint = ?, hours_max = ?, video = ?, person = ?, state = 'ready', note = NULL "
			+ "WHERE id = ?::uuid AND user_id = ?::uuid";

	public static final String SAVE_SETTINGS = "UPDATE wealth_render_clouds SET hours_max = ?, video = ?, person = ? WHERE id = ?::uuid AND user_id = ?::uuid";

	public static final String INSERT_MODAL = "INSERT INTO wealth_render_clouds (user_id, provider, account, key_enc, key_hint, money_max, video, person) VALUES (?::uuid, 'modal', ?, ?, ?, ?, ?, 'Me')";

	public static final String REPLACE_MODAL = "UPDATE wealth_render_clouds SET account = ?, key_enc = ?, key_hint = ?, money_max = ?, video = ?, state = 'ready', note = NULL "
			+ "WHERE id = ?::uuid AND user_id = ?::uuid AND provider = 'modal'";

	public static final String SAVE_MONEY = "UPDATE wealth_render_clouds SET money_max = ?, video = ? WHERE id = ?::uuid AND user_id = ?::uuid AND provider = 'modal'";

	public static final String SAVE_STATE = "UPDATE wealth_render_clouds SET state = ?, note = ? WHERE id = ?::uuid";

	public static final String SAVE_ACCOUNT = "UPDATE wealth_render_clouds SET account = ? WHERE id = ?::uuid";

	public static final String SAVE_LAPTOP = "UPDATE wealth_render_clouds SET laptop_id = ?::uuid WHERE id = ?::uuid";

	public static final String DELETE = "DELETE FROM wealth_render_clouds WHERE id = ?::uuid AND user_id = ?::uuid";

	// The index on open sessions lets only one in.
	public static final String OPEN_RUN = "INSERT INTO wealth_render_cloud_runs (cloud_id, why) VALUES (?::uuid, ?) ON CONFLICT DO NOTHING";

	// A session on a dearer card: its minutes count cost_times against the month's money (migration 0187).
	public static final String OPEN_RUN_TIMES = "INSERT INTO wealth_render_cloud_runs (cloud_id, why, cost_times) VALUES (?::uuid, ?, ?) ON CONFLICT DO NOTHING";

	public static final String CLOSE_RUN = "UPDATE wealth_render_cloud_runs SET ended_at = now(), ended_as = ?, card = ? WHERE cloud_id = ?::uuid AND ended_at IS NULL";

	public static final String LAST_RUN = "SELECT to_char(started_at" + IST + " AS STARTED_AT, coalesce(to_char(ended_at" + IST + ", '') AS ENDED_AT, why AS WHY, coalesce(card, '') AS CARD, "
			+ "coalesce(ended_as, '') AS ENDED_AS FROM wealth_render_cloud_runs WHERE cloud_id = ?::uuid ORDER BY started_at DESC LIMIT 1";

	// Parts of the user's open video that no laptop took for five minutes.
	// Parts of a planned video count only from its start time, and only when an online graphics account is among its ticked devices.
	public static final String WAITING = "SELECT count(*) FROM wealth_render_parts p JOIN wealth_render_jobs j ON j.id = p.job_id LEFT JOIN wealth_video_ideas i ON i.id = j.idea_id "
			+ "WHERE j.user_id = ?::uuid AND j.status = 'open' AND j.kind = 'cartoon' AND p.state = 'waiting' AND p.updated_at < now() - interval '5 minutes' "
			+ "AND (i.id IS NULL OR ((i.film_at IS NULL OR i.film_at <= now()) AND (cardinality(i.film_on) = 0 "
			+ "OR i.film_on && ARRAY(SELECT c.laptop_id FROM wealth_render_clouds c WHERE c.user_id = j.user_id AND c.laptop_id IS NOT NULL))))";

	// The same count for one account: a planned video's parts count only when its ticked devices are none or include this account's laptop row.
	public static final String WAITING_FOR = "SELECT count(*) FROM wealth_render_parts p JOIN wealth_render_jobs j ON j.id = p.job_id LEFT JOIN wealth_video_ideas i ON i.id = j.idea_id "
			+ "WHERE j.user_id = ?::uuid AND j.status = 'open' AND j.kind = 'cartoon' AND p.state = 'waiting' AND p.updated_at < now() - interval '5 minutes' "
			+ "AND (i.id IS NULL OR ((i.film_at IS NULL OR i.film_at <= now()) AND (cardinality(i.film_on) = 0 OR ?::uuid = ANY(i.film_on))))";

	// Shots of an AI video that no laptop took for two minutes and that this account's laptop row may take.
	public static final String SHOTS_WAITING = "SELECT count(*) FROM wealth_render_parts p JOIN wealth_render_jobs j ON j.id = p.job_id LEFT JOIN wealth_video_ideas i ON i.id = j.idea_id "
			+ "WHERE j.user_id = ?::uuid AND j.status = 'open' AND j.kind = 'ai' AND p.state = 'waiting' AND p.tries < 3 AND p.updated_at < now() - interval '2 minutes' "
			+ "AND (i.id IS NULL OR ((i.film_at IS NULL OR i.film_at <= now()) AND (cardinality(i.film_on) = 0 OR ?::uuid = ANY(i.film_on))))";

	// Waiting shots marked for the better model: one is enough to start the session on the larger card.
	public static final String HARD_SHOTS_WAITING = "SELECT count(*) FROM wealth_render_parts p JOIN wealth_render_jobs j ON j.id = p.job_id "
			+ "JOIN wealth_video_shots s ON s.idea_id = j.idea_id AND s.n = p.part_no "
			+ "WHERE j.user_id = ?::uuid AND j.status = 'open' AND j.kind = 'ai' AND p.state = 'waiting' AND p.tries < 3 AND s.quality = 'high'";

	// The row works again with a new key; what the last session said about itself is dropped.
	public static final String NEW_KEY = "UPDATE wealth_render_laptops SET name = ?, key_hash = ?, key_hint = ?, revoked_at = NULL, health = NULL, last_used_at = NULL WHERE id = ?::uuid AND user_id = ?::uuid";

	public static final String LAPTOP_HEALTH = "SELECT coalesce(health, '') FROM wealth_render_laptops WHERE id = ?::uuid";

	public static final String WORKING_ON = "SELECT j.title AS TITLE, p.part_no AS PART_NO, j.parts AS PARTS FROM wealth_render_parts p JOIN wealth_render_jobs j ON j.id = p.job_id "
			+ "WHERE p.laptop_id = ?::uuid AND p.state = 'rendering' AND j.status = 'open' ORDER BY p.part_no LIMIT 1";

	// AI video trials of characters (migration 0184) that an online graphics session can make.
	public static final String TRIALS_WAITING = "SELECT count(*) FROM wealth_character_trials t JOIN wealth_characters c ON c.id = t.character_id WHERE c.user_id = ?::uuid AND t.state = 'waiting'";

	public static final String SET_DESIGN = "UPDATE wealth_render_laptops SET can_design = ? WHERE id = ?::uuid";

	public static final String TRIAL_HELD = "SELECT count(*) FROM wealth_character_trials WHERE laptop_id = ?::uuid AND state = 'making'";

	// A trial the session left unfinished: done when a clip arrived, else failed. The note goes first.
	public static final String CLOSE_HELD_TRIAL = "UPDATE wealth_character_trials t SET state = CASE WHEN EXISTS (SELECT 1 FROM wealth_character_trial_clips k WHERE k.character_id = t.character_id) "
			+ "THEN 'done' ELSE 'failed' END, note = left(? || CASE WHEN t.note = '' THEN '' ELSE ' ' || t.note END, 1000), progress = '', updated_at = now() "
			+ "WHERE t.laptop_id = ?::uuid AND t.state = 'making'";
}
