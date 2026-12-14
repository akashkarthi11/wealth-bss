package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.wealth.bss.config.DatabaseCopyJobSettings;
import com.wealth.bss.config.DatabaseFailover;
import com.wealth.bss.config.PostgresEndpoint;
import com.wealth.bss.serviceimplement.DatabaseCopyServiceImple.ForeignKey;
import com.wealth.bss.serviceimplement.DatabaseCopyServiceImple.Plan;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.admin.DatabaseCopyJobSettingsDto;

class DatabaseCopyServiceImpleTest {

	private final PostgresEndpoint postgres = mock(PostgresEndpoint.class);
	private final DatabaseFailover failover = mock(DatabaseFailover.class);
	private final DatabaseCopyJobSettings jobSettings = new DatabaseCopyJobSettings();

	@Test
	void aWrongOrMissingServiceKeyIsRefusedBeforeAnythingIsTouched() {
		DatabaseCopyServiceImple service = new DatabaseCopyServiceImple(postgres, failover, jobSettings, "the-key");
		for (String key : new String[] { null, "", "wrong" }) {
			assertEquals(BaseError.SERVICE_KEY_REJECTED, assertThrows(KarthiException.class, () -> service.run(key)).getMessage());
		}
		verify(postgres, never()).dataSource();
	}

	@Test
	void pickCronReturnsTheSavedCronAndRejectsAWrongKey() {
		jobSettings.set(new DatabaseCopyJobSettings.Values(true, "0 15 * * * *"));
		DatabaseCopyServiceImple service = new DatabaseCopyServiceImple(postgres, failover, jobSettings, "the-key");
		DatabaseCopyJobSettingsDto dto = service.pickCron("the-key");
		assertEquals("0 15 * * * *", dto.getCron());
		assertTrue(dto.isEnabled());
		assertTrue(dto.isCustomised());
		assertEquals(BaseError.SERVICE_KEY_REJECTED, assertThrows(KarthiException.class, () -> service.pickCron("wrong")).getMessage());
	}

	@Test
	void nothingRunsWithoutAStandbyOrWhileTheAppServesFromTheStandby() {
		DatabaseCopyServiceImple service = new DatabaseCopyServiceImple(postgres, failover, jobSettings, "the-key");
		when(failover.isConfigured()).thenReturn(false);
		assertEquals(0, service.run("the-key"));
		when(failover.isConfigured()).thenReturn(true);
		when(failover.isOnFallback()).thenReturn(true);
		assertEquals(0, service.run("the-key"));
		verify(postgres, never()).dataSource();
	}

	@Test
	void theAgentPullBackReadsTheSecondStandbyToo() {
		DatabaseCopyServiceImple service = new DatabaseCopyServiceImple(postgres, failover, jobSettings, "the-key");
		when(postgres.dataSource()).thenThrow(new IllegalStateException("no main in this test"));
		assertEquals(0, service.pullAgent("the-key"));
		verify(postgres, never()).dataSource();
		when(failover.isSecondConfigured()).thenReturn(true);
		when(failover.isSecondActive()).thenReturn(true);
		assertEquals(0, service.pullAgent("the-key"));
		verify(postgres).dataSource();
	}

	@Test
	void parentsAreCopiedBeforeTheirChildren() {
		Plan plan = DatabaseCopyServiceImple.plan(Set.of("child", "parent", "other"), List.of(new ForeignKey("fk", "child", "parent", "FOREIGN KEY (p) REFERENCES parent(id)")));
		assertTrue(plan.order.indexOf("parent") < plan.order.indexOf("child"));
		assertEquals(3, plan.order.size());
		assertTrue(plan.loop.isEmpty());
	}

	@Test
	void tablesThatPointAtEachOtherAndSelfReferencesGetTheirKeysDroppedForTheCopy() {
		Plan plan = DatabaseCopyServiceImple.plan(Set.of("a", "b", "tree", "leaf"),
				List.of(new ForeignKey("a_b", "a", "b", "d1"), new ForeignKey("b_a", "b", "a", "d2"), new ForeignKey("tree_self", "tree", "tree", "d3"),
						new ForeignKey("leaf_tree", "leaf", "tree", "d4")));
		assertEquals(4, plan.order.size());
		assertTrue(plan.order.indexOf("tree") < plan.order.indexOf("leaf"));
		assertEquals(Set.of("a_b", "b_a", "tree_self"), plan.loop.stream().map(k -> k.name).collect(java.util.stream.Collectors.toSet()));
	}

	@Test
	void aTableThatAnUncopiedTablePointsAtIsLeftOutTooAndTheChainFollows() {
		Set<String> tables = Set.of("users", "people", "orders", "other");
		List<ForeignKey> keys = List.of(new ForeignKey("p_u", "people", "users", "d1"), new ForeignKey("o_p", "orders", "people", "d2"));
		// people is not copied (its columns differ): users cannot be emptied; with people gone from the copy, orders is unaffected
		assertEquals(Set.of("users"), DatabaseCopyServiceImple.blockedParents(Set.of("users", "orders", "other"), keys));
		// a whole chain: leaf outside the copy blocks mid, which then blocks top
		assertEquals(Set.of("mid", "top"), DatabaseCopyServiceImple.blockedParents(Set.of("top", "mid"), List.of(new ForeignKey("l_m", "leaf", "mid", "d1"), new ForeignKey("m_t", "mid", "top", "d2"))));
		assertTrue(DatabaseCopyServiceImple.blockedParents(tables, keys).isEmpty());
	}

	@Test
	void onlyChangedTablesAreCopiedWithTheTablesBelowThemAndTheAgentTables() {
		Set<String> tables = Set.of("users", "orders", "items", "other", "wealth_stock_advisor_runs", "fresh");
		List<ForeignKey> keys = List.of(new ForeignKey("o_u", "orders", "users", "d1"), new ForeignKey("i_o", "items", "orders", "d2"));
		Map<String, String> before = Map.of("users", "1/0/0/1", "orders", "1/0/0/1", "items", "1/0/0/1", "other", "1/0/0/1", "wealth_stock_advisor_runs", "1/0/0/1");
		Map<String, String> now = new java.util.HashMap<>(before);
		now.put("fresh", "0/0/0/0");
		assertEquals(Set.of("wealth_stock_advisor_runs", "fresh"), DatabaseCopyServiceImple.tablesToCopy(tables, keys, now, before, Set.of()));
		now.put("users", "1/1/0/1");
		assertEquals(Set.of("users", "orders", "items", "wealth_stock_advisor_runs", "fresh"), DatabaseCopyServiceImple.tablesToCopy(tables, keys, now, before, Set.of()));
		assertTrue(DatabaseCopyServiceImple.tablesToCopy(tables, keys, now, before, Set.of("other")).contains("other"));
	}

	@Test
	void anAgentTableThatIsTheSameOnBothSidesIsLeftAlone() {
		Set<String> tables = Set.of("wealth_stock_advisor_runs", "wealth_stock_advisor_messages", "users");
		Map<String, String> stats = Map.of("wealth_stock_advisor_runs", "1/0/0/1", "wealth_stock_advisor_messages", "1/0/0/1", "users", "1/0/0/1");
		assertEquals(Set.of("wealth_stock_advisor_messages"), DatabaseCopyServiceImple.tablesToCopy(tables, List.of(), stats, stats, Set.of(), Set.of("wealth_stock_advisor_runs")));
		assertTrue(DatabaseCopyServiceImple.tablesToCopy(tables, List.of(), stats, stats, Set.of("wealth_stock_advisor_runs"), Set.of("wealth_stock_advisor_runs")).contains("wealth_stock_advisor_runs"));
	}

	@Test
	void aBigStampedTableThatNothingPointsAtSendsNewRowsOnly() {
		Set<String> copying = Set.of("prices", "instruments", "small", "wealth_stock_advisor_messages", "parent", "plain");
		List<ForeignKey> keys = List.of(new ForeignKey("p_i", "prices", "instruments", "d1"), new ForeignKey("c_p", "child", "parent", "d2"));
		Map<String, String> stats = Map.of("prices", "9/0/0/90000", "instruments", "1/9/0/74", "small", "1/0/0/100", "wealth_stock_advisor_messages", "1/0/0/9000", "parent", "1/0/0/9000", "plain", "1/0/0/9000");
		Set<String> stamped = Set.of("prices", "instruments", "small", "wealth_stock_advisor_messages", "parent");

		// too small, a table another one points at and a table with no audit stamp are copied whole; a big agent table nothing points at sends new rows only
		assertEquals(Set.of("prices", "wealth_stock_advisor_messages"), DatabaseCopyServiceImple.newRowsTables(copying, keys, stats, stamped, Set.of()));
		assertEquals(Set.of("wealth_stock_advisor_messages"), DatabaseCopyServiceImple.newRowsTables(copying, keys, stats, stamped, Set.of("prices")));
		assertEquals(90000, DatabaseCopyServiceImple.liveRows("9/0/0/90000"));
		assertEquals(0, DatabaseCopyServiceImple.liveRows(null));
	}

	@Test
	void newRowsAreReadByTheAuditStampAndWrittenOverTheStandbysByPrimaryKey() {
		java.util.Map<String, String> columns = new java.util.LinkedHashMap<>();
		columns.put("instrument_id", "uuid");
		columns.put("as_of", "timestamp with time zone");
		columns.put("price", "numeric(24,10)");
		columns.put("updt_dt", "timestamp with time zone");

		assertEquals("updt_dt", DatabaseCopyServiceImple.stampColumn(columns));
		assertEquals(null, DatabaseCopyServiceImple.stampColumn(Map.of("id", "uuid", "updt_dt", "date")));
		assertEquals(List.of("instrument_id", "as_of"), DatabaseCopyServiceImple.keyColumns("PRIMARY KEY (instrument_id, as_of)"));
		assertTrue(DatabaseCopyServiceImple.keyColumns("UNIQUE (instrument_id)").isEmpty());
		assertEquals("SELECT \"instrument_id\"::text, \"as_of\"::text, \"price\"::text, \"updt_dt\"::text FROM \"prices\" WHERE \"updt_dt\" > ?::timestamptz - make_interval(mins => ?)",
				DatabaseCopyServiceImple.newRowsSelect("prices", List.copyOf(columns.keySet()), "updt_dt"));
		// a row that already carries the same stamp is the same version: it is not written again
		assertEquals("INSERT INTO \"prices\" (\"instrument_id\", \"as_of\", \"price\", \"updt_dt\") VALUES (?::uuid, ?::timestamp with time zone, ?::numeric(24,10), ?::timestamp with time zone) "
				+ "ON CONFLICT (\"instrument_id\", \"as_of\") DO UPDATE SET \"price\" = EXCLUDED.\"price\", \"updt_dt\" = EXCLUDED.\"updt_dt\" WHERE \"prices\".\"updt_dt\" IS DISTINCT FROM EXCLUDED.\"updt_dt\"",
				DatabaseCopyServiceImple.newRowsUpsert("prices", columns, new DatabaseCopyServiceImple.NewRows("updt_dt", List.of("instrument_id", "as_of"))));
	}

	@Test
	void theAgentRowsAreUpsertedByIdWhenTheMainHasNoChangeTimeOrTheStandbysCopyIsNewer() {
		java.util.Map<String, String> columns = new java.util.LinkedHashMap<>();
		columns.put("id", "uuid");
		columns.put("status", "text");
		columns.put("updated_at", "timestamp with time zone");
		columns.put("updt_by", "integer");
		String[] table = { "wealth_stock_advisor_runs", "created_at", "updated_at" };

		// a row that differs only in the audit columns is left alone: the main's trigger stamps every offered row with now(), so the time test alone never stops a rewrite
		assertEquals("INSERT INTO \"wealth_stock_advisor_runs\" (\"id\", \"status\", \"updated_at\", \"updt_by\") VALUES (?::uuid, ?::text, ?::timestamp with time zone, ?::integer) ON CONFLICT (id) DO UPDATE SET "
				+ "\"status\" = EXCLUDED.\"status\", \"updated_at\" = EXCLUDED.\"updated_at\", \"updt_by\" = EXCLUDED.\"updt_by\" "
				+ "WHERE (\"wealth_stock_advisor_runs\".\"updated_at\" IS NULL OR \"wealth_stock_advisor_runs\".\"updated_at\" < EXCLUDED.\"updated_at\") "
				+ "AND (\"wealth_stock_advisor_runs\".\"status\"::text IS DISTINCT FROM EXCLUDED.\"status\"::text)",
				DatabaseCopyServiceImple.upsertSql(table, columns));
		columns.remove("updt_by");
		assertEquals("SELECT \"id\"::text, \"status\"::text, \"updated_at\"::text FROM \"wealth_stock_advisor_runs\" WHERE \"created_at\" > now() - make_interval(mins => ?) OR \"updated_at\" > now() - make_interval(mins => ?)",
				DatabaseCopyServiceImple.pullSelect(table, java.util.List.copyOf(columns.keySet())));
	}

	// The pull puts the standby's copy over the main's row, so it may only take the rows the agent itself writes: the BSS's evidence (technical figures, statements) stays out.
	@Test
	void onlyTheAgentsOwnEvidenceRowsArePulledBackSoTheBsssFreshFiguresAreNeverOverwritten() {
		String[] sources = DatabaseCopyServiceImple.AGENT_TABLES.stream().filter(t -> "wealth_stock_advisor_research_sources".equals(t[0])).findFirst().orElseThrow();

		assertEquals("SELECT \"id\"::text, \"source_type\"::text FROM \"wealth_stock_advisor_research_sources\" WHERE (\"created_at\" > now() - make_interval(mins => ?) OR \"updt_dt\" > now() - make_interval(mins => ?)) "
				+ "AND (\"run_id\" IS NOT NULL OR \"source_type\" = 'web_news')", DatabaseCopyServiceImple.pullSelect(sources, List.of("id", "source_type")));
		// every other agent table is still pulled whole
		assertTrue(DatabaseCopyServiceImple.AGENT_TABLES.stream().filter(t -> t != sources).allMatch(t -> t.length == 3));
	}

	@Test
	void pullingTheAgentRowsNeedsTheServiceKey() {
		DatabaseCopyServiceImple service = new DatabaseCopyServiceImple(mock(PostgresEndpoint.class), mock(DatabaseFailover.class), mock(com.wealth.bss.config.DatabaseCopyJobSettings.class), "the-key");
		assertEquals(BaseError.SERVICE_KEY_REJECTED, assertThrows(KarthiException.class, () -> service.pullAgent("wrong")).getMessage());
	}

	@Test
	void columnsToAddCoversNewColumnsAndRetypedOnes() {
		java.util.Map<String, String> from = new java.util.LinkedHashMap<>();
		from.put("id", "uuid");
		from.put("name", "text");
		from.put("count", "integer");
		java.util.Map<String, String> to = new java.util.LinkedHashMap<>();
		to.put("id", "uuid");
		to.put("name", "character varying(50)");
		assertEquals(List.of("name", "count"), DatabaseCopyServiceImple.columnsToAdd(from, to));
	}

	@Test
	void columnsToDropCoversRemovedColumnsAndRetypedOnes() {
		java.util.Map<String, String> from = new java.util.LinkedHashMap<>();
		from.put("id", "uuid");
		from.put("name", "character varying(50)");
		java.util.Map<String, String> to = new java.util.LinkedHashMap<>();
		to.put("id", "uuid");
		to.put("name", "text");
		to.put("legacy", "text");
		assertEquals(List.of("name", "legacy"), DatabaseCopyServiceImple.columnsToDrop(from, to));
	}

	@Test
	void unchangedColumnsNeedNeitherAddNorDrop() {
		java.util.Map<String, String> columns = new java.util.LinkedHashMap<>();
		columns.put("id", "uuid");
		columns.put("name", "text");
		assertTrue(DatabaseCopyServiceImple.columnsToAdd(columns, columns).isEmpty());
		assertTrue(DatabaseCopyServiceImple.columnsToDrop(columns, columns).isEmpty());
	}

	@Test
	void createTableSqlAddsDefaultAndNotNullFromTheMainsColumnDetails() {
		java.util.Map<String, String> columns = new java.util.LinkedHashMap<>();
		columns.put("id", "uuid");
		columns.put("name", "text");
		columns.put("note", "text");
		java.util.Map<String, DatabaseCopyServiceImple.ColumnDetail> details = new java.util.LinkedHashMap<>();
		details.put("id", new DatabaseCopyServiceImple.ColumnDetail(true, "gen_random_uuid()"));
		details.put("name", new DatabaseCopyServiceImple.ColumnDetail(true, null));
		assertEquals("CREATE TABLE \"new_table\" (\"id\" uuid DEFAULT gen_random_uuid() NOT NULL, \"name\" text NOT NULL, \"note\" text)",
				DatabaseCopyServiceImple.createTableSql("new_table", columns, details));
	}

	@Test
	void addColumnSqlNeverForcesNotNullButKeepsAMainDefault() {
		assertEquals("ALTER TABLE \"t\" ADD COLUMN \"note\" text",
				DatabaseCopyServiceImple.addColumnSql("t", "note", "text", null));
		assertEquals("ALTER TABLE \"t\" ADD COLUMN \"flag\" boolean DEFAULT false",
				DatabaseCopyServiceImple.addColumnSql("t", "flag", "boolean", new DatabaseCopyServiceImple.ColumnDetail(true, "false")));
	}

	@Test
	void dropColumnSqlQuotesTheIdentifiers() {
		assertEquals("ALTER TABLE \"t\" DROP COLUMN \"old\"", DatabaseCopyServiceImple.dropColumnSql("t", "old"));
	}
}
