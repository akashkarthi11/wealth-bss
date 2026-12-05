package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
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
	void theAgentRowsAreUpsertedByIdWhenTheMainHasNoChangeTimeOrTheStandbysCopyIsNewer() {
		java.util.Map<String, String> columns = new java.util.LinkedHashMap<>();
		columns.put("id", "uuid");
		columns.put("status", "text");
		columns.put("updated_at", "timestamp with time zone");
		String[] table = { "wealth_stock_advisor_runs", "created_at", "updated_at" };

		assertEquals("INSERT INTO \"wealth_stock_advisor_runs\" (\"id\", \"status\", \"updated_at\") VALUES (?::uuid, ?::text, ?::timestamp with time zone) ON CONFLICT (id) DO UPDATE SET "
				+ "\"status\" = EXCLUDED.\"status\", \"updated_at\" = EXCLUDED.\"updated_at\" WHERE \"wealth_stock_advisor_runs\".\"updated_at\" IS NULL OR \"wealth_stock_advisor_runs\".\"updated_at\" < EXCLUDED.\"updated_at\"",
				DatabaseCopyServiceImple.upsertSql(table, columns));
		assertEquals("SELECT \"id\"::text, \"status\"::text, \"updated_at\"::text FROM \"wealth_stock_advisor_runs\" WHERE \"created_at\" > now() - make_interval(mins => ?) OR \"updated_at\" > now() - make_interval(mins => ?)",
				DatabaseCopyServiceImple.pullSelect(table, java.util.List.copyOf(columns.keySet())));
	}

	@Test
	void pullingTheAgentRowsNeedsTheServiceKey() {
		DatabaseCopyServiceImple service = new DatabaseCopyServiceImple(mock(PostgresEndpoint.class), mock(DatabaseFailover.class), mock(com.wealth.bss.config.DatabaseCopyJobSettings.class), "the-key");
		assertEquals(BaseError.SERVICE_KEY_REJECTED, assertThrows(KarthiException.class, () -> service.pullAgent("wrong")).getMessage());
	}
}
