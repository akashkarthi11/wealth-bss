package com.wealth.bss.serviceimplement;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Savepoint;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.wealth.bss.config.DatabaseCopyJobSettings;
import com.wealth.bss.config.DatabaseFailover;
import com.wealth.bss.config.PostgresEndpoint;
import com.wealth.bss.serviceinterface.IfDatabaseCopyService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.admin.DatabaseCopyJobSettingsDto;

// Copy of the main database into the standby in one standby transaction: every table the first time and once a day, otherwise only the changed tables and those below them by foreign key, and of a big stamped table only its new rows; the standby's triggers are off meanwhile, so the copy stays exact.
// Values travel as text and are cast back to the column type. Keys between tables that depend on each other are dropped and re-added. The standby's shape
// follows the main's: a table the main has and the standby does not is created, and an existing table's columns are added, dropped or re-typed to match;
// a table that still cannot be reconciled (e.g. a type with no safe ALTER) is skipped and logged, same as before.
@Service
public class DatabaseCopyServiceImple implements IfDatabaseCopyService {

	private static final KarthiLogger LOGGER = new KarthiLogger(DatabaseCopyServiceImple.class);
	private static final int BATCH = 500;
	private static final int CONNECT_SECONDS = 30;
	private static final String COLUMNS = "SELECT c.relname, a.attname, format_type(a.atttypid, a.atttypmod) FROM pg_attribute a JOIN pg_class c ON c.oid = a.attrelid "
			+ "JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'public' AND c.relkind = 'r' AND a.attnum > 0 AND NOT a.attisdropped ORDER BY c.relname, a.attnum";
	private static final String FOREIGN_KEYS = "SELECT conname, conrelid::regclass::text, confrelid::regclass::text, pg_get_constraintdef(oid) FROM pg_constraint "
			+ "WHERE contype = 'f' AND connamespace = 'public'::regnamespace";
	private static final String PRIMARY_KEY = "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE contype = 'p' AND conrelid = to_regclass(?)";
	private static final String COLUMN_DETAILS = "SELECT column_name, is_nullable, column_default FROM information_schema.columns WHERE table_schema = 'public' AND table_name = ?";
	private static final String SEQUENCES = "SELECT sequencename, last_value FROM pg_sequences WHERE schemaname = 'public' AND last_value IS NOT NULL";

	// What the AI agent writes on the standby (it cannot reach the main): table, created column, updated column; parents before children. Pulled back into the main before every copy.
	// An optional fourth entry names the rows that are the agent's: the rest of that table is the BSS's own, and a pull must never put the standby's older copy over it.
	static final List<String[]> AGENT_TABLES = List.of(
			new String[] { "wealth_stock_advisor_runs", "created_at", "updated_at" },
			new String[] { "wealth_stock_advisor_run_jobs", "created_at", "updated_at" },
			new String[] { "wealth_stock_advisor_messages", "created_at", "updt_dt" },
			new String[] { "wealth_stock_advisor_agent_outputs", "created_at", "updt_dt" },
			new String[] { "wealth_stock_advisor_bull_bear_cases", "created_at", "updated_at" },
			new String[] { "wealth_stock_advisor_predictions", "created_at", "updt_dt" },
			new String[] { "wealth_stock_advisor_reports", "created_at", "updt_dt" },
			new String[] { "wealth_stock_advisor_research_sources", "created_at", "updt_dt", "\"run_id\" IS NOT NULL OR \"source_type\" = 'web_news'" });
	// Set by the main's own audit trigger on every write: a difference in these alone never makes a pulled row worth writing again.
	private static final Set<String> AUDIT_COLUMNS = Set.of("updated_at", "updt_dt", "updt_by", "crtd_by", "crtd_dt");
	// Logs, usage counters and the Order Blocks candles (market data that can be fetched again): the AI agent never reads them and nothing points at them, so the standby neither receives nor keeps them.
	static final Set<String> NEVER_COPIED = Set.of("wealth_audit_log", "wealth_api_audit", "wealth_api_usage", "wealth_api_usage_batch", "wealth_order_block_candles");
	private static final String TABLE_STATS ="SELECT relname, n_tup_ins || '/' || n_tup_upd || '/' || n_tup_del || '/' || n_live_tup FROM pg_stat_user_tables WHERE schemaname = 'public'";
	private static final String AUDIT_STAMPED = "SELECT tgrelid::regclass::text FROM pg_trigger WHERE tgname = 'wealth_audit_cols' AND NOT tgisinternal AND tgenabled <> 'D'";
	// A table this big that the audit trigger stamps sends only the rows stamped since the last copy, re-reading the last minutes for a write that was still open then.
	static final int NEW_ROWS_MIN_TABLE = 5000;
	private static final int NEW_ROWS_OVERLAP_MINUTES = 15;
	private static final long FULL_COPY_MILLIS = 24L * 60 * 60 * 1000;
	private static final String FROM_THE_START = "1970-01-01 00:00:00+00";
	private static final long FAILURE_COOLDOWN_MILLIS = 10L * 60 * 1000;
	private static final int FULL_PULL_MINUTES = 1440;
	private static final int QUICK_PULL_MINUTES = 15;

	private final PostgresEndpoint postgres;
	private final DatabaseFailover failover;
	private final DatabaseCopyJobSettings jobSettings;
	private final String serviceKey;
	private final AtomicBoolean running = new AtomicBoolean(false);
	private final Map<String, Map<String, String>> lastStats = new ConcurrentHashMap<>();
	private final Map<String, Long> lastFull = new ConcurrentHashMap<>();
	private final Map<String, Long> lastFailure = new ConcurrentHashMap<>();
	// Per standby: the main's clock at the last good copy, whether the copy in hand sends new rows only, and whether that way failed (then it waits for the next full copy).
	private final Map<String, String> lastCopyAt = new ConcurrentHashMap<>();
	private final Set<String> newRowsInUse = ConcurrentHashMap.newKeySet();
	private final Set<String> newRowsOff = ConcurrentHashMap.newKeySet();

	public DatabaseCopyServiceImple(PostgresEndpoint postgres, DatabaseFailover failover, DatabaseCopyJobSettings jobSettings, @Value("${WEALTH_SERVICE_KEY:}") String serviceKey) {
		this.postgres = postgres;
		this.failover = failover;
		this.jobSettings = jobSettings;
		this.serviceKey = serviceKey == null ? "" : serviceKey;
	}

	@Override
	public boolean failedRecently() {
		long now = System.currentTimeMillis();
		return lastFailure.values().stream().anyMatch(at -> now - at < FAILURE_COOLDOWN_MILLIS);
	}

	// The BFF reads this once a tick (no admin token, the shared service key only) to learn the cron saved on the Environment screen.
	@Override
	public DatabaseCopyJobSettingsDto pickCron(String presentedKey) {
		requireServiceKey(presentedKey);
		DatabaseCopyJobSettingsDto dto = new DatabaseCopyJobSettingsDto();
		dto.setEnabled(jobSettings.current().enabled());
		dto.setCron(jobSettings.current().cron());
		dto.setCustomised(jobSettings.isCustomised());
		return dto;
	}

	@Override
	public int run(String presentedKey) {
		requireServiceKey(presentedKey);
		if ((!failover.isConfigured() && !failover.isSecondConfigured()) || !failover.isAnyStandbyActive() || failover.isOnFallback() || !running.compareAndSet(false, true)) {
			return 0;
		}
		try {
			int first = failover.isConfigured() && failover.isStandbyActive() && jobSettings.copiesToFirst() ? copyInto(false) : 0;
			int second = failover.isSecondConfigured() && failover.isSecondActive() && jobSettings.copiesToSecond() ? copyInto(true) : 0;
			return Math.max(first, second);
		} finally {
			running.set(false);
		}
	}

	// One standby's copy, on its own source connection: a standby that does not answer leaves the other one's copy untouched. The AI agent may write to either standby, so its rows are pulled back first.
	private int copyInto(boolean second) {
		String name = second ? "second standby" : "standby";
		long started = System.currentTimeMillis();
		try (Connection source = postgres.dataSource().getConnection(); Connection standby = second ? openSecondStandby() : openStandby()) {
			long pulled = pullAgentWrites(source, standby, FULL_PULL_MINUTES);
			Result result = copy(source, standby, name);
			if (pulled > 0) {
				LOGGER.info("Database copy: " + pulled + " AI agent rows pulled back into the main first");
			}
			LOGGER.info("Database copy into the " + name + ": " + result.tables + " tables, " + result.rows + " rows in " + (System.currentTimeMillis() - started) / 1000 + " s"
					+ (result.unchanged > 0 ? " (" + result.unchanged + " unchanged tables left as they were)" : "")
					+ (result.newRowsOnly.isEmpty() ? "" : "; new rows only: " + String.join(", ", result.newRowsOnly))
					+ (result.reloaded.isEmpty() ? "" : "; copied whole after a row count mismatch: " + String.join(", ", result.reloaded))
					+ (result.created.isEmpty() ? "" : "; created: " + String.join(", ", result.created))
					+ (result.columnsAdded.isEmpty() ? "" : "; columns added: " + result.columnsAdded)
					+ (result.columnsDropped.isEmpty() ? "" : "; columns dropped: " + result.columnsDropped)
					+ (result.skipped.isEmpty() ? "" : "; skipped (columns differ or missing in the standby): " + String.join(", ", result.skipped)));
			lastFailure.remove(name);
			return result.tables;
		} catch (Exception e) {
			lastFailure.put(name, System.currentTimeMillis());
			lastStats.remove(name);
			if (newRowsInUse.remove(name) && newRowsOff.add(name)) {
				LOGGER.warn("Database copy into the " + name + ": sending new rows only is switched off until the next full copy, as a copy that used it failed");
			}
			LOGGER.warn("Database copy into the " + name + " failed, it keeps its last copy (" + e.getClass().getSimpleName() + ": " + e.getMessage() + ")");
			LOGGER.warn("Database copy failure trace", e);
			return 0;
		}
	}

	// Every minute: the AI agent's recent writes on either standby are merged into the main, so the Stock Advisor screens and the BSS see a run as it moves.
	@Override
	public int pullAgent(String presentedKey) {
		requireServiceKey(presentedKey);
		boolean first = failover.isConfigured() && failover.isStandbyActive();
		boolean second = failover.isSecondConfigured() && failover.isSecondActive();
		if ((!first && !second) || failover.isOnFallback() || !running.compareAndSet(false, true)) {
			return 0;
		}
		try {
			return pullFrom(false, first) + pullFrom(true, second);
		} finally {
			running.set(false);
		}
	}

	private int pullFrom(boolean second, boolean on) {
		if (!on) {
			return 0;
		}
		try (Connection source = postgres.dataSource().getConnection(); Connection standby = second ? openSecondStandby() : openStandby()) {
			return (int) pullAgentWrites(source, standby, QUICK_PULL_MINUTES);
		} catch (Exception e) {
			LOGGER.warn("Pulling the AI agent's rows back from the " + (second ? "second standby" : "standby") + " failed (" + e.getClass().getSimpleName() + ": " + e.getMessage() + ")");
			return 0;
		}
	}

	// Rows the agent created or changed in the last minutes are written into the main when the main has no such row or an older one. A row that clashes with another key is skipped and logged.
	// A failure stops the whole copy, so nothing the agent wrote is wiped.
	private long pullAgentWrites(Connection main, Connection standby, int minutes) throws SQLException {
		Map<String, Map<String, String>> here = columns(main);
		Map<String, Map<String, String>> there = columns(standby);
		long pulled = 0;
		main.setAutoCommit(false);
		try {
			for (String[] table : AGENT_TABLES) {
				Map<String, String> columns = here.get(table[0]);
				if (columns == null || !columns.equals(there.get(table[0]))) {
					LOGGER.warn("AI agent rows not pulled for " + table[0] + ": the columns differ between the main and the standby");
					continue;
				}
				pulled += pullTable(main, standby, table, columns, minutes);
			}
			main.commit();
			return pulled;
		} catch (SQLException | RuntimeException e) {
			main.rollback();
			throw e;
		} finally {
			main.setAutoCommit(true);
		}
	}

	private long pullTable(Connection main, Connection standby, String[] table, Map<String, String> columns, int minutes) throws SQLException {
		List<String> names = new ArrayList<>(columns.keySet());
		long rows = 0;
		long skipped = 0;
		try (PreparedStatement read = standby.prepareStatement(pullSelect(table, names)); PreparedStatement write = main.prepareStatement(upsertSql(table, columns))) {
			read.setInt(1, minutes);
			read.setInt(2, minutes);
			try (ResultSet rs = read.executeQuery()) {
				while (rs.next()) {
					for (int i = 1; i <= names.size(); i++) {
						write.setString(i, rs.getString(i));
					}
					Savepoint point = main.setSavepoint();
					try {
						rows += write.executeUpdate();
					} catch (SQLException e) {
						main.rollback(point);
						skipped++;
					}
				}
			}
		}
		if (skipped > 0) {
			LOGGER.warn("AI agent rows skipped in " + table[0] + ": " + skipped + " clash with another key in the main");
		}
		return rows;
	}

	static String pullSelect(String[] table, List<String> names) {
		String recent = quote(table[1]) + " > now() - make_interval(mins => ?) OR " + quote(table[2]) + " > now() - make_interval(mins => ?)";
		return "SELECT " + String.join(", ", names.stream().map(c -> quote(c) + "::text").toList()) + " FROM " + quote(table[0])
				+ " WHERE " + (table.length > 3 ? "(" + recent + ") AND (" + table[3] + ")" : recent);
	}

	// Insert by id; an existing row is replaced only when it has no change time or the standby's copy was changed later, and some column other than the audit ones differs.
	// The main's audit trigger stamps every offered row with now(), so the time test alone is always met and the same rows were written again on every pull.
	static String upsertSql(String[] table, Map<String, String> columns) {
		List<String> names = new ArrayList<>(columns.keySet());
		String target = quote(table[0]);
		List<String> differs = names.stream().filter(c -> !c.equals("id") && !AUDIT_COLUMNS.contains(c))
				.map(c -> target + "." + quote(c) + "::text IS DISTINCT FROM EXCLUDED." + quote(c) + "::text").toList();
		return "INSERT INTO " + target + " (" + String.join(", ", names.stream().map(DatabaseCopyServiceImple::quote).toList()) + ") VALUES ("
				+ String.join(", ", names.stream().map(c -> "?::" + columns.get(c)).toList()) + ") ON CONFLICT (id) DO UPDATE SET "
				+ String.join(", ", names.stream().filter(c -> !c.equals("id")).map(c -> quote(c) + " = EXCLUDED." + quote(c)).toList())
				+ " WHERE (" + target + "." + quote(table[2]) + " IS NULL OR " + target + "." + quote(table[2]) + " < EXCLUDED." + quote(table[2]) + ")"
				+ (differs.isEmpty() ? "" : " AND (" + String.join(" OR ", differs) + ")");
	}

	private void requireServiceKey(String presentedKey) {
		if (serviceKey.isEmpty() || presentedKey == null
				|| !MessageDigest.isEqual(serviceKey.getBytes(StandardCharsets.UTF_8), presentedKey.getBytes(StandardCharsets.UTF_8))) {
			throw new KarthiException(BaseError.SERVICE_KEY_REJECTED);
		}
	}

	private Connection openStandby() throws SQLException {
		Properties properties = new Properties();
		properties.setProperty("user", failover.username());
		properties.setProperty("password", failover.password());
		properties.setProperty("connectTimeout", String.valueOf(CONNECT_SECONDS));
		return DriverManager.getConnection(failover.url(), properties);
	}

	private Connection openSecondStandby() throws SQLException {
		Properties properties = new Properties();
		properties.setProperty("user", failover.username2());
		properties.setProperty("password", failover.password2());
		properties.setProperty("connectTimeout", String.valueOf(CONNECT_SECONDS));
		return DriverManager.getConnection(failover.url2(), properties);
	}

	static final class Result {
		int tables;
		int unchanged;
		long rows;
		final List<String> skipped = new ArrayList<>();
		final List<String> newRowsOnly = new ArrayList<>();
		final List<String> reloaded = new ArrayList<>();
		final List<String> created = new ArrayList<>();
		final Map<String, List<String>> columnsAdded = new LinkedHashMap<>();
		final Map<String, List<String>> columnsDropped = new LinkedHashMap<>();
	}

	static final class ForeignKey {
		final String name;
		final String child;
		final String parent;
		final String definition;

		ForeignKey(String name, String child, String parent, String definition) {
			this.name = name;
			this.child = child;
			this.parent = parent;
			this.definition = definition;
		}
	}

	static final class Plan {
		final List<String> order = new ArrayList<>();
		final List<ForeignKey> loop = new ArrayList<>();
	}

	// How one table sends new rows only: the column the audit trigger stamps and the primary key the rows are matched by.
	static final class NewRows {
		final String stamp;
		final List<String> key;

		NewRows(String stamp, List<String> key) {
			this.stamp = stamp;
			this.key = key;
		}
	}

	// Parents before children; when tables depend on each other in a circle, their keys are listed in loop so they can be dropped for the copy.
	static Plan plan(Set<String> tables, List<ForeignKey> keys) {
		Plan plan = new Plan();
		Set<String> left = new HashSet<>(tables);
		List<String> sorted = new ArrayList<>(new TreeSet<>(tables));
		for (ForeignKey key : keys) {
			if (key.child.equals(key.parent) && tables.contains(key.child)) {
				plan.loop.add(key);
			}
		}
		while (!left.isEmpty()) {
			List<String> ready = new ArrayList<>();
			for (String table : sorted) {
				if (left.contains(table) && keys.stream().noneMatch(k -> k.child.equals(table) && !k.parent.equals(table) && left.contains(k.parent))) {
					ready.add(table);
				}
			}
			if (ready.isEmpty()) {
				for (ForeignKey key : keys) {
					if (left.contains(key.child) && left.contains(key.parent) && !key.child.equals(key.parent)) {
						plan.loop.add(key);
					}
				}
				for (String table : sorted) {
					if (left.contains(table)) {
						ready.add(table);
					}
				}
			}
			plan.order.addAll(ready);
			left.removeAll(ready);
		}
		return plan;
	}

	// A table that a table outside the copy points to cannot be emptied, so it is left out too; repeats until nothing more is blocked.
	static Set<String> blockedParents(Set<String> tables, List<ForeignKey> keys) {
		Set<String> kept = new HashSet<>(tables);
		Set<String> blocked = new TreeSet<>();
		boolean changed = true;
		while (changed) {
			changed = false;
			for (ForeignKey key : keys) {
				if (!key.child.equals(key.parent) && !kept.contains(key.child) && kept.contains(key.parent)) {
					kept.remove(key.parent);
					blocked.add(key.parent);
					changed = true;
				}
			}
		}
		return blocked;
	}

	private Result copy(Connection source, Connection standby, String name) throws SQLException {
		Result result = new Result();
		source.setAutoCommit(false);
		standby.setAutoCommit(false);
		try {
			try (Statement statement = source.createStatement()) {
				statement.execute("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY");
			}
			String copyAt = mainClock(source);
			Map<String, Map<String, String>> from = columns(source);
			Map<String, Map<String, String>> to = columns(standby);
			List<ForeignKey> sourceKeys = foreignKeys(source);

			// The standby's shape follows the main's: a table the main has and the standby does not is created; an
			// existing table's columns are added, dropped or re-typed to match. Each table is best-effort: one that
			// cannot be reconciled is simply skipped and logged, same as before.
			Set<String> newTables = new TreeSet<>();
			for (String table : from.keySet()) {
				if (!to.containsKey(table)) {
					try {
						createTable(standby, source, table, from.get(table));
						newTables.add(table);
						result.created.add(table);
					} catch (SQLException e) {
						LOGGER.warn("Database copy: could not create " + table + " on the standby (" + e.getMessage() + ")");
					}
				}
			}
			for (String table : from.keySet()) {
				if (newTables.contains(table) || !to.containsKey(table)) {
					continue;
				}
				try {
					reconcileColumns(standby, source, table, from.get(table), to.get(table), result);
				} catch (SQLException e) {
					LOGGER.warn("Database copy: could not reconcile columns for " + table + " on the standby (" + e.getMessage() + ")");
				}
			}
			to = columns(standby);

			Set<String> tables = new HashSet<>();
			for (String table : from.keySet()) {
				if (from.get(table).equals(to.get(table))) {
					tables.add(table);
				} else {
					result.skipped.add(table);
				}
			}
			List<ForeignKey> keys = foreignKeys(standby);
			for (String blocked : blockedParents(tables, keys)) {
				tables.remove(blocked);
				result.skipped.add(blocked);
			}
			Set<String> all = tables;
			Map<String, String> stats = tableStats(source);
			boolean full = !lastStats.containsKey(name) || System.currentTimeMillis() - lastFull.getOrDefault(name, 0L) >= FULL_COPY_MILLIS;
			Map<String, NewRows> newRows = new TreeMap<>();
			String since = lastCopyAt.get(name) != null ? lastCopyAt.get(name) : FROM_THE_START;
			Set<String> forced = new HashSet<>(newTables);
			forced.addAll(result.columnsAdded.keySet());
			forced.addAll(result.columnsDropped.keySet());
			if (!full) {
				Set<String> keep = tablesToCopy(tables, keys, stats, lastStats.get(name), forced, sameAgentTables(source, standby, tables));
				result.unchanged = tables.size() - keep.size();
				tables = keep;
			}
			// A full copy reads every row as well, but a big stamped table is only upserted, so the standby writes just what differs.
			if (full || !newRowsOff.contains(name)) {
				for (String table : newRowsTables(tables, keys, stats, auditStamped(source), forced)) {
					String stamp = stampColumn(from.get(table));
					String key = primaryKeyDefinition(source, table);
					if (stamp != null && key != null && key.equals(primaryKeyDefinition(standby, table)) && !keyColumns(key).isEmpty()) {
						newRows.put(table, new NewRows(stamp, keyColumns(key)));
					}
				}
			}
			// A table that sends new rows only is not emptied; its keys to a table that is emptied are dropped for the copy and re-added after, like the loop keys.
			Set<String> emptied = new HashSet<>(tables);
			emptied.removeAll(newRows.keySet());
			Plan plan = plan(emptied, keys);
			for (ForeignKey key : keys) {
				if (newRows.containsKey(key.child) && emptied.contains(key.parent)) {
					plan.loop.add(key);
				}
			}
			if (!newRows.isEmpty()) {
				newRowsInUse.add(name);
			}
			try (Statement statement = standby.createStatement()) {
				for (String table : plan.order) {
					statement.execute("ALTER TABLE " + quote(table) + " DISABLE TRIGGER USER");
				}
				for (String table : newRows.keySet()) {
					statement.execute("ALTER TABLE " + quote(table) + " DISABLE TRIGGER USER");
				}
				for (ForeignKey key : plan.loop) {
					statement.execute("ALTER TABLE " + quote(key.child) + " DROP CONSTRAINT " + quote(key.name));
				}
				if (!plan.order.isEmpty()) {
					statement.execute("TRUNCATE " + String.join(", ", plan.order.stream().map(DatabaseCopyServiceImple::quote).toList()));
				}
			}
			for (String table : plan.order) {
				result.rows += copyTable(source, standby, table, from.get(table));
				result.tables++;
			}
			for (Map.Entry<String, NewRows> entry : newRows.entrySet()) {
				String table = entry.getKey();
				long rows = copyNewRows(source, standby, table, from.get(table), entry.getValue(), since);
				if (rowCount(source, table) == rowCount(standby, table)) {
					result.newRowsOnly.add(table);
				} else {
					// a row was deleted in the main, or a write was missed: nothing points at this table, so it can be emptied alone and copied whole
					try (Statement statement = standby.createStatement()) {
						statement.execute("TRUNCATE " + quote(table));
					}
					rows = copyTable(source, standby, table, from.get(table));
					result.reloaded.add(table);
				}
				result.rows += rows;
				result.tables++;
			}
			try (Statement statement = standby.createStatement()) {
				for (ForeignKey key : plan.loop) {
					statement.execute("ALTER TABLE " + quote(key.child) + " ADD CONSTRAINT " + quote(key.name) + " " + key.definition);
				}
			}
			addNewTableForeignKeys(standby, sourceKeys, newTables, all);
			copySequences(source, standby);
			try (Statement statement = standby.createStatement()) {
				for (String table : plan.order) {
					statement.execute("ALTER TABLE " + quote(table) + " ENABLE TRIGGER USER");
				}
				for (String table : newRows.keySet()) {
					statement.execute("ALTER TABLE " + quote(table) + " ENABLE TRIGGER USER");
				}
			}
			standby.commit();
			newRowsInUse.remove(name);
			lastCopyAt.put(name, copyAt);
			lastStats.put(name, stats);
			if (full) {
				lastFull.put(name, System.currentTimeMillis());
				newRowsOff.remove(name);
			}
			return result;
		} catch (SQLException | RuntimeException e) {
			try {
				standby.rollback();
			} catch (SQLException closed) {
				e.addSuppressed(closed);
			}
			throw e;
		} finally {
			source.rollback();
		}
	}

	private Map<String, String> tableStats(Connection source) throws SQLException {
		Map<String, String> stats = new TreeMap<>();
		try (Statement statement = source.createStatement(); ResultSet rs = statement.executeQuery(TABLE_STATS)) {
			while (rs.next()) {
				stats.put(rs.getString(1), rs.getString(2));
			}
		}
		return stats;
	}

	// Tables whose change counters moved since the last good copy, the AI agent tables, forced ones and tables never seen; plus every table below them by foreign key, as a truncate needs those too.
	static Set<String> tablesToCopy(Set<String> tables, List<ForeignKey> keys, Map<String, String> now, Map<String, String> before, Set<String> forced) {
		return tablesToCopy(tables, keys, now, before, forced, Set.of());
	}

	// An agent table that already holds the same rows on both sides (same count and newest stamps) is left alone; the daily full copy still resets it.
	static Set<String> tablesToCopy(Set<String> tables, List<ForeignKey> keys, Map<String, String> now, Map<String, String> before, Set<String> forced, Set<String> same) {
		Set<String> copy = new HashSet<>();
		for (String table : tables) {
			if (forced.contains(table) || !now.containsKey(table) || !now.get(table).equals(before.get(table)) || (!same.contains(table) && AGENT_TABLES.stream().anyMatch(a -> a[0].equals(table)))) {
				copy.add(table);
			}
		}
		boolean grew = true;
		while (grew) {
			grew = false;
			for (ForeignKey key : keys) {
				if (!key.child.equals(key.parent) && copy.contains(key.parent) && tables.contains(key.child) && copy.add(key.child)) {
					grew = true;
				}
			}
		}
		return copy;
	}

	// Agent tables whose row count and newest created/changed time are the same in the main and the standby; a failed check just means the table is copied.
	private Set<String> sameAgentTables(Connection source, Connection standby, Set<String> tables) {
		Set<String> same = new HashSet<>();
		for (String[] table : AGENT_TABLES) {
			if (!tables.contains(table[0])) {
				continue;
			}
			try {
				String mine = agentFingerprint(source, table);
				if (mine != null && mine.equals(agentFingerprint(standby, table))) {
					same.add(table[0]);
				}
			} catch (SQLException e) {
				LOGGER.warn("Database copy: could not compare " + table[0] + " (" + e.getMessage() + "); it is copied");
			}
		}
		return same;
	}

	private String agentFingerprint(Connection connection, String[] table) throws SQLException {
		String sql = "SELECT count(*) || '/' || coalesce(extract(epoch FROM max(" + quote(table[1]) + "))::text, '') || '/' || coalesce(extract(epoch FROM max(" + quote(table[2]) + "))::text, '') FROM " + quote(table[0]);
		try (Statement statement = connection.createStatement(); ResultSet rs = statement.executeQuery(sql)) {
			return rs.next() ? rs.getString(1) : null;
		}
	}

	// Big tables in this copy that the audit trigger stamps and no table points at: they send new rows only. A forced one is always copied whole.
	static Set<String> newRowsTables(Set<String> copying, List<ForeignKey> keys, Map<String, String> stats, Set<String> stamped, Set<String> forced) {
		Set<String> chosen = new TreeSet<>();
		for (String table : copying) {
			if (stamped.contains(table) && !forced.contains(table) && liveRows(stats.get(table)) >= NEW_ROWS_MIN_TABLE
					&& keys.stream().noneMatch(k -> k.parent.equals(table))) {
				chosen.add(table);
			}
		}
		return chosen;
	}

	// The live row count is the last figure of a table's change counters.
	static long liveRows(String stats) {
		try {
			return stats == null ? 0 : Long.parseLong(stats.substring(stats.lastIndexOf('/') + 1));
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	// The column the audit trigger stamps on every write: updated_at when the table has one, else updt_dt (the trigger's own rule).
	static String stampColumn(Map<String, String> columns) {
		String stamp = columns.containsKey("updated_at") ? "updated_at" : "updt_dt";
		return "timestamp with time zone".equals(columns.get(stamp)) ? stamp : null;
	}

	// The column names of "PRIMARY KEY (a, b)"; empty when the definition is anything else.
	static List<String> keyColumns(String definition) {
		List<String> names = new ArrayList<>();
		if (definition == null || !definition.startsWith("PRIMARY KEY (") || definition.indexOf(')') < 0) {
			return names;
		}
		for (String name : definition.substring("PRIMARY KEY (".length(), definition.indexOf(')')).split(",")) {
			names.add(unquote(name.trim()));
		}
		return names;
	}

	static String newRowsSelect(String table, List<String> names, String stamp) {
		return "SELECT " + String.join(", ", names.stream().map(c -> quote(c) + "::text").toList()) + " FROM " + quote(table)
				+ " WHERE " + quote(stamp) + " > ?::timestamptz - make_interval(mins => ?)";
	}

	// Written over the standby's row by primary key; a row that already carries the same stamp is the same version and is left alone.
	static String newRowsUpsert(String table, Map<String, String> columns, NewRows how) {
		List<String> names = new ArrayList<>(columns.keySet());
		List<String> rest = names.stream().filter(c -> !how.key.contains(c)).toList();
		return "INSERT INTO " + quote(table) + " (" + String.join(", ", names.stream().map(DatabaseCopyServiceImple::quote).toList()) + ") VALUES ("
				+ String.join(", ", names.stream().map(c -> "?::" + columns.get(c)).toList()) + ") ON CONFLICT (" + String.join(", ", how.key.stream().map(DatabaseCopyServiceImple::quote).toList()) + ") DO "
				+ (rest.isEmpty() ? "NOTHING" : "UPDATE SET " + String.join(", ", rest.stream().map(c -> quote(c) + " = EXCLUDED." + quote(c)).toList())
						+ " WHERE " + quote(table) + "." + quote(how.stamp) + " IS DISTINCT FROM EXCLUDED." + quote(how.stamp));
	}

	private long copyNewRows(Connection source, Connection standby, String table, Map<String, String> columns, NewRows how, String since) throws SQLException {
		List<String> names = new ArrayList<>(columns.keySet());
		long rows = 0;
		try (PreparedStatement read = source.prepareStatement(newRowsSelect(table, names, how.stamp)); PreparedStatement write = standby.prepareStatement(newRowsUpsert(table, columns, how))) {
			read.setString(1, since);
			read.setInt(2, NEW_ROWS_OVERLAP_MINUTES);
			read.setFetchSize(BATCH);
			try (ResultSet rs = read.executeQuery()) {
				int pending = 0;
				while (rs.next()) {
					for (int i = 1; i <= names.size(); i++) {
						write.setString(i, rs.getString(i));
					}
					write.addBatch();
					rows++;
					if (++pending == BATCH) {
						write.executeBatch();
						pending = 0;
					}
				}
				if (pending > 0) {
					write.executeBatch();
				}
			}
		}
		return rows;
	}

	private long rowCount(Connection connection, String table) throws SQLException {
		try (Statement statement = connection.createStatement(); ResultSet rs = statement.executeQuery("SELECT count(*) FROM " + quote(table))) {
			rs.next();
			return rs.getLong(1);
		}
	}

	// The main's own clock at the start of this copy, as text: the next copy asks for the rows stamped after it.
	private String mainClock(Connection source) throws SQLException {
		try (Statement statement = source.createStatement(); ResultSet rs = statement.executeQuery("SELECT now()::text")) {
			rs.next();
			return rs.getString(1);
		}
	}

	private Set<String> auditStamped(Connection source) throws SQLException {
		Set<String> tables = new HashSet<>();
		try (Statement statement = source.createStatement(); ResultSet rs = statement.executeQuery(AUDIT_STAMPED)) {
			while (rs.next()) {
				tables.add(unquote(rs.getString(1)));
			}
		}
		return tables;
	}

	// A table the main has and the standby does not: built from the main's columns (type, NOT NULL, default) and
	// primary key. Empty on creation, so NOT NULL is always safe here; foreign keys follow once every table's rows
	// are copied (addNewTableForeignKeys), so a key to another new table never needs an insert order of its own.
	private void createTable(Connection standby, Connection source, String table, Map<String, String> columnTypes) throws SQLException {
		Map<String, ColumnDetail> details = columnDetails(source, table);
		try (Statement statement = standby.createStatement()) {
			statement.execute(createTableSql(table, columnTypes, details));
		}
		String primaryKey = primaryKeyDefinition(source, table);
		if (primaryKey != null) {
			try (Statement statement = standby.createStatement()) {
				statement.execute("ALTER TABLE " + quote(table) + " ADD " + primaryKey);
			}
		}
		LOGGER.info("Database copy: created missing table " + table + " on the standby");
	}

	// Columns the main has and the standby does not (or has with a different type) are added; columns the standby still
	// has and the main no longer does (or has with a different type) are dropped first. A new column is never added NOT
	// NULL: the table still holds its old rows at this point (the truncate-and-copy happens after every table in the
	// plan is reconciled), so a bare ADD COLUMN, left nullable, is always safe.
	private void reconcileColumns(Connection standby, Connection source, String table, Map<String, String> fromColumns, Map<String, String> toColumns, Result result) throws SQLException {
		List<String> add = columnsToAdd(fromColumns, toColumns);
		List<String> drop = columnsToDrop(fromColumns, toColumns);
		if (add.isEmpty() && drop.isEmpty()) {
			return;
		}
		Map<String, ColumnDetail> details = add.isEmpty() ? Map.of() : columnDetails(source, table);
		try (Statement statement = standby.createStatement()) {
			for (String column : drop) {
				statement.execute(dropColumnSql(table, column));
			}
			for (String column : add) {
				statement.execute(addColumnSql(table, column, fromColumns.get(column), details.get(column)));
			}
		}
		if (!add.isEmpty()) {
			result.columnsAdded.put(table, add);
			LOGGER.info("Database copy: added column(s) " + String.join(", ", add) + " to " + table + " on the standby");
		}
		if (!drop.isEmpty()) {
			result.columnsDropped.put(table, drop);
			LOGGER.info("Database copy: dropped column(s) " + String.join(", ", drop) + " from " + table + " on the standby (no longer in the main)");
		}
	}

	// A table created just now for this copy has no rows on the standby yet, so its own foreign keys (including a
	// self-reference) can be added once, after every table's rows are in, instead of the drop-and-readd loop dance an
	// already-populated table needs.
	private void addNewTableForeignKeys(Connection standby, List<ForeignKey> sourceKeys, Set<String> newTables, Set<String> tables) throws SQLException {
		for (ForeignKey key : sourceKeys) {
			if (!newTables.contains(key.child) || !tables.contains(key.parent)) {
				continue;
			}
			try (Statement statement = standby.createStatement()) {
				statement.execute("ALTER TABLE " + quote(key.child) + " ADD CONSTRAINT " + quote(key.name) + " " + key.definition);
			} catch (SQLException e) {
				LOGGER.warn("Database copy: could not add foreign key " + key.name + " on the standby (" + e.getMessage() + ")");
			}
		}
	}

	private List<ForeignKey> foreignKeys(Connection connection) throws SQLException {
		List<ForeignKey> keys = new ArrayList<>();
		try (Statement statement = connection.createStatement(); ResultSet rs = statement.executeQuery(FOREIGN_KEYS)) {
			while (rs.next()) {
				keys.add(new ForeignKey(rs.getString(1), unquote(rs.getString(2)), unquote(rs.getString(3)), rs.getString(4)));
			}
		}
		return keys;
	}

	private String primaryKeyDefinition(Connection connection, String table) throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement(PRIMARY_KEY)) {
			statement.setString(1, "public." + table);
			try (ResultSet rs = statement.executeQuery()) {
				return rs.next() ? rs.getString(1) : null;
			}
		}
	}

	private Map<String, ColumnDetail> columnDetails(Connection connection, String table) throws SQLException {
		Map<String, ColumnDetail> details = new LinkedHashMap<>();
		try (PreparedStatement statement = connection.prepareStatement(COLUMN_DETAILS)) {
			statement.setString(1, table);
			try (ResultSet rs = statement.executeQuery()) {
				while (rs.next()) {
					details.put(rs.getString(1), new ColumnDetail("NO".equals(rs.getString(2)), rs.getString(3)));
				}
			}
		}
		return details;
	}

	// Columns the main has that the standby either lacks or has under a different type: added (after any stale
	// version of the same name is dropped first by columnsToDrop).
	static List<String> columnsToAdd(Map<String, String> from, Map<String, String> to) {
		List<String> add = new ArrayList<>();
		for (String column : from.keySet()) {
			if (!from.get(column).equals(to.get(column))) {
				add.add(column);
			}
		}
		return add;
	}

	// Columns the standby has that the main either lacks or has under a different type: dropped.
	static List<String> columnsToDrop(Map<String, String> from, Map<String, String> to) {
		List<String> drop = new ArrayList<>();
		for (String column : to.keySet()) {
			if (!to.get(column).equals(from.get(column))) {
				drop.add(column);
			}
		}
		return drop;
	}

	static String createTableSql(String table, Map<String, String> columnTypes, Map<String, ColumnDetail> details) {
		List<String> defs = new ArrayList<>();
		for (Map.Entry<String, String> column : columnTypes.entrySet()) {
			ColumnDetail detail = details.get(column.getKey());
			StringBuilder def = new StringBuilder(quote(column.getKey())).append(" ").append(column.getValue());
			if (detail != null && detail.defaultExpr != null) {
				def.append(" DEFAULT ").append(detail.defaultExpr);
			}
			if (detail != null && detail.notNull) {
				def.append(" NOT NULL");
			}
			defs.add(def.toString());
		}
		return "CREATE TABLE " + quote(table) + " (" + String.join(", ", defs) + ")";
	}

	// A new column is always added nullable (see reconcileColumns); the type is the only thing that must match.
	static String addColumnSql(String table, String column, String type, ColumnDetail detail) {
		String sql = "ALTER TABLE " + quote(table) + " ADD COLUMN " + quote(column) + " " + type;
		if (detail != null && detail.defaultExpr != null) {
			sql += " DEFAULT " + detail.defaultExpr;
		}
		return sql;
	}

	static String dropColumnSql(String table, String column) {
		return "ALTER TABLE " + quote(table) + " DROP COLUMN " + quote(column);
	}

	static final class ColumnDetail {
		final boolean notNull;
		final String defaultExpr;

		ColumnDetail(boolean notNull, String defaultExpr) {
			this.notNull = notNull;
			this.defaultExpr = defaultExpr;
		}
	}

	private long copyTable(Connection source, Connection standby, String table, Map<String, String> columns) throws SQLException {
		List<String> names = new ArrayList<>(columns.keySet());
		String select = "SELECT " + String.join(", ", names.stream().map(c -> quote(c) + "::text").toList()) + " FROM " + quote(table);
		String insert = "INSERT INTO " + quote(table) + " (" + String.join(", ", names.stream().map(DatabaseCopyServiceImple::quote).toList()) + ") VALUES ("
				+ String.join(", ", names.stream().map(c -> "?::" + columns.get(c)).toList()) + ")";
		long rows = 0;
		try (Statement read = source.createStatement(); PreparedStatement write = standby.prepareStatement(insert)) {
			read.setFetchSize(BATCH);
			try (ResultSet rs = read.executeQuery(select)) {
				int pending = 0;
				while (rs.next()) {
					for (int i = 1; i <= names.size(); i++) {
						write.setString(i, rs.getString(i));
					}
					write.addBatch();
					rows++;
					if (++pending == BATCH) {
						write.executeBatch();
						pending = 0;
					}
				}
				if (pending > 0) {
					write.executeBatch();
				}
			}
		}
		return rows;
	}

	private void copySequences(Connection source, Connection standby) throws SQLException {
		Map<String, Long> values = new LinkedHashMap<>();
		try (Statement statement = source.createStatement(); ResultSet rs = statement.executeQuery(SEQUENCES)) {
			while (rs.next()) {
				values.put(rs.getString(1), rs.getLong(2));
			}
		}
		for (Map.Entry<String, Long> entry : values.entrySet()) {
			try (PreparedStatement statement = standby.prepareStatement("SELECT setval(to_regclass(?), ?, true) WHERE to_regclass(?) IS NOT NULL")) {
				statement.setString(1, quote(entry.getKey()));
				statement.setLong(2, entry.getValue());
				statement.setString(3, quote(entry.getKey()));
				statement.execute();
			}
		}
	}

	private Map<String, Map<String, String>> columns(Connection connection) throws SQLException {
		Map<String, Map<String, String>> tables = new TreeMap<>();
		try (Statement statement = connection.createStatement(); ResultSet rs = statement.executeQuery(COLUMNS)) {
			while (rs.next()) {
				if (!NEVER_COPIED.contains(rs.getString(1))) {
					tables.computeIfAbsent(rs.getString(1), t -> new LinkedHashMap<>()).put(rs.getString(2), rs.getString(3));
				}
			}
		}
		return tables;
	}

	private static String quote(String name) {
		return "\"" + name.replace("\"", "\"\"") + "\"";
	}

	private static String unquote(String regclass) {
		return regclass.startsWith("\"") && regclass.endsWith("\"") ? regclass.substring(1, regclass.length() - 1).replace("\"\"", "\"") : regclass;
	}
}
