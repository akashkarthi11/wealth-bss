package com.wealth.bss.daoimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.wealth.bss.common.model.entity.WealthRemovedUserEntity;
import com.wealth.bss.common.model.entity.WealthUserEntity;
import com.wealth.bss.daoimplement.WealthUserRemovalDaoImple.Link;
import com.wealth.bss.daoimplement.WealthUserRemovalDaoImple.Step;
import com.wealth.bss.query.QueryConstants;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// The table list and the keys below are the live database's own, read from its catalog on 2026-12-11.
class WealthUserRemovalDaoImpleTest {

	private static final String USER_ID = "3f2b8c1e-0a4d-4c55-9d0e-1b6c7a8d9e11";
	private static final String ADMIN_ID = "3f2b8c1e-0a4d-4c55-9d0e-1b6c7a8d9e10";
	private static final String OWN = " = CAST(? AS UUID)";

	private static final List<String> OWNED = List.of("wealth_account_offers", "wealth_account_splits", "wealth_accounts", "wealth_api_usage", "wealth_audit_log",
			"wealth_bill_splits", "wealth_broker_ledger", "wealth_category_rules", "wealth_category_symbols", "wealth_data_quality_acceptances", "wealth_email_imports",
			"wealth_interest_ledger", "wealth_interest_products", "wealth_interest_statements", "wealth_investment_assets", "wealth_life_answers", "wealth_life_plans",
			"wealth_market_prices", "wealth_net_worth_snapshots", "wealth_offer_uses", "wealth_payment_occurrences", "wealth_people", "wealth_person_aliases",
			"wealth_planned_bills", "wealth_positions", "wealth_price_history", "wealth_provider_api_keys", "wealth_recurring_obligations", "wealth_reward_programs",
			"wealth_sms_devices", "wealth_sms_outbox", "wealth_snapshots", "wealth_statement_figures", "wealth_stock_advisor_reports", "wealth_stock_advisor_runs",
			"wealth_stock_advisor_schedule_runs", "wealth_stock_advisor_settings", "wealth_subscriptions", "wealth_templates", "wealth_transaction_workflow",
			"wealth_transactions", "wealth_upload_screenshots", "wealth_user_connections");

	// child | child columns | parent | parent columns | rule (c delete, a or r block, n clear)
	private static final String[] KEYS = {
			// to the user's own row
			"wealth_account_offers|user_id|wealth_users|id|c", "wealth_account_splits|user_id|wealth_users|id|c", "wealth_accounts|user_id|wealth_users|id|c",
			"wealth_bank_senders|decided_by|wealth_users|id|n", "wealth_bank_senders|suggested_by|wealth_users|id|n", "wealth_bill_splits|user_id|wealth_users|id|c",
			"wealth_broker_ledger|user_id|wealth_users|id|c", "wealth_category_rules|user_id|wealth_users|id|c", "wealth_category_symbols|user_id|wealth_users|id|c",
			"wealth_connections|owner_user_id|wealth_users|id|n", "wealth_data_quality_acceptances|user_id|wealth_users|id|c", "wealth_interest_ledger|user_id|wealth_users|id|c",
			"wealth_interest_products|user_id|wealth_users|id|c", "wealth_interest_statements|user_id|wealth_users|id|c", "wealth_investment_assets|user_id|wealth_users|id|c",
			"wealth_life_answers|user_id|wealth_users|id|c", "wealth_life_plans|user_id|wealth_users|id|c", "wealth_market_prices|user_id|wealth_users|id|c",
			"wealth_offer_uses|user_id|wealth_users|id|c", "wealth_payment_occurrences|user_id|wealth_users|id|c", "wealth_people|user_id|wealth_users|id|c",
			"wealth_person_aliases|user_id|wealth_users|id|c", "wealth_planned_bills|user_id|wealth_users|id|c", "wealth_positions|user_id|wealth_users|id|c",
			"wealth_price_history|user_id|wealth_users|id|c", "wealth_provider_api_keys|user_id|wealth_users|id|c", "wealth_recurring_obligations|user_id|wealth_users|id|c",
			"wealth_reward_programs|user_id|wealth_users|id|c", "wealth_role_menus|updated_by|wealth_users|id|n", "wealth_sms_devices|user_id|wealth_users|id|c",
			"wealth_sms_outbox|user_id|wealth_users|id|c", "wealth_snapshots|user_id|wealth_users|id|c", "wealth_statement_figures|user_id|wealth_users|id|c",
			"wealth_stock_advisor_reports|user_id|wealth_users|id|c", "wealth_stock_advisor_runs|user_id|wealth_users|id|c",
			"wealth_stock_advisor_schedule_runs|user_id|wealth_users|id|c", "wealth_stock_advisor_settings|user_id|wealth_users|id|c", "wealth_subscriptions|user_id|wealth_users|id|c",
			"wealth_templates|user_id|wealth_users|id|c", "wealth_transaction_workflow|user_id|wealth_users|id|a", "wealth_transactions|user_id|wealth_users|id|c",
			"wealth_upload_screenshots|user_id|wealth_users|id|c", "wealth_user_connections|user_id|wealth_users|id|c",
			// keys that block
			"wealth_accounts|combined_card_id|wealth_accounts|id|a", "wealth_accounts|subtype_code|wealth_account_subtypes|code|a", "wealth_holdings|instrument_id|wealth_instruments|id|r",
			"wealth_interest_ledger|product_id|wealth_interest_products|id|a", "wealth_interest_ledger|source_rate_id|wealth_interest_rates|id|a",
			"wealth_interest_ledger|supersedes_id|wealth_interest_ledger|id|a", "wealth_interest_ledger|user_id,transaction_id|wealth_transactions|user_id,id|a",
			"wealth_interest_rates|product_id|wealth_interest_products|id|a", "wealth_interest_statements|product_id|wealth_interest_products|id|a",
			"wealth_menus|parent_key|wealth_menus|menu_key|a", "wealth_role_menus|role|wealth_roles|role|a", "wealth_scheduled_job_runs|job_id|wealth_scheduled_jobs|id|r",
			"wealth_sms_outbox|device_id|wealth_sms_devices|id|a", "wealth_sms_outbox|person_id|wealth_people|id|a", "wealth_transactions|user_id,account_id|wealth_accounts|user_id,id|r",
			"wealth_users|role|wealth_roles|role|a",
			// keys that delete the child with its parent
			"wealth_account_balances|account_id|wealth_accounts|id|c", "wealth_account_offers|account_id|wealth_accounts|id|c",
			"wealth_account_split_balances|split_id|wealth_account_splits|id|c", "wealth_account_split_moves|split_id|wealth_account_splits|id|c",
			"wealth_account_splits|account_id|wealth_accounts|id|c", "wealth_bill_split_shares|person_id|wealth_people|id|c", "wealth_bill_split_shares|split_id|wealth_bill_splits|id|c",
			"wealth_bond_payouts|account_id,instrument_id|wealth_holdings|account_id,instrument_id|c", "wealth_bond_repayments|instrument_id|wealth_bond_terms|instrument_id|c",
			"wealth_bond_terms|instrument_id|wealth_instruments|id|c", "wealth_common_connections|provider|wealth_connections|provider|c", "wealth_holdings|account_id|wealth_accounts|id|c",
			"wealth_instrument_prices|instrument_id|wealth_instruments|id|c", "wealth_interest_links|account_id|wealth_accounts|id|c",
			"wealth_interest_links|product_id|wealth_interest_products|id|c", "wealth_investment_assets|user_id,position_id|wealth_positions|user_id,id|c",
			"wealth_job_queue|job_id|wealth_scheduled_jobs|id|c", "wealth_job_queue|job_run_id|wealth_scheduled_job_runs|id|c", "wealth_lend_comments|entry_id|wealth_person_entries|id|c",
			"wealth_lend_comments|person_id|wealth_people|id|c", "wealth_lend_comments|share_id|wealth_bill_split_shares|id|c", "wealth_lend_requests|person_id|wealth_people|id|c",
			"wealth_market_prices|user_id,asset_id|wealth_investment_assets|user_id,id|c", "wealth_payment_occurrences|user_id,obligation_id|wealth_recurring_obligations|user_id,id|c",
			"wealth_person_aliases|person_id|wealth_people|id|c", "wealth_person_entries|person_id|wealth_people|id|c", "wealth_person_rollups|person_id|wealth_people|id|c",
			"wealth_price_history|user_id,asset_id|wealth_investment_assets|user_id,id|c", "wealth_reward_balances|program_id|wealth_reward_programs|id|c",
			"wealth_reward_events|program_id|wealth_reward_programs|id|c", "wealth_stock_advisor_agent_outputs|run_id|wealth_stock_advisor_runs|id|c",
			"wealth_stock_advisor_bull_bear_cases|run_id|wealth_stock_advisor_runs|id|c", "wealth_stock_advisor_evaluations|prediction_id|wealth_stock_advisor_predictions|id|c",
			"wealth_stock_advisor_messages|run_id|wealth_stock_advisor_runs|id|c", "wealth_stock_advisor_predictions|run_id|wealth_stock_advisor_runs|id|c",
			"wealth_stock_advisor_research_sources|run_id|wealth_stock_advisor_runs|id|c", "wealth_stock_advisor_run_jobs|run_id|wealth_stock_advisor_runs|id|c",
			"wealth_user_connections|provider|wealth_connections|provider|c",
			// keys that only clear a column
			"wealth_account_balances|source_snapshot_id|wealth_snapshots|id|n", "wealth_bill_splits|transaction_id|wealth_transactions|id|n",
			"wealth_subscriptions|user_id,obligation_id|wealth_recurring_obligations|user_id,id|n", "wealth_recurring_obligations|user_id,subscription_id|wealth_subscriptions|user_id,id|n" };

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static List<Link> links(String... keys) {
		List<Link> result = new ArrayList<>();
		for (String key : keys) {
			String[] part = key.split("\\|");
			result.add(new Link(part[0], part[2], part[4], part[1], part[3]));
		}
		return result;
	}

	private static List<String> tables(List<Step> steps) {
		return steps.stream().map(step -> step.table).toList();
	}

	private static String filterOf(List<Step> steps, String table) {
		return steps.stream().filter(step -> step.table.equals(table)).findFirst().orElseThrow().filter;
	}

	@Test
	void everyTableWithTheUsersRowsIsInThePlanAndSharedOrKeptTablesAreNot() {
		List<String> plan = tables(WealthUserRemovalDaoImple.plan(OWNED, links(KEYS)));
		for (String table : OWNED) {
			assertEquals(!table.equals("wealth_audit_log"), plan.contains(table), table);
		}
		for (String below : List.of("wealth_account_balances", "wealth_account_split_balances", "wealth_account_split_moves", "wealth_bill_split_shares", "wealth_bond_payouts",
				"wealth_holdings", "wealth_interest_links", "wealth_interest_rates", "wealth_lend_comments", "wealth_lend_requests", "wealth_person_entries", "wealth_person_rollups",
				"wealth_reward_balances", "wealth_reward_events", "wealth_stock_advisor_agent_outputs", "wealth_stock_advisor_bull_bear_cases", "wealth_stock_advisor_evaluations",
				"wealth_stock_advisor_messages", "wealth_stock_advisor_predictions", "wealth_stock_advisor_research_sources", "wealth_stock_advisor_run_jobs")) {
			assertTrue(plan.contains(below), below + " has no user_id and is reached through its parent");
		}
		for (String shared : List.of("wealth_instruments", "wealth_instrument_prices", "wealth_bond_terms", "wealth_bond_repayments", "wealth_connections", "wealth_common_connections",
				"wealth_roles", "wealth_role_menus", "wealth_menus", "wealth_scheduled_jobs", "wealth_scheduled_job_runs", "wealth_job_queue", "wealth_account_subtypes",
				"wealth_bank_senders", "wealth_removed_users", "wealth_removed_user_data")) {
			assertFalse(plan.contains(shared), shared + " is not the user's");
		}
		assertEquals("wealth_users", plan.get(plan.size() - 1), "the user's own row goes last");
		assertEquals(plan.size(), plan.stream().distinct().count(), "each table once");
	}

	@Test
	void aChildIsDeletedBeforeItsParentSoNoKeyBlocksAndNoRowIsMissed() {
		List<String> plan = tables(WealthUserRemovalDaoImple.plan(OWNED, links(KEYS)));
		for (Link link : links(KEYS)) {
			boolean ordered = List.of("c", "a", "r").contains(link.rule) && !link.child.equals(link.parent) && plan.contains(link.child) && plan.contains(link.parent);
			if (ordered) {
				assertTrue(plan.indexOf(link.child) < plan.indexOf(link.parent), link.child + " before " + link.parent);
			}
		}
		// The keys that would refuse a plain delete of the user: each child goes first.
		assertTrue(plan.indexOf("wealth_transactions") < plan.indexOf("wealth_accounts"));
		assertTrue(plan.indexOf("wealth_interest_ledger") < plan.indexOf("wealth_transactions"));
		assertTrue(plan.indexOf("wealth_interest_ledger") < plan.indexOf("wealth_interest_rates"));
		assertTrue(plan.indexOf("wealth_interest_rates") < plan.indexOf("wealth_interest_products"));
		assertTrue(plan.indexOf("wealth_sms_outbox") < plan.indexOf("wealth_sms_devices"));
		assertTrue(plan.indexOf("wealth_sms_outbox") < plan.indexOf("wealth_people"));
	}

	@Test
	void aTableWithUserIdIsFilteredByItAndAnyOtherByItsParentsRows() {
		List<Step> steps = WealthUserRemovalDaoImple.plan(OWNED, links(KEYS));
		assertEquals("wealth_accounts.user_id" + OWN, filterOf(steps, "wealth_accounts"));
		assertEquals("wealth_account_offers.user_id" + OWN, filterOf(steps, "wealth_account_offers"), "its own rows only, though it also points at an account");
		assertEquals("wealth_users.id" + OWN, filterOf(steps, "wealth_users"));
		String accounts = "(SELECT wealth_accounts.id FROM wealth_accounts WHERE wealth_accounts.user_id" + OWN + ")";
		assertEquals("(wealth_holdings.account_id) IN " + accounts, filterOf(steps, "wealth_holdings"));
		assertEquals("(wealth_bond_payouts.account_id, wealth_bond_payouts.instrument_id) IN (SELECT wealth_holdings.account_id, wealth_holdings.instrument_id FROM wealth_holdings "
				+ "WHERE (wealth_holdings.account_id) IN " + accounts + ")", filterOf(steps, "wealth_bond_payouts"));
		assertEquals("(wealth_interest_rates.product_id) IN (SELECT wealth_interest_products.id FROM wealth_interest_products WHERE wealth_interest_products.user_id" + OWN + ")",
				filterOf(steps, "wealth_interest_rates"));
		String people = "(SELECT wealth_people.id FROM wealth_people WHERE wealth_people.user_id" + OWN + ")";
		String comments = filterOf(steps, "wealth_lend_comments");
		assertTrue(comments.startsWith("(") && comments.endsWith(")") && comments.contains(" OR "), "three parents, any of them");
		assertTrue(comments.contains("(wealth_lend_comments.person_id) IN " + people));
		assertTrue(comments.contains("(wealth_lend_comments.entry_id) IN (SELECT wealth_person_entries.id FROM wealth_person_entries WHERE (wealth_person_entries.person_id) IN " + people + ")"));
		assertEquals(4, comments.chars().filter(letter -> letter == '?').count(), "one user id for each path: person, entry, and a share by its person and by its split");
	}

	@Test
	void tablesThatHoldKeysAndTokensAreDeletedWithoutACopy() {
		for (Step step : WealthUserRemovalDaoImple.plan(OWNED, links(KEYS))) {
			assertEquals(!List.of("wealth_provider_api_keys", "wealth_user_connections", "wealth_sms_devices").contains(step.table), step.copied, step.table);
		}
	}

	@Test
	void aTableWhoseUserColumnIsOnlyClearedKeepsItsRows() {
		List<String> owned = new ArrayList<>(OWNED);
		owned.add("wealth_notes");
		List<Link> all = links(KEYS);
		all.addAll(links("wealth_notes|user_id|wealth_users|id|n"));
		assertFalse(tables(WealthUserRemovalDaoImple.plan(owned, all)).contains("wealth_notes"));
	}

	@Test
	void keysThatBlockEachOtherInALoopOrANameThatIsNotPlainStopTheRemoval() {
		List<Link> loop = links("wealth_a|user_id|wealth_users|id|c", "wealth_b|user_id|wealth_users|id|c", "wealth_a|b_id|wealth_b|id|a", "wealth_b|a_id|wealth_a|id|a");
		assertThrows(IllegalStateException.class, () -> WealthUserRemovalDaoImple.plan(List.of("wealth_a", "wealth_b"), loop));
		assertThrows(IllegalStateException.class, () -> WealthUserRemovalDaoImple.plan(List.of("wealth_a; drop table wealth_users"), List.of()));
		assertThrows(IllegalStateException.class, () -> WealthUserRemovalDaoImple.plan(List.of("wealth_a"), links("wealth_c|a_id) or (1=1|wealth_a|id|c")));
	}

	@Test
	void theUserIdIsGivenOnceForEachMarkInTheFilter() {
		assertEquals(Arrays.asList("r1", "wealth_x", USER_ID, USER_ID), Arrays.asList(WealthUserRemovalDaoImple.arguments("a = ? OR b = ?", USER_ID, "r1", "wealth_x")));
		assertEquals(List.of(USER_ID), Arrays.asList(WealthUserRemovalDaoImple.arguments("a = ?", USER_ID)));
	}

	private final Connection connection = mock(Connection.class);
	// A statement starting with this is refused, as the database would refuse it.
	private String refused;

	// Answers by statement and keeps every statement in the order it ran. Its connection is the one the removal's transaction opens.
	private JdbcTemplate database(List<String> ran, List<Object[]> values, boolean userExists) throws SQLException {
		DataSource source = mock(DataSource.class);
		when(source.getConnection()).thenReturn(connection);
		when(connection.getAutoCommit()).thenReturn(true);
		return mock(JdbcTemplate.class, call -> {
			if ("getDataSource".equals(call.getMethod().getName())) {
				return source;
			}
			if (call.getArguments().length == 0 || !(call.getArgument(0) instanceof String)) {
				return null;
			}
			String sql = call.getArgument(0);
			ran.add(sql);
			values.add(call.getArguments());
			if (refused != null && sql.startsWith(refused)) {
				throw new IllegalStateException("refused");
			}
			if (sql.equals(QueryConstants.FIND_USER_FOR_REMOVAL)) {
				WealthUserEntity user = new WealthUserEntity();
				user.setId(USER_ID);
				user.setEmail("b@example.com");
				user.setRole("user");
				return userExists ? List.of(user) : List.of();
			}
			if (sql.equals(QueryConstants.FIND_USER_OWNED_TABLES)) {
				return OWNED;
			}
			if (sql.equals(QueryConstants.FIND_DELETE_LINKS)) {
				return links(KEYS);
			}
			if (sql.equals(QueryConstants.INSERT_REMOVED_USER)) {
				return "removal-1";
			}
			if (sql.equals(QueryConstants.UPDATE_REMOVED_USER_COUNTS)) {
				WealthRemovedUserEntity saved = new WealthRemovedUserEntity();
				saved.setEmail("b@example.com");
				saved.setTableCount((Integer) call.getArgument(2));
				saved.setRowCount((Long) call.getArgument(3));
				return List.of(saved);
			}
			if (sql.startsWith("DELETE FROM wealth_transactions ")) {
				return 5;
			}
			if (sql.startsWith("DELETE FROM wealth_accounts ") || sql.startsWith("DELETE FROM wealth_users ")) {
				return sql.contains("wealth_users") ? 1 : 2;
			}
			return sql.startsWith("DELETE") || sql.startsWith("INSERT") ? 0 : "set";
		});
	}

	@Test
	void everyCopyIsTakenBeforeTheFirstDeleteAndTheCountsLeaveOutTheUsersOwnRow() throws SQLException {
		RequestHeaderUtil.setUserId(ADMIN_ID);
		List<String> ran = new ArrayList<>();
		List<Object[]> values = new ArrayList<>();
		WealthRemovedUserEntity request = new WealthRemovedUserEntity();
		request.setRemovedUser(USER_ID);
		request.setRemovedBy(ADMIN_ID);

		WealthRemovedUserEntity saved = new WealthUserRemovalDaoImple(database(ran, values, true)).remove(request);

		assertEquals(2, saved.getTableCount(), "transactions and accounts had rows");
		assertEquals(7L, saved.getRowCount(), "5 transactions and 2 accounts; the user's own row is not counted");
		int lastCopy = -1;
		int firstDelete = -1;
		for (int i = 0; i < ran.size(); i++) {
			if (ran.get(i).startsWith("INSERT INTO WEALTH_REMOVED_USER_DATA")) {
				lastCopy = i;
			}
			if (firstDelete < 0 && ran.get(i).startsWith("DELETE FROM")) {
				firstDelete = i;
			}
		}
		assertTrue(lastCopy > 0 && lastCopy < firstDelete, "copies first, then deletes");
		assertEquals("DELETE FROM wealth_users WHERE wealth_users.id" + OWN, ran.get(ran.size() - 2), "the user's row is the last delete");
		assertTrue(ran.stream().anyMatch(sql -> sql.contains("JSONB_AGG(TO_JSONB(wealth_users) - 'password_hash') FROM wealth_users")), "the password hash is never copied");
		assertTrue(ran.stream().noneMatch(sql -> sql.startsWith("INSERT INTO WEALTH_REMOVED_USER_DATA") && sql.contains("FROM wealth_provider_api_keys ")), "keys are not copied");
		assertTrue(ran.stream().anyMatch(sql -> sql.startsWith("DELETE FROM wealth_provider_api_keys ")), "but they are deleted");
		assertTrue(ran.stream().noneMatch(sql -> sql.contains("wealth_audit_log")), "the audit log is left alone");
		int holdings = ran.indexOf("DELETE FROM wealth_holdings WHERE (wealth_holdings.account_id) IN (SELECT wealth_accounts.id FROM wealth_accounts WHERE wealth_accounts.user_id" + OWN + ")");
		assertTrue(holdings > 0, "a table below accounts is deleted by its account");
		assertEquals(List.of(holdingsSql(ran, holdings), USER_ID), Arrays.asList(values.get(holdings)), "with the user id as its only value");
		verify(connection).setAutoCommit(false);
		verify(connection).commit();
		verify(connection, never()).rollback();
	}

	@Test
	void aRefusedDeleteUndoesTheWholeRemoval() throws SQLException {
		RequestHeaderUtil.setUserId(ADMIN_ID);
		List<String> ran = new ArrayList<>();
		WealthRemovedUserEntity request = new WealthRemovedUserEntity();
		request.setRemovedUser(USER_ID);
		request.setRemovedBy(ADMIN_ID);
		refused = "DELETE FROM wealth_accounts ";
		WealthUserRemovalDaoImple dao = new WealthUserRemovalDaoImple(database(ran, new ArrayList<>(), true));

		assertThrows(IllegalStateException.class, () -> dao.remove(request));

		assertTrue(ran.stream().anyMatch(sql -> sql.startsWith("DELETE FROM wealth_transactions ")), "rows were already deleted when it failed");
		assertTrue(ran.stream().noneMatch(sql -> sql.startsWith("DELETE FROM wealth_users ")), "it stopped there");
		verify(connection).setAutoCommit(false);
		verify(connection).rollback();
		verify(connection, never()).commit();
	}

	private static String holdingsSql(List<String> ran, int index) {
		return ran.get(index);
	}

	@Test
	void anUnknownUserRemovesNothing() throws SQLException {
		RequestHeaderUtil.setUserId(ADMIN_ID);
		List<String> ran = new ArrayList<>();
		WealthRemovedUserEntity request = new WealthRemovedUserEntity();
		request.setRemovedUser(USER_ID);

		assertNull(new WealthUserRemovalDaoImple(database(ran, new ArrayList<>(), false)).remove(request));

		assertTrue(ran.stream().noneMatch(sql -> sql.startsWith("DELETE") || sql.startsWith("INSERT")));
	}
}
