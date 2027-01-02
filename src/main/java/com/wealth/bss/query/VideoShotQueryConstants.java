package com.wealth.bss.query;

// SQL for the shots of an AI video and its job, whose parts are the shots (migration 0185).
public final class VideoShotQueryConstants {

	private VideoShotQueryConstants() {
	}

	// A planned video of this user that is still to be made, with what the shot writer and the shot makers need.
	public static final String FIND_IDEA = "SELECT i.id::text AS ID, i.channel_id::text AS CHANNEL_ID, i.title AS TITLE, coalesce(i.angle, '') AS STORY, i.format AS FORMAT, coalesce(i.make_as, '') AS MAKE_AS, "
			+ "coalesce(i.fps, 0) AS FPS, coalesce(i.length_s, 0) AS LENGTH_S, i.voice AS VOICE, array_to_string(i.characters, ',') AS CHARACTERS, i.characters_set AS CHARACTERS_SET, "
			+ "coalesce(c.languages ->> 0, 'en') AS LANGUAGE, coalesce(c.languages::text, '[]') AS LANGUAGES, coalesce(c.topic, '') AS TOPIC, c.title AS CHANNEL "
			+ "FROM wealth_video_ideas i JOIN wealth_video_channels c ON c.id = i.channel_id WHERE c.user_id = ?::uuid AND i.id = ?::uuid AND i.status IN ('approved', 'built')";

	public static final String FIND_SHOTS = "SELECT n AS N, seconds AS SECONDS, array_to_string(who, ',') AS WHO, form AS FORM, action AS ACTION, say AS SAY, quality AS QUALITY FROM wealth_video_shots WHERE idea_id = ?::uuid ORDER BY n";

	// The shots as JSON rows: each is written or changed, and DROP_SHOTS_AFTER then removes the ones past the last.
	public static final String SAVE_SHOTS = "INSERT INTO wealth_video_shots (idea_id, n, seconds, who, form, action, say, quality) "
			+ "SELECT ?::uuid, r.n, r.seconds, coalesce(r.who, '{}')::uuid[], r.form, r.action, r.say, r.quality FROM jsonb_to_recordset(?::jsonb) AS r(n smallint, seconds smallint, who text[], form smallint, action text, say text, quality text) "
			+ "ON CONFLICT (idea_id, n) DO UPDATE SET seconds = EXCLUDED.seconds, who = EXCLUDED.who, form = EXCLUDED.form, action = EXCLUDED.action, say = EXCLUDED.say, quality = EXCLUDED.quality, updated_at = now()";

	public static final String DROP_SHOTS_AFTER = "DELETE FROM wealth_video_shots WHERE idea_id = ?::uuid AND n > ?";

	public static final String SAVE_VOICE = "UPDATE wealth_video_ideas i SET voice = ? FROM wealth_video_channels c WHERE c.id = i.channel_id AND c.user_id = ?::uuid AND i.id = ?::uuid AND i.status IN ('approved', 'built')";

	// An AI job is made only while the user has no open job: one video is made at a time.
	public static final String INSERT_JOB = "INSERT INTO wealth_render_jobs (user_id, title, parts, width, blur, idea_id, fps, kind) SELECT ?::uuid, ?, ?, 1920, 1, ?::uuid, ?, 'ai' "
			+ "WHERE NOT EXISTS (SELECT 1 FROM wealth_render_jobs o WHERE o.user_id = ?::uuid AND o.status = 'open') RETURNING id::text";

	// The newest open or joined AI job of a planned video.
	public static final String FIND_JOB = "SELECT j.id::text AS ID, j.status AS STATUS, j.parts AS PARTS, j.fps AS FPS, j.video_bytes AS VIDEO_BYTES, j.join_note AS JOIN_NOTE FROM wealth_render_jobs j "
			+ "WHERE j.user_id = ?::uuid AND j.idea_id = ?::uuid AND j.kind = 'ai' AND j.status IN ('open', 'joined') ORDER BY j.created_at DESC LIMIT 1";

	public static final String FIND_PARTS = "SELECT p.part_no AS PART_NO, coalesce(l.name, '') AS LAPTOP, p.state AS STATE, p.bytes AS BYTES, p.tries AS TRIES, p.note AS NOTE "
			+ "FROM wealth_render_parts p LEFT JOIN wealth_render_laptops l ON l.id = p.laptop_id WHERE p.job_id = ?::uuid ORDER BY p.part_no";

	public static final String CLOSE_JOB = "UPDATE wealth_render_jobs SET status = 'cancelled' WHERE id = ?::uuid AND user_id = ?::uuid AND kind = 'ai' AND status IN ('open', 'joined')";

	// A joined AI video is opened again to remake a shot or to join again; refused while the user has another open job.
	public static final String REOPEN_JOB = "UPDATE wealth_render_jobs j SET status = 'open', video_bytes = 0, sound_bytes = 0, joined_at = NULL, join_note = '' WHERE j.id = ?::uuid AND j.user_id = ?::uuid AND j.kind = 'ai' "
			+ "AND j.status = 'joined' AND NOT EXISTS (SELECT 1 FROM wealth_render_jobs o WHERE o.user_id = j.user_id AND o.status = 'open')";

	// One statement, so two laptops never take the same shot: the laptop's own unfinished shot first, then a waiting one, then one left silent.
	// A shot that failed three times waits for the owner. The planned video's start time and ticked laptops count as for a cartoon.
	public static final String CLAIM = "UPDATE wealth_render_parts SET laptop_id = ?::uuid, state = 'rendering', note = '', updated_at = now() WHERE (job_id, part_no) = ("
			+ "SELECT p.job_id, p.part_no FROM wealth_render_parts p JOIN wealth_render_jobs j ON j.id = p.job_id LEFT JOIN wealth_video_ideas i ON i.id = j.idea_id "
			+ "WHERE j.user_id = ?::uuid AND j.status = 'open' AND j.kind = 'ai' "
			+ "AND ((p.state = 'waiting' AND p.tries < 3) OR (p.state = 'rendering' AND (p.laptop_id = ?::uuid OR p.updated_at < now() - interval '10 minutes'))) "
			+ "AND (i.id IS NULL OR ((i.film_at IS NULL OR i.film_at <= now()) AND (cardinality(i.film_on) = 0 OR ?::uuid = ANY(i.film_on)))) "
			+ "ORDER BY (p.laptop_id = ?::uuid) DESC NULLS LAST, p.part_no LIMIT 1 FOR UPDATE OF p SKIP LOCKED) RETURNING job_id::text AS JOB_ID, part_no AS PART_NO";

	// What the laptop says while it makes the shot; it also counts as a sign of life.
	public static final String PROGRESS = "UPDATE wealth_render_parts SET note = ?, updated_at = now() WHERE job_id = ?::uuid AND part_no = ? AND laptop_id = ?::uuid AND state = 'rendering'";

	public static final String FAIL = "UPDATE wealth_render_parts SET state = 'waiting', laptop_id = NULL, bytes = 0, tries = tries + 1, note = ?, updated_at = now() "
			+ "WHERE job_id = ?::uuid AND part_no = ? AND laptop_id = ?::uuid AND state = 'rendering'";

	// The owner sends the failed shots out again.
	public static final String RETRY = "UPDATE wealth_render_parts SET tries = 0, note = '', updated_at = now() WHERE job_id = ?::uuid AND state = 'waiting' AND tries >= 3";

	// One shot is made again, whatever its state.
	public static final String REMAKE = "UPDATE wealth_render_parts SET state = 'waiting', laptop_id = NULL, bytes = 0, sha256 = '', tries = 0, note = '', updated_at = now() WHERE job_id = ?::uuid AND part_no = ?";

	public static final String JOB_KIND = "SELECT kind FROM wealth_render_jobs WHERE id = ?::uuid";

	public static final String JOB_IDEA = "SELECT coalesce(idea_id::text, '') FROM wealth_render_jobs WHERE id = ?::uuid";

	// For the Videos waiting list: shots written, the AI job's failed shots, and what the app's own upload last said.
	public static final String BRIEF = "SELECT i.id::text AS ID, (SELECT count(*) FROM wealth_video_shots s WHERE s.idea_id = i.id) AS SHOTS, "
			+ "(SELECT coalesce(sum(s.seconds), 0) FROM wealth_video_shots s WHERE s.idea_id = i.id) AS SECONDS, i.voice AS VOICE, coalesce(j.kind, '') AS KIND, "
			+ "coalesce((SELECT count(*) FROM wealth_render_parts p WHERE p.job_id = j.id AND p.state = 'waiting' AND p.tries >= 3), 0) AS FAILED, coalesce(u.note, '') AS UPLOAD_NOTE, "
			+ "coalesce(u.key_name, '') AS UPLOAD_BY, coalesce(u.youtube_video_id, '') AS YOUTUBE_ID "
			+ "FROM wealth_video_ideas i JOIN wealth_video_channels c ON c.id = i.channel_id LEFT JOIN wealth_video_uploads u ON u.idea_id = i.id AND u.state <> 'released' "
			+ "LEFT JOIN LATERAL (SELECT r.* FROM wealth_render_jobs r WHERE r.idea_id = i.id AND r.user_id = c.user_id AND r.status IN ('open', 'joined') ORDER BY r.created_at DESC LIMIT 1) j ON true "
			+ "WHERE c.user_id = ?::uuid AND i.status IN ('approved', 'built')";

	// What the voice of a job's video says, shot by shot.
	public static final String FIND_LINES = "SELECT s.n AS N, s.seconds AS SECONDS, s.say AS SAY, i.voice AS VOICE, coalesce(c.languages ->> 0, 'en') AS LANGUAGE FROM wealth_render_jobs j "
			+ "JOIN wealth_video_ideas i ON i.id = j.idea_id JOIN wealth_video_channels c ON c.id = i.channel_id JOIN wealth_video_shots s ON s.idea_id = i.id WHERE j.id = ?::uuid AND s.n <= j.parts ORDER BY s.n";

	// "Make by itself" (migration 0187).
	public static final String FIND_AUTO = "SELECT i.auto AS AUTO, i.auto_note AS NOTE FROM wealth_video_ideas i JOIN wealth_video_channels c ON c.id = i.channel_id WHERE c.user_id = ?::uuid AND i.id = ?::uuid";

	public static final String SAVE_AUTO = "UPDATE wealth_video_ideas i SET auto = ?, auto_note = '', auto_fails = 0, auto_at = NULL FROM wealth_video_channels c "
			+ "WHERE c.id = i.channel_id AND c.user_id = ?::uuid AND i.id = ?::uuid AND i.status IN ('approved', 'built')";

	public static final String FIND_AUTO_DUE = "SELECT c.user_id::text AS USER_ID, i.id::text AS ID, i.auto_fails AS FAILS FROM wealth_video_ideas i JOIN wealth_video_channels c ON c.id = i.channel_id "
			+ "WHERE i.auto AND i.status IN ('approved', 'built') AND (i.auto_at IS NULL OR i.auto_at < now() - interval '5 minutes') ORDER BY i.auto_at NULLS FIRST LIMIT 5";

	public static final String AUTO_STEP = "UPDATE wealth_video_ideas SET auto_at = now(), auto_note = ?, auto_fails = CASE WHEN ? THEN 0 ELSE auto_fails + 1 END, auto = auto AND NOT ? WHERE id = ?::uuid";

	public static final String SAVE_UPLOAD_NOTE = "UPDATE wealth_video_uploads SET note = ? WHERE idea_id = ?::uuid AND state <> 'released'";

	// The live upload of a planned video: its state and who holds it (empty key = the app itself).
	public static final String FIND_UPLOAD = "SELECT u.state AS STATE, coalesce(u.key_id::text, '') AS KEY_ID, coalesce(u.youtube_video_id, '') AS YOUTUBE_ID, u.note AS NOTE FROM wealth_video_uploads u "
			+ "WHERE u.idea_id = ?::uuid AND u.state <> 'released'";

}
