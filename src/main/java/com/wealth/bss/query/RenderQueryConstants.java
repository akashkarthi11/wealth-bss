package com.wealth.bss.query;

// SQL for the render laptops, their jobs and the parts of a job (migration 0166).
public final class RenderQueryConstants {

	private RenderQueryConstants() {
	}

	private static final String IST = "'Asia/Kolkata', 'YYYY-MM-DD\"T\"HH24:MI'";

	public static final String FIND_LAPTOPS = "SELECT id::text AS ID, name AS NAME, key_hint AS KEY_HINT, to_char(created_at AT TIME ZONE 'Asia/Kolkata', 'YYYY-MM-DD\"T\"HH24:MI') AS CREATED_AT, "
			+ "to_char(last_used_at AT TIME ZONE 'Asia/Kolkata', 'YYYY-MM-DD\"T\"HH24:MI') AS LAST_USED_AT, to_char(revoked_at AT TIME ZONE 'Asia/Kolkata', 'YYYY-MM-DD\"T\"HH24:MI') AS REVOKED_AT, "
			+ "coalesce(last_used_at > now() - interval '150 seconds' AND revoked_at IS NULL, false) AS ONLINE, coalesce(health, '') AS HEALTH "
			+ "FROM wealth_render_laptops WHERE user_id = ?::uuid ORDER BY (revoked_at IS NOT NULL), created_at";

	public static final String INSERT_LAPTOP = "INSERT INTO wealth_render_laptops (user_id, name, key_hash, key_hint) VALUES (?::uuid, ?, ?, ?) RETURNING id::text";

	public static final String REVOKE_LAPTOP = "UPDATE wealth_render_laptops SET revoked_at = now() WHERE id = ?::uuid AND user_id = ?::uuid AND revoked_at IS NULL";

	// Only for a laptop of this user: an unfinished part of a cut or removed laptop goes back for the others.
	public static final String RELEASE_PARTS = "UPDATE wealth_render_parts p SET state = 'waiting', laptop_id = NULL, bytes = 0, updated_at = now() FROM wealth_render_jobs j "
			+ "WHERE j.id = p.job_id AND j.user_id = ?::uuid AND p.laptop_id = ?::uuid AND p.state = 'rendering'";

	public static final String DELETE_LAPTOP = "DELETE FROM wealth_render_laptops WHERE id = ?::uuid AND user_id = ?::uuid";

	public static final String FIND_BY_HASH = "SELECT l.id::text AS ID, l.user_id::text AS USER_ID, l.name AS NAME, (l.revoked_at IS NOT NULL) AS CUT, u.active AS USER_ACTIVE, u.role AS USER_ROLE "
			+ "FROM wealth_render_laptops l JOIN wealth_users u ON u.id = l.user_id WHERE l.key_hash = ?";

	public static final String TOUCH = "UPDATE wealth_render_laptops SET last_used_at = now() WHERE id = ?::uuid";

	public static final String SAVE_HEALTH = "UPDATE wealth_render_laptops SET health = ?, health_at = now() WHERE id = ?::uuid";

	public static final String FIND_HISTORY = "SELECT p.laptop_id::text AS LAPTOP_ID, j.title AS TITLE, p.part_no AS PART_NO, j.parts AS PARTS, p.state AS STATE, p.bytes AS BYTES, "
			+ "to_char(p.updated_at AT TIME ZONE 'Asia/Kolkata', 'YYYY-MM-DD\"T\"HH24:MI') AS AT FROM wealth_render_parts p JOIN wealth_render_jobs j ON j.id = p.job_id "
			+ "WHERE j.user_id = ?::uuid AND p.laptop_id IS NOT NULL ORDER BY p.updated_at DESC LIMIT 100";

	// A job with what its planned video says about joining; a job with no planned video is joined on the maker laptop.
	private static final String JOB = "SELECT j.id::text AS ID, j.title AS TITLE, j.parts AS PARTS, j.width AS WIDTH, j.blur AS BLUR, j.status AS STATUS, coalesce(j.idea_id::text, '') AS IDEA_ID, "
			+ "coalesce(i.join_in, 'maker') AS JOIN_IN, j.sound_bytes AS SOUND_BYTES, j.video_bytes AS VIDEO_BYTES, j.join_note AS JOIN_NOTE FROM wealth_render_jobs j LEFT JOIN wealth_video_ideas i ON i.id = j.idea_id ";

	public static final String FIND_OPEN_JOB = JOB + "WHERE j.user_id = ?::uuid AND j.status = 'open'";

	public static final String FIND_JOB = JOB + "WHERE j.id = ?::uuid AND j.user_id = ?::uuid";

	// A planned video of this user that is still to be made.
	public static final String OWNS_IDEA = "SELECT count(*) FROM wealth_video_ideas i JOIN wealth_video_channels c ON c.id = i.channel_id WHERE i.id = ?::uuid AND c.user_id = ?::uuid AND i.status IN ('approved', 'built')";

	public static final String SAVE_SOUND = "UPDATE wealth_render_jobs SET sound_bytes = ? WHERE id = ?::uuid AND status = 'open'";

	public static final String SAVE_JOINED = "UPDATE wealth_render_jobs SET status = 'joined', video_bytes = ?, joined_at = now(), join_note = '' WHERE id = ?::uuid AND status = 'open'";

	public static final String SAVE_JOIN_NOTE = "UPDATE wealth_render_jobs SET join_note = ? WHERE id = ?::uuid";

	// Joined videos no longer needed: an older one of the same planned video, one whose video is on YouTube or gone, or one kept a week.
	public static final String CLOSE_JOINED = "UPDATE wealth_render_jobs j SET status = 'done' WHERE j.user_id = ?::uuid AND j.status = 'joined' AND (j.idea_id = nullif(?, '')::uuid OR j.joined_at < now() - interval '7 days' "
			+ "OR NOT EXISTS (SELECT 1 FROM wealth_video_ideas i WHERE i.id = j.idea_id AND i.status IN ('approved', 'built'))) RETURNING j.id::text";

	public static final String FIND_PARTS = "SELECT p.part_no AS PART_NO, p.laptop_id::text AS LAPTOP_ID, coalesce(l.name, '') AS LAPTOP, p.state AS STATE, p.bytes AS BYTES, p.sha256 AS SHA256 "
			+ "FROM wealth_render_parts p LEFT JOIN wealth_render_laptops l ON l.id = p.laptop_id WHERE p.job_id = ?::uuid ORDER BY p.part_no";

	public static final String INSERT_JOB = "INSERT INTO wealth_render_jobs (user_id, title, parts, width, blur, idea_id, fps) VALUES (?::uuid, ?, ?, ?, ?, nullif(?, '')::uuid, "
			+ "coalesce((SELECT i.fps FROM wealth_video_ideas i WHERE i.id = nullif(?, '')::uuid), 60)) RETURNING id::text";

	// Pictures a second of a job (migration 0182); 60 is what every laptop program films.
	public static final String JOB_FPS = "SELECT fps FROM wealth_render_jobs WHERE id = ?::uuid";

	public static final String SAVE_JOB_FPS = "UPDATE wealth_render_jobs SET fps = ? WHERE id = ?::uuid AND status = 'open'";

	public static final String INSERT_PARTS = "INSERT INTO wealth_render_parts (job_id, part_no) SELECT ?::uuid, n FROM generate_series(1, ?) n";

	public static final String CLOSE_OPEN_JOBS = "UPDATE wealth_render_jobs SET status = ? WHERE user_id = ?::uuid AND status = 'open' AND kind = 'cartoon' RETURNING id::text";

	// One statement, so two laptops can never take the same part: the laptop's own unfinished part first, then a waiting one, then one left silent.
	// A job tied to a planned video gives parts only from its start time and only to the laptops ticked for it.
	// A job that is not at 60 pictures a second goes only to a laptop program that films other rates.
	public static final String CLAIM = "UPDATE wealth_render_parts SET laptop_id = ?::uuid, state = 'rendering', updated_at = now() WHERE (job_id, part_no) = ("
			+ "SELECT p.job_id, p.part_no FROM wealth_render_parts p JOIN wealth_render_jobs j ON j.id = p.job_id LEFT JOIN wealth_video_ideas i ON i.id = j.idea_id WHERE j.user_id = ?::uuid AND j.status = 'open' AND j.kind = 'cartoon' "
			+ "AND (p.state = 'waiting' OR (p.state = 'rendering' AND (p.laptop_id = ?::uuid OR p.updated_at < now() - interval '10 minutes'))) "
			+ "AND (i.id IS NULL OR ((i.film_at IS NULL OR i.film_at <= now()) AND (cardinality(i.film_on) = 0 OR ?::uuid = ANY(i.film_on)))) AND (j.fps = 60 OR ?) "
			+ "ORDER BY (p.laptop_id = ?::uuid) DESC NULLS LAST, p.part_no LIMIT 1 FOR UPDATE OF p SKIP LOCKED) RETURNING part_no";

	// A part of the open job held by this laptop.
	public static final String HELD = "SELECT count(*) FROM wealth_render_parts p JOIN wealth_render_jobs j ON j.id = p.job_id "
			+ "WHERE p.job_id = ?::uuid AND p.part_no = ? AND p.laptop_id = ?::uuid AND j.status = 'open'";

	public static final String BEAT = "UPDATE wealth_render_parts SET updated_at = now(), bytes = ? WHERE job_id = ?::uuid AND part_no = ? AND laptop_id = ?::uuid";

	public static final String SENT = "UPDATE wealth_render_parts SET state = 'sent', sha256 = ?, bytes = ?, updated_at = now() WHERE job_id = ?::uuid AND part_no = ? AND laptop_id = ?::uuid";

}
