package com.wealth.bss.query;

// SQL for how and where each planned video is made (migration 0181).
public final class VideoMakeQueryConstants {

	private VideoMakeQueryConstants() {
	}

	private static final String IST = "'YYYY-MM-DD\"T\"HH24:MI'";

	public static final String FIND_CHANNELS = "SELECT id::text AS ID, title AS TITLE, cartoon AS CARTOON, ai_video AS AI_VIDEO FROM wealth_video_channels WHERE user_id = ?::uuid ORDER BY created_at, title";

	public static final String SAVE_AI_VIDEO = "UPDATE wealth_video_channels SET ai_video = ? WHERE id = ?::uuid AND user_id = ?::uuid";

	// Planned videos of the user's channels that are not on YouTube yet, each with its newest job that is open or joined.
	private static final String VIDEOS = "SELECT i.id::text AS ID, i.channel_id::text AS CHANNEL_ID, i.title AS TITLE, i.format AS FORMAT, i.planned_on::text AS PLANNED_ON, "
			+ "coalesce(i.make_as, '') AS MAKE_AS, array_to_string(i.film_on, ',') AS FILM_ON, to_char(i.film_at AT TIME ZONE 'Asia/Kolkata', " + IST + ") AS FILM_AT, "
			+ "coalesce(i.film_at <= now(), false) AS FILM_DUE, i.join_in AS JOIN_IN, i.ai_mark AS AI_MARK, coalesce(u.state, '') AS UPLOAD_STATE, coalesce(j.id::text, '') AS JOB_ID, "
			+ "coalesce(j.status, '') AS JOB_STATUS, coalesce(j.parts, 0) AS PARTS, coalesce(j.sound_bytes, 0) AS SOUND_BYTES, coalesce(j.video_bytes, 0) AS VIDEO_BYTES, "
			+ "to_char(j.joined_at AT TIME ZONE 'Asia/Kolkata', " + IST + ") AS JOINED_AT, coalesce(j.join_note, '') AS JOIN_NOTE, "
			+ "coalesce(i.fps, 0) AS FPS, coalesce(i.length_s, 0) AS LENGTH_S, array_to_string(i.characters, ',') AS CHARACTERS, i.characters_set AS CHARACTERS_SET, "
			// The story is read only where a name can be looked for: a channel that has characters.
			+ "CASE WHEN EXISTS (SELECT 1 FROM wealth_character_channels cc WHERE cc.channel_id = i.channel_id) THEN i.angle ELSE '' END AS STORY "
			+ "FROM wealth_video_ideas i JOIN wealth_video_channels c ON c.id = i.channel_id LEFT JOIN wealth_video_uploads u ON u.idea_id = i.id AND u.state <> 'released' "
			+ "LEFT JOIN LATERAL (SELECT r.* FROM wealth_render_jobs r WHERE r.idea_id = i.id AND r.user_id = c.user_id AND r.status IN ('open', 'joined') ORDER BY r.created_at DESC LIMIT 1) j ON true "
			+ "WHERE c.user_id = ?::uuid AND i.status IN ('approved', 'built')";

	public static final String FIND_VIDEOS = VIDEOS + " ORDER BY i.planned_on NULLS LAST, i.title LIMIT 200";

	public static final String FIND_VIDEO = VIDEOS + " AND i.id = ?::uuid";

	// The time is India time as text, or null for "as soon as it is written".
	public static final String SAVE_CHOICES = "UPDATE wealth_video_ideas i SET make_as = nullif(?, ''), film_on = ?::uuid[], film_at = (?::timestamp AT TIME ZONE 'Asia/Kolkata'), join_in = ?, ai_mark = ? "
			+ "FROM wealth_video_channels c WHERE c.id = i.channel_id AND c.user_id = ?::uuid AND i.id = ?::uuid AND i.status IN ('approved', 'built')";

	// 0 = no rate of its own (migration 0182).
	public static final String SAVE_FPS = "UPDATE wealth_video_ideas i SET fps = nullif(?, 0) FROM wealth_video_channels c WHERE c.id = i.channel_id AND c.user_id = ?::uuid AND i.id = ?::uuid "
			+ "AND i.status IN ('approved', 'built')";

	// 0 = as long as the story needs (migration 0183).
	public static final String SAVE_LENGTH = "UPDATE wealth_video_ideas i SET length_s = nullif(?, 0) FROM wealth_video_channels c WHERE c.id = i.channel_id AND c.user_id = ?::uuid AND i.id = ?::uuid "
			+ "AND i.status IN ('approved', 'built')";

	// The owner's ticks, or none and "found by name".
	public static final String SAVE_CAST = "UPDATE wealth_video_ideas i SET characters = ?::uuid[], characters_set = ? FROM wealth_video_channels c WHERE c.id = i.channel_id AND c.user_id = ?::uuid "
			+ "AND i.id = ?::uuid AND i.status IN ('approved', 'built')";

	// Each character with each channel it is used on. BUILT: a 3D model exists (a version to check or approved, or the owner's own model). AI_REFS: reference images that guide an AI video.
	public static final String FIND_CAST = "SELECT c.id::text AS ID, c.name AS NAME, cc.channel_id::text AS CHANNEL_ID, "
			+ "(EXISTS (SELECT 1 FROM wealth_character_versions v WHERE v.character_id = c.id AND v.state IN ('check', 'approved')) "
			+ "OR EXISTS (SELECT 1 FROM wealth_character_models m WHERE m.character_id = c.id)) AS BUILT, "
			+ "(SELECT count(*) FROM wealth_character_files f WHERE f.character_id = c.id AND f.version = 0 AND f.for_ai)::int AS AI_REFS "
			+ "FROM wealth_characters c JOIN wealth_character_channels cc ON cc.character_id = c.id WHERE c.user_id = ?::uuid ORDER BY c.created_at, c.name";

	// How many parts of a job each laptop holds in each state.
	public static final String FIND_SHARES = "SELECT coalesce(l.name, '') AS LAPTOP, p.state AS STATE, count(*) AS PARTS FROM wealth_render_parts p LEFT JOIN wealth_render_laptops l ON l.id = p.laptop_id "
			+ "WHERE p.job_id = ?::uuid GROUP BY 1, 2 ORDER BY 1, 2";

	public static final String AI_MARK = "SELECT (i.ai_mark OR (c.ai_video AND (i.make_as = 'ai_video' OR NOT c.cartoon))) FROM wealth_video_ideas i JOIN wealth_video_channels c ON c.id = i.channel_id WHERE i.id = ?::uuid";
}
