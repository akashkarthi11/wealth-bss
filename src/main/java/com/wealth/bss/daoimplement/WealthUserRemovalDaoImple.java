package com.wealth.bss.daoimplement;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import com.wealth.bss.common.model.dao.IfWealthUserRemovalDao;
import com.wealth.bss.common.model.entity.WealthRemovedUserEntity;
import com.wealth.bss.common.model.entity.WealthUserEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.QueryConstants;
import com.wealth.common.logger.KarthiLogger;

// Removes one user and everything they recorded. Which tables are theirs is read from the database's own foreign keys at the time,
// so a table added later is covered without a change here. One transaction: a failure leaves the user and every row as they were.
@Repository
public class WealthUserRemovalDaoImple extends WealthBaseDaoImple implements IfWealthUserRemovalDao {

	private static final KarthiLogger LOGGER = new KarthiLogger(WealthUserRemovalDaoImple.class);
	private static final String USERS = "wealth_users";
	private static final String OWNER_COLUMN = "user_id";
	private static final String USER_ROW = USERS + ".id = CAST(? AS UUID)";
	private static final Pattern NAME = Pattern.compile("^[a-z][a-z0-9_]{0,62}$");
	private static final String RULE_DELETE = "c";
	private static final Set<String> RULES_BLOCK = Set.of("a", "r");
	// Never touched: the trail of who did what, and the backups themselves.
	static final Set<String> KEPT = Set.of("wealth_audit_log", "wealth_removed_users", "wealth_removed_user_data");
	// Deleted without a copy: they hold keys, tokens and sign-in details.
	static final Set<String> NOT_COPIED = Set.of("wealth_provider_api_keys", "wealth_user_connections", "wealth_sms_devices");
	private static final String WITHOUT_PASSWORD = " - 'password_hash'";

	private final TransactionTemplate transaction;

	public WealthUserRemovalDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
		// The app's own transaction manager holds no connection, so the removal brings one that commits or rolls back as a whole.
		this.transaction = new TransactionTemplate(new DataSourceTransactionManager(jdbcTemplate.getDataSource()));
	}

	// One foreign key: what happens to the child's rows when the parent's row is deleted.
	static final class Link {
		final String child;
		final String parent;
		final String rule;
		final List<String> childColumns;
		final List<String> parentColumns;

		Link(String child, String parent, String rule, String childColumns, String parentColumns) {
			this.child = child;
			this.parent = parent;
			this.rule = rule;
			this.childColumns = Arrays.asList(childColumns.split(","));
			this.parentColumns = Arrays.asList(parentColumns.split(","));
		}
	}

	// One table holding the user's rows, and how to find them. Steps are in the order they can be deleted.
	static final class Step {
		final String table;
		final String filter;
		final boolean copied;

		Step(String table, String filter, boolean copied) {
			this.table = table;
			this.filter = filter;
			this.copied = copied;
		}
	}

	@Override
	public WealthRemovedUserEntity remove(WealthRemovedUserEntity request) {
		return transaction.execute(status -> removeAll(request));
	}

	private WealthRemovedUserEntity removeAll(WealthRemovedUserEntity request) {
		String methodName = "remove";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		setActor(request);
		List<WealthUserEntity> found = jdbcTemplate.query(QueryConstants.FIND_USER_FOR_REMOVAL, new BeanPropertyRowMapper<>(WealthUserEntity.class), request.getRemovedUser());
		if (found.isEmpty()) {
			LOGGER.info(WealthServiceConstants.EXITING + methodName + " | user not found");
			return null;
		}
		WealthUserEntity user = found.get(0);
		List<String> owned = jdbcTemplate.queryForList(QueryConstants.FIND_USER_OWNED_TABLES, String.class);
		List<Link> links = jdbcTemplate.query(QueryConstants.FIND_DELETE_LINKS,
				(row, number) -> new Link(row.getString(1), row.getString(2), row.getString(3), row.getString(4), row.getString(5)));
		List<Step> steps = plan(owned, links);
		boolean forGood = Boolean.TRUE.equals(request.getForGood());
		String removedBy = request.getRemovedBy() == null ? "" : request.getRemovedBy();
		boolean bySelf = user.getId().equalsIgnoreCase(removedBy);
		String removalId = forGood
				? jdbcTemplate.queryForObject(QueryConstants.INSERT_REMOVED_USER_FOR_GOOD, String.class, user.getRole(), bySelf ? "" : removedBy, bySelf)
				: jdbcTemplate.queryForObject(QueryConstants.INSERT_REMOVED_USER, String.class, user.getId(), user.getEmail(), user.getRole(), removedBy);
		// Every copy is taken before the first delete, so a row that goes with its parent is still there to be copied.
		for (Step step : steps) {
			if (step.copied && !forGood) {
				String row = "TO_JSONB(" + step.table + ")" + (USERS.equals(step.table) ? WITHOUT_PASSWORD : "");
				jdbcTemplate.update(String.format(QueryConstants.COPY_REMOVED_USER_ROWS, row, step.table, step.filter), arguments(step.filter, user.getId(), removalId, step.table));
			}
		}
		int tables = 0;
		long rows = 0;
		Map<String, Set<String>> gone = new LinkedHashMap<>();
		for (Step step : steps) {
			int deleted = forGood ? deleteWithTrail(step, user.getId(), gone)
					: jdbcTemplate.update(String.format(QueryConstants.DELETE_REMOVED_USER_ROWS, step.table, step.filter), arguments(step.filter, user.getId()));
			if (deleted > 0 && !USERS.equals(step.table)) {
				tables++;
				rows += deleted;
			}
		}
		if (forGood) {
			clearTrail(user, links, gone);
		}
		List<WealthRemovedUserEntity> saved = jdbcTemplate.query(QueryConstants.UPDATE_REMOVED_USER_COUNTS, new BeanPropertyRowMapper<>(WealthRemovedUserEntity.class), tables, rows, removalId);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | tables=" + tables + " rows=" + rows);
		return saved.isEmpty() ? null : saved.get(0);
	}

	// Deletes one table's rows and, with them, the trail of each of those rows: the delete itself has just written the row's full picture there.
	private int deleteWithTrail(Step step, String userId, Map<String, Set<String>> gone) {
		List<String> ids = jdbcTemplate.queryForList(String.format(QueryConstants.DELETE_REMOVED_USER_ROWS_WITH_IDS, step.table, step.filter), String.class, arguments(step.filter, userId));
		Set<String> known = new LinkedHashSet<>(ids);
		known.remove(null);
		known.remove("");
		if (!known.isEmpty()) {
			jdbcTemplate.update(QueryConstants.DELETE_AUDIT_OF_ROWS, step.table, known.toArray(String[]::new));
			gone.put(step.table, known);
		}
		return ids.size();
	}

	// For good: the trail of every row that was ever this user's goes too, with what it says they did and the Claude work they asked for.
	private void clearTrail(WealthUserEntity user, List<Link> links, Map<String, Set<String>> gone) {
		// Rows of theirs deleted long ago are found by the user's id in the picture kept of them.
		List<String[]> old = jdbcTemplate.query(QueryConstants.DELETE_AUDIT_OF_OWNER_ROWS, (row, number) -> new String[] { row.getString(1), row.getString(2) }, user.getId(), user.getId());
		for (String[] row : old) {
			gone.computeIfAbsent(row[0], table -> new LinkedHashSet<>()).add(row[1]);
		}
		// Rows that hung off any row that is gone carry no user id: they are found by the parent's id, level by level.
		while (!gone.isEmpty()) {
			String parent = gone.keySet().iterator().next();
			String[] ids = gone.remove(parent).toArray(String[]::new);
			for (Link link : links) {
				if (!link.parent.equals(parent) || !hangsOffById(link)) {
					continue;
				}
				String column = link.childColumns.get(0);
				List<String> found = jdbcTemplate.queryForList(QueryConstants.DELETE_AUDIT_OF_CHILD_ROWS, String.class, ids, link.child, column, column, link.child);
				if (!found.isEmpty()) {
					gone.computeIfAbsent(link.child, table -> new LinkedHashSet<>()).addAll(found);
				}
			}
		}
		jdbcTemplate.update(QueryConstants.DELETE_AUDIT_OF_USER, user.getId(), user.getId(), user.getId());
		jdbcTemplate.update(QueryConstants.DELETE_JOB_QUEUE_ASKED_BY, user.getEmail());
		jdbcTemplate.update(QueryConstants.CLEAR_JOB_QUEUE_STOPPED_BY, user.getEmail());
	}

	// A child that goes or blocks with its parent and names it by one column holding the parent's id. A column that is only cleared is not followed.
	private static boolean hangsOffById(Link link) {
		return (RULE_DELETE.equals(link.rule) || RULES_BLOCK.contains(link.rule)) && link.childColumns.size() == 1 && List.of("id").equals(link.parentColumns);
	}

	// The user's tables with the filter of their rows, a child before its parent, the user's own row last.
	static List<Step> plan(List<String> ownedTables, List<Link> allLinks) {
		List<Link> links = new ArrayList<>();
		Set<String> cleared = new HashSet<>();
		for (Link link : allLinks) {
			checked(link.child);
			checked(link.parent);
			link.childColumns.forEach(WealthUserRemovalDaoImple::checked);
			link.parentColumns.forEach(WealthUserRemovalDaoImple::checked);
			if (RULE_DELETE.equals(link.rule) || RULES_BLOCK.contains(link.rule)) {
				if (!link.child.equals(link.parent) && !KEPT.contains(link.child) && !USERS.equals(link.child)) {
					links.add(link);
				}
			} else if (USERS.equals(link.parent) && link.childColumns.equals(List.of(OWNER_COLUMN))) {
				// The schema says these rows outlive their user: the database clears the column itself.
				cleared.add(link.child);
			}
		}
		Set<String> owned = new TreeSet<>();
		for (String table : ownedTables) {
			if (!KEPT.contains(checked(table)) && !USERS.equals(table) && !cleared.contains(table)) {
				owned.add(table);
			}
		}
		// Theirs too: every table below one of those, or below the user's row, by a key that deletes or blocks.
		Set<String> tables = new TreeSet<>(owned);
		boolean grew = true;
		while (grew) {
			grew = false;
			for (Link link : links) {
				if ((USERS.equals(link.parent) || tables.contains(link.parent)) && tables.add(link.child)) {
					grew = true;
				}
			}
		}
		Map<String, String> filters = new HashMap<>();
		for (String table : tables) {
			filter(table, owned, links, tables, filters, new HashSet<>());
		}
		// A child before its parent: a blocking key would refuse the parent, and a table without user_id is found through its parent's rows.
		List<Step> steps = new ArrayList<>();
		Set<String> left = new TreeSet<>(tables);
		while (!left.isEmpty()) {
			String next = null;
			for (String table : left) {
				if (links.stream().noneMatch(link -> link.parent.equals(table) && left.contains(link.child))) {
					next = table;
					break;
				}
			}
			if (next == null) {
				throw new IllegalStateException("Tables block each other in a loop: " + left);
			}
			left.remove(next);
			steps.add(new Step(next, filters.get(next), !NOT_COPIED.contains(next)));
		}
		steps.add(new Step(USERS, USER_ROW, true));
		return steps;
	}

	// A table with user_id: its own rows only. Any other: the rows that point at one of the user's rows in a parent table.
	private static String filter(String table, Set<String> owned, List<Link> links, Set<String> tables, Map<String, String> done, Set<String> open) {
		if (USERS.equals(table)) {
			return USER_ROW;
		}
		String known = done.get(table);
		if (known != null) {
			return known;
		}
		String result;
		if (owned.contains(table)) {
			result = table + "." + OWNER_COLUMN + " = CAST(? AS UUID)";
		} else {
			if (!open.add(table)) {
				throw new IllegalStateException("Tables refer to each other in a loop: " + table);
			}
			List<String> parts = new ArrayList<>();
			for (Link link : links) {
				if (link.child.equals(table) && (USERS.equals(link.parent) || tables.contains(link.parent))) {
					parts.add("(" + columns(table, link.childColumns) + ") IN (SELECT " + columns(link.parent, link.parentColumns) + " FROM " + link.parent + " WHERE "
							+ filter(link.parent, owned, links, tables, done, open) + ")");
				}
			}
			open.remove(table);
			result = parts.size() == 1 ? parts.get(0) : "(" + String.join(" OR ", parts) + ")";
		}
		done.put(table, result);
		return result;
	}

	private static String columns(String table, List<String> names) {
		List<String> full = new ArrayList<>();
		for (String name : names) {
			full.add(table + "." + name);
		}
		return String.join(", ", full);
	}

	// Names come from the catalog, never from a request; one that is not a plain name stops the removal instead of reaching SQL.
	private static String checked(String name) {
		if (name == null || !NAME.matcher(name).matches()) {
			throw new IllegalStateException("Not a plain table or column name");
		}
		return name;
	}

	// The values before the filter, then the user id once for each ? in it.
	static Object[] arguments(String filter, String userId, Object... before) {
		int marks = (int) filter.chars().filter(letter -> letter == '?').count();
		Object[] all = Arrays.copyOf(before, before.length + marks);
		Arrays.fill(all, before.length, all.length, userId);
		return all;
	}
}
