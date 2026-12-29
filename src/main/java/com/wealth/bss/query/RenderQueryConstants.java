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

	public static final String FIND_OPEN_JOB = "SELECT id::text AS ID, title AS TITLE, parts AS PARTS, width AS WIDTH, blur AS BLUR FROM wealth_render_jobs WHERE user_id = ?::uuid AND status = 'open'";

	public static final String FIND_PARTS = "SELECT p.part_no AS PART_NO, p.laptop_id::text AS LAPTOP_ID, coalesce(l.name, '') AS LAPTOP, p.state AS STATE, p.bytes AS BYTES, p.sha256 AS SHA256 "
			+ "FROM wealth_render_parts p LEFT JOIN wealth_render_laptops l ON l.id = p.laptop_id WHERE p.job_id = ?::uuid ORDER BY p.part_no";

	public static final String INSERT_JOB = "INSERT INTO wealth_render_jobs (user_id, title, parts, width, blur) VALUES (?::uuid, ?, ?, ?, ?) RETURNING id::text";

	public static final String INSERT_PARTS = "INSERT INTO wealth_render_parts (job_id, part_no) SELECT ?::uuid, n FROM generate_series(1, ?) n";

	public static final String CLOSE_OPEN_JOBS = "UPDATE wealth_render_jobs SET status = ? WHERE user_id = ?::uuid AND status = 'open' RETURNING id::text";

	// One statement, so two laptops can never take the same part: the laptop's own unfinished part first, then a waiting one, then one left silent.
	public static final String CLAIM = "UPDATE wealth_render_parts SET laptop_id = ?::uuid, state = 'rendering', updated_at = now() WHERE (job_id, part_no) = ("
			+ "SELECT p.job_id, p.part_no FROM wealth_render_parts p JOIN wealth_render_jobs j ON j.id = p.job_id WHERE j.user_id = ?::uuid AND j.status = 'open' "
			+ "AND (p.state = 'waiting' OR (p.state = 'rendering' AND (p.laptop_id = ?::uuid OR p.updated_at < now() - interval '10 minutes'))) "
			+ "ORDER BY (p.laptop_id = ?::uuid) DESC NULLS LAST, p.part_no LIMIT 1 FOR UPDATE OF p SKIP LOCKED) RETURNING part_no";

	// A part of the open job held by this laptop.
	public static final String HELD = "SELECT count(*) FROM wealth_render_parts p JOIN wealth_render_jobs j ON j.id = p.job_id "
			+ "WHERE p.job_id = ?::uuid AND p.part_no = ? AND p.laptop_id = ?::uuid AND j.status = 'open'";

	public static final String BEAT = "UPDATE wealth_render_parts SET updated_at = now(), bytes = ? WHERE job_id = ?::uuid AND part_no = ? AND laptop_id = ?::uuid";

	public static final String SENT = "UPDATE wealth_render_parts SET state = 'sent', sha256 = ?, bytes = ?, updated_at = now() WHERE job_id = ?::uuid AND part_no = ? AND laptop_id = ?::uuid";

}
