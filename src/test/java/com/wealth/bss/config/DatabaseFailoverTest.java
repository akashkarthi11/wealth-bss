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
}
