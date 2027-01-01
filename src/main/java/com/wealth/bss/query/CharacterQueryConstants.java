package com.wealth.bss.query;

// SQL for the characters, their versions and files (migration 0167).
public final class CharacterQueryConstants {

	private CharacterQueryConstants() {
	}

	private static final String MINE = "character_id IN (SELECT id FROM wealth_characters WHERE user_id = ?::uuid)";

	public static final String FIND_JOBS = "SELECT id::text AS ID, can_render AS CAN_RENDER, can_design AS CAN_DESIGN FROM wealth_render_laptops WHERE user_id = ?::uuid";

	public static final String SET_JOBS = "UPDATE wealth_render_laptops SET can_render = ?, can_design = ? WHERE id = ?::uuid AND user_id = ?::uuid AND revoked_at IS NULL";

	public static final String FIND_CHARACTERS = "SELECT c.id::text AS ID, c.name AS NAME, c.details AS DETAILS FROM wealth_characters c WHERE c.user_id = ?::uuid ORDER BY c.created_at DESC";

	public static final String FIND_VERSIONS = "SELECT v.character_id::text AS CHARACTER_ID, v.version AS VERSION, v.state AS STATE, v.changes AS CHANGES, v.note AS NOTE, v.progress AS PROGRESS, "
			+ "coalesce(l.name, '') AS LAPTOP, to_char(v.updated_at AT TIME ZONE 'Asia/Kolkata', 'YYYY-MM-DD\"T\"HH24:MI') AS AT "
			+ "FROM wealth_character_versions v JOIN wealth_characters c ON c.id = v.character_id LEFT JOIN wealth_render_laptops l ON l.id = v.laptop_id "
			+ "WHERE c.user_id = ?::uuid ORDER BY v.character_id, v.version";

	public static final String FIND_FILES = "SELECT f.character_id::text AS CHARACTER_ID, f.version AS VERSION, f.kind AS KIND, f.mime AS MIME, octet_length(f.bytes) AS SIZE "
			+ "FROM wealth_character_files f JOIN wealth_characters c ON c.id = f.character_id WHERE c.user_id = ?::uuid ORDER BY f.kind";

	// Channel links (migration 0168).
	public static final String FIND_CHANNELS = "SELECT cc.character_id::text AS CHARACTER_ID, cc.channel_id::text AS CHANNEL_ID FROM wealth_character_channels cc "
			+ "JOIN wealth_characters c ON c.id = cc.character_id WHERE c.user_id = ?::uuid";

	public static final String ADD_CHANNEL = "INSERT INTO wealth_character_channels (character_id, channel_id) SELECT c.id, ch.id FROM wealth_characters c, wealth_video_channels ch "
			+ "WHERE c.id = ?::uuid AND c.user_id = ?::uuid AND ch.id = ?::uuid AND ch.user_id = ?::uuid ON CONFLICT DO NOTHING";

	public static final String REMOVE_CHANNEL = "DELETE FROM wealth_character_channels WHERE character_id = ?::uuid AND channel_id = ?::uuid AND " + MINE;

	public static final String INSERT_CHARACTER = "INSERT INTO wealth_characters (user_id, name, details, laptop_id) VALUES (?::uuid, ?, ?, ?::uuid) RETURNING id::text";

	public static final String UPDATE_DETAILS = "UPDATE wealth_characters SET details = ? WHERE id = ?::uuid AND user_id = ?::uuid";

	public static final String UPDATE_CHARACTER = "UPDATE wealth_characters SET name = ?, details = ? WHERE id = ?::uuid AND user_id = ?::uuid";

	// Only an image the owner gave, never a file a laptop sent back.
	public static final String DELETE_REFERENCE = "DELETE FROM wealth_character_files WHERE character_id = ?::uuid AND version = 0 AND kind = ? AND " + MINE;

	// Reference images left out of AI video (migration 0182), each as character id and kind.
	public static final String FIND_AI_OFF = "SELECT f.character_id::text || ':' || f.kind FROM wealth_character_files f JOIN wealth_characters c ON c.id = f.character_id "
			+ "WHERE c.user_id = ?::uuid AND f.version = 0 AND NOT f.for_ai";

	public static final String SAVE_FOR_AI = "UPDATE wealth_character_files SET for_ai = ? WHERE character_id = ?::uuid AND version = 0 AND kind = ? AND " + MINE;

	public static final String INSERT_VERSION = "INSERT INTO wealth_character_versions (character_id, version, state, changes) VALUES (?::uuid, ?, ?, ?) ON CONFLICT DO NOTHING";

	public static final String MOVE_VERSION = "UPDATE wealth_character_versions SET state = ?, updated_at = now() WHERE character_id = ?::uuid AND version = ? AND state = ? AND " + MINE;

	public static final String TAKE_BACK = "UPDATE wealth_character_versions SET state = 'pending', laptop_id = NULL, progress = '', updated_at = now() "
			+ "WHERE character_id = ?::uuid AND state = 'designing' AND " + MINE;

	// A cut or removed laptop hands its unfinished designs back.
	public static final String RELEASE = "UPDATE wealth_character_versions SET state = 'pending', laptop_id = NULL, progress = '', updated_at = now() "
			+ "WHERE laptop_id = ?::uuid AND state = 'designing' AND " + MINE;

	public static final String DELETE_CHARACTER = "DELETE FROM wealth_characters WHERE id = ?::uuid AND user_id = ?::uuid";

	// One statement, so two laptops never take the same design: the laptop's own unfinished one first, then the oldest waiting one meant for it.
	public static final String CLAIM = "UPDATE wealth_character_versions SET state = 'designing', laptop_id = ?::uuid, updated_at = now() WHERE (character_id, version) = ("
			+ "SELECT v.character_id, v.version FROM wealth_character_versions v JOIN wealth_characters c ON c.id = v.character_id WHERE c.user_id = ?::uuid "
			+ "AND ((v.state = 'designing' AND v.laptop_id = ?::uuid) OR (v.state = 'pending' AND (c.laptop_id IS NULL OR c.laptop_id = ?::uuid))) "
			+ "ORDER BY (v.state = 'designing') DESC, v.updated_at LIMIT 1 FOR UPDATE OF v SKIP LOCKED) RETURNING character_id::text || ':' || version";

	public static final String HOLDS = "SELECT count(*) FROM wealth_character_versions WHERE character_id = ?::uuid AND version = ? AND laptop_id = ?::uuid AND state = 'designing'";

	public static final String PROGRESS = "UPDATE wealth_character_versions SET progress = ?, updated_at = now() WHERE character_id = ?::uuid AND version = ? AND laptop_id = ?::uuid AND state = 'designing'";

	public static final String FINISH = "UPDATE wealth_character_versions SET state = 'check', note = ?, progress = '', updated_at = now() "
			+ "WHERE character_id = ?::uuid AND version = ? AND laptop_id = ?::uuid AND state = 'designing'";

	public static final String SAVE_FILE = "INSERT INTO wealth_character_files (character_id, version, kind, mime, bytes) VALUES (?::uuid, ?, ?, ?, ?) "
			+ "ON CONFLICT (character_id, version, kind) DO UPDATE SET mime = excluded.mime, bytes = excluded.bytes, updated_at = now()";

	// Appends only when the file is exactly as long as the piece's place says.
	public static final String APPEND_FILE = "UPDATE wealth_character_files SET bytes = bytes || ?, updated_at = now() WHERE character_id = ?::uuid AND version = ? AND kind = ? AND octet_length(bytes) = ?";

	public static final String FILE_SIZE = "SELECT coalesce((SELECT octet_length(bytes) FROM wealth_character_files WHERE character_id = ?::uuid AND version = ? AND kind = ?), 0)";

	public static final String READ_FILE = "SELECT f.mime AS MIME, octet_length(f.bytes) AS SIZE, substring(f.bytes FROM ?::int FOR ?::int) AS PIECE FROM wealth_character_files f "
			+ "JOIN wealth_characters c ON c.id = f.character_id WHERE f.character_id = ?::uuid AND f.version = ? AND f.kind = ? AND c.user_id = ?::uuid";

	// Movement files of the owner (migration 0176); only whole ones are listed or read.
	public static final String FIND_MOTIONS = "SELECT id::text AS ID, name AS NAME, size AS SIZE FROM wealth_motion_files WHERE user_id = ?::uuid AND octet_length(bytes) = size ORDER BY lower(name)";

	public static final String SAVE_MOTION = "INSERT INTO wealth_motion_files (user_id, name, size, bytes) VALUES (?::uuid, ?, ?, ?) "
			+ "ON CONFLICT (user_id, lower(name)) DO UPDATE SET name = excluded.name, size = excluded.size, bytes = excluded.bytes, updated_at = now()";

	public static final String APPEND_MOTION = "UPDATE wealth_motion_files SET bytes = bytes || ?, updated_at = now() WHERE user_id = ?::uuid AND lower(name) = lower(?) AND size = ? AND octet_length(bytes) = ?";

	public static final String DELETE_MOTION = "DELETE FROM wealth_motion_files WHERE id = ?::uuid AND user_id = ?::uuid";

	public static final String READ_MOTION = "SELECT size AS SIZE, substring(bytes FROM ?::int FOR ?::int) AS PIECE FROM wealth_motion_files WHERE id = ?::uuid AND user_id = ?::uuid AND octet_length(bytes) = size";

	// Owner's 3D models (migration 0177), kept in parts; a model counts only when every part arrived.
	public static final String FIND_MODELS = "SELECT m.character_id::text AS CHARACTER_ID, m.form AS FORM, m.name AS NAME, m.size AS SIZE, m.made_with AS MADE_WITH, m.credit AS CREDIT, "
			+ "to_char(m.updated_at AT TIME ZONE 'Asia/Kolkata', 'YYYY-MM-DD\"T\"HH24:MI') AS AT FROM wealth_character_models m JOIN wealth_characters c ON c.id = m.character_id "
			+ "WHERE c.user_id = ?::uuid AND m.part = 0 AND m.size = (SELECT sum(octet_length(p.bytes)) FROM wealth_character_models p WHERE p.character_id = m.character_id AND p.form = m.form) ORDER BY m.form";

	public static final String DELETE_MODEL = "DELETE FROM wealth_character_models WHERE character_id = ?::uuid AND form = ?";

	public static final String START_MODEL = "INSERT INTO wealth_character_models (character_id, form, part, name, size, made_with, credit, bytes) VALUES (?::uuid, ?, 0, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING";

	// Only the next part in order is taken.
	public static final String ADD_MODEL_PART = "INSERT INTO wealth_character_models (character_id, form, part, bytes) SELECT ?::uuid, ?, ?, ? "
			+ "WHERE (SELECT sum(octet_length(bytes)) FROM wealth_character_models WHERE character_id = ?::uuid AND form = ?) = ? "
			+ "AND EXISTS (SELECT 1 FROM wealth_character_models WHERE character_id = ?::uuid AND form = ? AND part = 0 AND size = ?) ON CONFLICT DO NOTHING";

	public static final String SET_MODEL_MADE = "UPDATE wealth_character_models SET made_with = ?, credit = ? WHERE character_id = ?::uuid AND form = ? AND part = 0";

	public static final String MODEL_PART = "SELECT bytes FROM wealth_character_models WHERE character_id = ?::uuid AND form = ? AND part = ?";

	// An AI video trial of a character (migration 0184): one row a character, up to three clips. CLIPS lists the clips that arrived, as "1,2,3".
	public static final String FIND_TRIALS = "SELECT t.character_id::text AS CHARACTER_ID, t.state AS STATE, t.progress AS PROGRESS, t.note AS NOTE, t.result::text AS RESULT, coalesce(l.name, '') AS LAPTOP, "
			+ "to_char(t.updated_at AT TIME ZONE 'Asia/Kolkata', 'YYYY-MM-DD\"T\"HH24:MI') AS AT, "
			+ "coalesce((SELECT string_agg(k.n::text, ',' ORDER BY k.n) FROM wealth_character_trial_clips k WHERE k.character_id = t.character_id), '') AS CLIPS "
			+ "FROM wealth_character_trials t JOIN wealth_characters c ON c.id = t.character_id LEFT JOIN wealth_render_laptops l ON l.id = t.laptop_id WHERE c.user_id = ?::uuid";

	// A new trial replaces the one before, unless a laptop is making it.
	public static final String START_TRIAL = "INSERT INTO wealth_character_trials (character_id) SELECT c.id FROM wealth_characters c WHERE c.id = ?::uuid AND c.user_id = ?::uuid "
			+ "ON CONFLICT (character_id) DO UPDATE SET state = 'waiting', progress = '', note = '', result = '{}', laptop_id = NULL, updated_at = now() WHERE wealth_character_trials.state <> 'making'";

	public static final String DROP_TRIAL_CLIPS = "DELETE FROM wealth_character_trial_clips k USING wealth_character_trials t, wealth_characters c WHERE t.character_id = k.character_id AND c.id = k.character_id "
			+ "AND k.character_id = ?::uuid AND c.user_id = ?::uuid AND t.state <> 'making'";

	public static final String DROP_TRIAL = "DELETE FROM wealth_character_trials t USING wealth_characters c WHERE c.id = t.character_id AND t.character_id = ?::uuid AND c.user_id = ?::uuid";

	// One statement, so two laptops never take the same trial: the laptop's own unfinished one first, then the oldest waiting one.
	public static final String CLAIM_TRIAL = "UPDATE wealth_character_trials SET state = 'making', laptop_id = ?::uuid, updated_at = now() WHERE character_id = ("
			+ "SELECT t.character_id FROM wealth_character_trials t JOIN wealth_characters c ON c.id = t.character_id WHERE c.user_id = ?::uuid "
			+ "AND ((t.state = 'making' AND t.laptop_id = ?::uuid) OR t.state = 'waiting') ORDER BY (t.state = 'making') DESC, t.updated_at LIMIT 1 FOR UPDATE OF t SKIP LOCKED) RETURNING character_id::text";

	public static final String HOLDS_TRIAL = "SELECT count(*) FROM wealth_character_trials WHERE character_id = ?::uuid AND laptop_id = ?::uuid AND state = 'making'";

	public static final String TRIAL_PROGRESS = "UPDATE wealth_character_trials SET progress = ?, updated_at = now() WHERE character_id = ?::uuid AND laptop_id = ?::uuid AND state = 'making'";

	public static final String FINISH_TRIAL = "UPDATE wealth_character_trials SET state = ?, note = ?, result = ?::jsonb, progress = '', updated_at = now() "
			+ "WHERE character_id = ?::uuid AND laptop_id = ?::uuid AND state = 'making'";

	// A trial made by an outside service and not by a laptop: making with no laptop on it.
	public static final String CLAIM_SERVICE_TRIAL = "UPDATE wealth_character_trials t SET state = 'making', laptop_id = NULL, progress = ?, updated_at = now() FROM wealth_characters c "
			+ "WHERE c.id = t.character_id AND t.character_id = ?::uuid AND c.user_id = ?::uuid AND t.state = 'waiting'";

	public static final String SERVICE_TRIAL_PROGRESS = "UPDATE wealth_character_trials SET progress = ?, updated_at = now() WHERE character_id = ?::uuid AND laptop_id IS NULL AND state = 'making'";

	public static final String FINISH_SERVICE_TRIAL = "UPDATE wealth_character_trials SET state = ?, note = ?, result = ?::jsonb, progress = '', updated_at = now() "
			+ "WHERE character_id = ?::uuid AND laptop_id IS NULL AND state = 'making'";

	public static final String SAVE_TRIAL_CLIP = "INSERT INTO wealth_character_trial_clips (character_id, n, bytes) VALUES (?::uuid, ?, ?) "
			+ "ON CONFLICT (character_id, n) DO UPDATE SET bytes = excluded.bytes, updated_at = now()";

	// Appends only when the clip is exactly as long as the piece's place says.
	public static final String APPEND_TRIAL_CLIP = "UPDATE wealth_character_trial_clips SET bytes = bytes || ?, updated_at = now() WHERE character_id = ?::uuid AND n = ? AND octet_length(bytes) = ?";

	public static final String TRIAL_CLIP_SIZE = "SELECT coalesce((SELECT octet_length(bytes) FROM wealth_character_trial_clips WHERE character_id = ?::uuid AND n = ?), 0)";

	public static final String READ_TRIAL_CLIP = "SELECT 'video/mp4' AS MIME, octet_length(k.bytes) AS SIZE, substring(k.bytes FROM ?::int FOR ?::int) AS PIECE FROM wealth_character_trial_clips k "
			+ "JOIN wealth_characters c ON c.id = k.character_id WHERE k.character_id = ?::uuid AND k.n = ? AND c.user_id = ?::uuid";

}
