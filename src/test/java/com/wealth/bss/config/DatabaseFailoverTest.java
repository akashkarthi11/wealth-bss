package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

class DatabaseFailoverTest {

	private final PostgresEndpoint postgres = mock(PostgresEndpoint.class);

	private DatabaseFailover failover(String url) {
		return new DatabaseFailover(postgres, url, "u", "p");
	}

	@Test
	void withoutAStandbyAddressNothingIsProbedOrSwitched() {
		DatabaseFailover failover = failover("");
		failover.check();
		assertFalse(failover.isConfigured());
		verify(postgres, never()).isPrimaryUp();
		verify(postgres, never()).fallbackTo(any(), any(), any());
	}

	@Test
	void theStandbyIsUsedOnlyAfterThreeMissesInARow() {
		DatabaseFailover failover = failover("jdbc:postgresql://standby/db");
		when(postgres.isPrimaryUp()).thenReturn(false, false, true, false, false, false);
		for (int i = 0; i < 5; i++) {
			failover.check();
		}
		verify(postgres, never()).fallbackTo(any(), any(), any());
		failover.check();
		verify(postgres).fallbackTo("jdbc:postgresql://standby/db", "u", "p");
	}

	@Test
	void oneHitOnTheMainDatabaseSwitchesBackFromTheStandby() {
		DatabaseFailover failover = failover("jdbc:postgresql://standby/db");
		when(postgres.isOnFallback()).thenReturn(true);
		when(postgres.isPrimaryUp()).thenReturn(false, true);
		failover.check();
		verify(postgres, never()).restorePrimary();
		failover.check();
		verify(postgres, times(1)).restorePrimary();
		assertTrue(failover.isConfigured());
	}

	@Test
	void theHostAndPortAreReadFromAJdbcAddressWithoutAnyLogin() {
		org.junit.jupiter.api.Assertions.assertEquals("ep-x.neon.tech:5432", DatabaseFailover.hostPort("jdbc:postgresql://ep-x.neon.tech/neondb?sslmode=require"));
		org.junit.jupiter.api.Assertions.assertEquals("127.0.0.1:15432", DatabaseFailover.hostPort("jdbc:postgresql://127.0.0.1:15432/wealth"));
		org.junit.jupiter.api.Assertions.assertEquals("db:6000", DatabaseFailover.hostPort("postgresql://user:secret@db:6000/x"));
		org.junit.jupiter.api.Assertions.assertEquals("", DatabaseFailover.hostPort(null));
		org.junit.jupiter.api.Assertions.assertEquals("", DatabaseFailover.hostPort("mysql://x/y"));
	}

	@Test
	void switchingTheMainDatabaseOffServesFromTheStandbyAndStaysThereUntilItIsSwitchedOn() {
		DatabaseFailover failover = failover("jdbc:postgresql://standby/db");
		assertTrue(failover.setPrimaryActive(false));
		verify(postgres).fallbackTo("jdbc:postgresql://standby/db", "u", "p");
		assertFalse(failover.isPrimaryActive());
		when(postgres.isOnFallback()).thenReturn(true);
		when(postgres.isPrimaryUp()).thenReturn(true);
		failover.check();
		verify(postgres, never()).restorePrimary();
		assertTrue(failover.setPrimaryActive(true));
		verify(postgres).restorePrimary();
		assertTrue(failover.isPrimaryActive());
	}

	@Test
	void theMainDatabaseCannotBeSwitchedOnWhileItDoesNotAnswer() {
		DatabaseFailover failover = failover("jdbc:postgresql://standby/db");
		failover.setPrimaryActive(false);
		when(postgres.isPrimaryUp()).thenReturn(false);
		assertFalse(failover.setPrimaryActive(true));
		verify(postgres, never()).restorePrimary();
		assertFalse(failover.isPrimaryActive());
	}

	@Test
	void withTheStandbyOffTheMainDatabaseIsNotProbedForASwitch() {
		DatabaseFailover failover = failover("jdbc:postgresql://standby/db");
		failover.setStandbyActive(false);
		when(postgres.isPrimaryUp()).thenReturn(false);
		for (int i = 0; i < 5; i++) {
			failover.check();
		}
		verify(postgres, never()).fallbackTo(any(), any(), any());
		assertFalse(failover.isStandbyActive());
		failover.setStandbyActive(true);
		assertTrue(failover.isStandbyActive());
	}

	@Test
	void theStandbyIsProbedWithItsOwnAddressAndSignIn() {
		DatabaseFailover failover = failover("jdbc:postgresql://standby/db");
		when(postgres.canConnect("jdbc:postgresql://standby/db", "u", "p")).thenReturn(true);
		assertTrue(failover.isStandbyUp());
		assertFalse(failover("").isStandbyUp());
	}
}
