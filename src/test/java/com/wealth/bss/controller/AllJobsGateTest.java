package com.wealth.bss.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

import com.wealth.bss.config.AllJobsSwitch;
import com.wealth.bss.serviceinterface.IfBrokerSyncService;
import com.wealth.bss.serviceinterface.IfDatabaseCopyService;
import com.wealth.bss.serviceinterface.IfDiscover2JobService;
import com.wealth.bss.serviceinterface.IfGmailSyncService;
import com.wealth.bss.serviceinterface.IfInterestJobService;
import com.wealth.bss.serviceinterface.IfOrderBlockJobService;
import com.wealth.bss.serviceinterface.IfStockEvidenceJobService;
import com.wealth.common.generic.ApiResponseTemplate;

class AllJobsGateTest {

	private final ApiResponseTemplate template = new ApiResponseTemplate();

	private static AllJobsSwitch off() {
		AllJobsSwitch gate = new AllJobsSwitch();
		gate.set(false);
		return gate;
	}

	@Test
	void withTheOverallSwitchOffNoJobEndpointStartsAnything() {
		IfBrokerSyncService broker = mock(IfBrokerSyncService.class);
		IfGmailSyncService gmail = mock(IfGmailSyncService.class);
		IfStockEvidenceJobService evidence = mock(IfStockEvidenceJobService.class);
		IfInterestJobService interest = mock(IfInterestJobService.class);
		IfDiscover2JobService discover2 = mock(IfDiscover2JobService.class);
		IfOrderBlockJobService blocks = mock(IfOrderBlockJobService.class);
		IfDatabaseCopyService copy = mock(IfDatabaseCopyService.class);
		AllJobsSwitch gate = off();

		new InternalBrokerController(broker, template, gate).syncDue("k");
		new InternalGmailController(gmail, template, gate).syncDue("k");
		new InternalEvidenceController(evidence, template, gate).runDue("k");
		new InternalInterestController(interest, template, gate).runDue("k");
		new InternalDiscover2Controller(discover2, template, gate).runDue("k");
		new InternalOrderBlockController(blocks, template, gate).runDue("k");
		InternalDatabaseController database = new InternalDatabaseController(copy, template, gate);
		database.copy("k");
		database.pullAgent("k");

		verify(broker, never()).syncDue(any());
		verify(gmail, never()).startDue(any());
		verify(evidence, never()).runDue(any());
		verify(interest, never()).runDue(any());
		verify(discover2, never()).runDue(any());
		verify(blocks, never()).runDue(any());
		verify(copy, never()).run(any());
		verify(copy, never()).pullAgent(any());
	}

	@Test
	void withTheOverallSwitchOnTheJobRuns() {
		IfInterestJobService interest = mock(IfInterestJobService.class);
		when(interest.runDue("k")).thenReturn(1);
		new InternalInterestController(interest, template, new AllJobsSwitch()).runDue("k");
		verify(interest).runDue("k");
	}
}
