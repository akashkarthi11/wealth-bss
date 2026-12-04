package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.config.InterestEngine;
import com.wealth.bss.config.InterestJobSettings;
import com.wealth.bss.nexus.service.IfApiUsageService;
import com.wealth.bss.nexus.service.IfNexusCacheService;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfInterestAccrualService;
import com.wealth.bss.serviceinterface.IfInterestAccrualService.Outcome;
import com.wealth.bss.serviceinterface.IfInterestRateService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;

class InterestJobServiceImpleTest {

	private static final String KEY = "the-service-key";
	private static final String ONE = "11111111-1111-1111-1111-111111111111";
	private static final String TWO = "22222222-2222-2222-2222-222222222222";

	private IfInterestAccrualService accrual;
	private IfNexusCacheService lock;
	private IfNexusReadService read;
	private IfApiUsageService usage;
	private boolean[] result;

	@BeforeEach
	void setUp() {
		accrual = mock(IfInterestAccrualService.class);
		lock = mock(IfNexusCacheService.class);
		read = mock(IfNexusReadService.class);
		usage = mock(IfApiUsageService.class);
		result = new boolean[1];
		org.mockito.Mockito.doAnswer(i -> {
			result[0] = ((BooleanSupplier) i.getArgument(1)).getAsBoolean();
			return null;
		}).when(usage).runJob(any(), any());
		when(lock.tryLock(anyString(), any(Duration.class))).thenReturn(true);
		when(accrual.userIds()).thenReturn(List.of(ONE, TWO));
		when(accrual.accrue(anyString())).thenReturn(List.of(new Outcome("a", "calculated", 1, 1, 0, BigDecimal.ONE)));
	}

	// India time: 01:59 is before the start (02:00), 02:00 is the start.
	private InterestJobServiceImple job(String istTime, String key) {
		return job(istTime, key, new InterestJobSettings());
	}

	private InterestJobServiceImple job(String istTime, String key, InterestJobSettings settings) {
		Clock clock = Clock.fixed(Instant.parse("2026-12-01T" + istTime + ":00Z").minusSeconds(19800), InterestEngine.IST);
		return new InterestJobServiceImple(accrual, lock, read, usage, settings, key, clock, Runnable::run);
	}

	@Test
	void theServiceKeyIsRequired() {
		assertEquals(BaseError.SERVICE_KEY_REJECTED, assertThrows(KarthiException.class, () -> job("02:00", KEY).runDue(null)).getMessage());
		assertEquals(BaseError.SERVICE_KEY_REJECTED, assertThrows(KarthiException.class, () -> job("02:00", KEY).runDue("another-key")).getMessage());
		assertEquals(BaseError.SERVICE_KEY_REJECTED, assertThrows(KarthiException.class, () -> job("02:00", "").runDue("")).getMessage());
		verify(accrual, never()).accrue(anyString());
	}

	@Test
	void nothingRunsBeforeTwo() {
		assertEquals(0, job("01:59", KEY).runDue(KEY));
		assertEquals(0, job("01:30", KEY).runDue(KEY));
		verify(lock, never()).tryLock(anyString(), any(Duration.class));
		verify(accrual, never()).accrue(anyString());
	}

	@Test
	void aSwitchedOffJobDoesNotRunAndDoesNotTakeTheLock() {
		InterestJobSettings settings = new InterestJobSettings();
		settings.set(new InterestJobSettings.Values(false, 2, 0));
		assertEquals(0, job("05:00", KEY, settings).runDue(KEY));
		verify(lock, never()).tryLock(anyString(), any(Duration.class));
		verify(accrual, never()).accrue(anyString());
	}

	@Test
	void theSavedStartTimeIsUsedAndTheLastRunIsRecorded() {
		InterestJobSettings settings = new InterestJobSettings();
		settings.set(new InterestJobSettings.Values(true, 3, 30));
		assertEquals(0, job("03:29", KEY, settings).runDue(KEY));
		verify(accrual, never()).accrue(anyString());
		assertEquals(1, job("03:30", KEY, settings).runDue(KEY));
		verify(accrual).accrue(ONE);
		assertEquals("2 users, 2 rows written.", settings.lastNote());
		assertEquals(Instant.parse("2026-12-01T03:30:00Z").minusSeconds(19800), settings.lastRunAt());
	}

	@Test
	void theRunTakesTheDaysLockAndAccruesEveryUser() {
		assertEquals(1, job("02:00", KEY).runDue(KEY));
		verify(lock).tryLock(eq("wealth:interest-job:2026-12-01"), any(Duration.class));
		verify(accrual).accrue(ONE);
		verify(accrual).accrue(TWO);
		verify(read).evict("accounts-overview", ONE);
		verify(read).evict("transactions", TWO);
		verify(usage).runJob(eq("interest-accrual"), any(BooleanSupplier.class));
		assertEquals(true, result[0]);
	}

	@Test
	void aDayAlreadyTakenIsNotRunAgain() {
		when(lock.tryLock(anyString(), any(Duration.class))).thenReturn(false);
		assertEquals(0, job("03:00", KEY).runDue(KEY));
		verify(accrual, never()).accrue(anyString());
	}

	@Test
	void aFailingUserOrAccountMarksTheRunPartlyFailedButTheOthersStillRun() {
		doThrow(new IllegalStateException("db")).when(accrual).accrue(ONE);
		job("02:00", KEY).runDue(KEY);
		verify(accrual).accrue(TWO);
		assertEquals(false, result[0]);
		org.mockito.Mockito.reset(accrual);
		when(accrual.userIds()).thenReturn(List.of(ONE));
		when(accrual.accrue(ONE)).thenReturn(List.of(new Outcome("a", "failed", 0, 0, 0, BigDecimal.ZERO)));
		job("02:00", KEY).runDue(KEY);
		assertEquals(false, result[0]);
	}

	@Test
	void theBankRatesAreBroughtUpToDateBeforeTheInterestIsWorkedOutAndTheNoteSaysWhatChanged() {
		IfInterestRateService rates = mock(IfInterestRateService.class);
		when(rates.refresh()).thenReturn("Bank rates: 2 pages read, 1 changed, 1 account set up, 0 account rates updated.");
		InterestJobSettings settings = new InterestJobSettings();
		InterestJobServiceImple job = job("02:00", KEY, settings);
		job.setRates(rates);

		assertEquals(1, job.runDue(KEY));

		org.mockito.InOrder order = org.mockito.Mockito.inOrder(rates, accrual);
		order.verify(rates).refresh();
		order.verify(accrual).userIds();
		order.verify(accrual).accrue(ONE);
		assertEquals("2 users, 2 rows written. Bank rates: 2 pages read, 1 changed, 1 account set up, 0 account rates updated.", settings.lastNote());
		assertEquals(true, result[0]);
	}

	@Test
	void aBankRateStepThatStopsNeverStopsTheInterest() {
		IfInterestRateService rates = mock(IfInterestRateService.class);
		when(rates.refresh()).thenThrow(new IllegalStateException("the table is missing"));
		InterestJobSettings settings = new InterestJobSettings();
		InterestJobServiceImple job = job("02:00", KEY, settings);
		job.setRates(rates);

		assertEquals(1, job.runDue(KEY));

		verify(accrual).accrue(ONE);
		verify(accrual).accrue(TWO);
		assertEquals("2 users, 2 rows written. Bank rates: the check stopped before it finished.", settings.lastNote());
		assertEquals(true, result[0], "the interest itself ran clean");
	}
}
