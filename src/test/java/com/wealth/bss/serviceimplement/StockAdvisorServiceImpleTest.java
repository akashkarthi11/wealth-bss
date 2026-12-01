package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthAdvisorDao;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.entity.WealthAdvisorMessageEntity;
import com.wealth.bss.common.model.entity.WealthAdvisorStockEntity;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.config.AiAgentClient;
import com.wealth.bss.config.AiAgentClient.AgentFailure;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.advisor.AdvisorListDto;
import com.wealth.common.model.dto.advisor.AdvisorRequestDto;
import com.wealth.common.model.dto.advisor.AdvisorRunDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class StockAdvisorServiceImpleTest {

	private static final String USER = "11111111-1111-1111-1111-111111111111";
	private static final String RUN = "22222222-2222-2222-2222-222222222222";
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private IfRequestContextService context;
	private IfWealthAdvisorDao advisor;
	private IfWealthConnectionDao connections;
	private SettingsCipher cipher;
	private AiAgentClient agent;
	private final List<Runnable> queued = new ArrayList<>();
	private final List<Long> waits = new ArrayList<>();
	private StockAdvisorServiceImple service;

	@BeforeEach
	void setUp() {
		context = mock(IfRequestContextService.class);
		advisor = mock(IfWealthAdvisorDao.class);
		connections = mock(IfWealthConnectionDao.class);
		cipher = mock(SettingsCipher.class);
		agent = mock(AiAgentClient.class);
		Executor holdBack = queued::add;
		service = new StockAdvisorServiceImple(context, advisor, connections, cipher, agent, holdBack, waits::add);
		RequestHeaderUtil.setUserId(USER);
		when(cipher.decrypt("enc")).thenReturn("agent-secret");
		when(advisor.findHolder(anyString(), anyString())).thenReturn(USER);
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private void agentOn() {
		WealthConnectionEntity row = new WealthConnectionEntity();
		row.setProvider("ai-agent");
		row.setBaseUrl("https://ai-agent.test");
		row.setEnabled(true);
		row.setCredentialEnc("enc");
		when(connections.findAll()).thenReturn(List.of(row));
	}

	private static JsonNode json(String text) {
		try {
			return MAPPER.readTree(text);
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private static WealthAdvisorStockEntity row(String symbol, String runId, String status, Integer step, String decision) {
		WealthAdvisorStockEntity entity = new WealthAdvisorStockEntity();
		entity.setSymbol(symbol);
		entity.setCompany(symbol + " Limited");
		entity.setRunId(runId);
		entity.setStatus(status);
		entity.setStep(step);
		entity.setDecision(decision);
		entity.setSummary(decision == null ? null : "Decision: " + decision);
		entity.setRunAt(Timestamp.from(Instant.parse("2026-11-30T10:00:00Z")));
		return entity;
	}

	@Test
	void theListShowsTheHeldStocksWithTheirNewestRunAndWhetherTheAgentIsOn() {
		when(advisor.findStocks()).thenReturn(List.of(row("HAL", RUN, "completed", 9, "HOLD"), row("BEL", null, null, null, null)));

		AdvisorListDto off = service.list();
		assertFalse(off.isAgentReady());

		agentOn();
		AdvisorListDto on = service.list();
		assertTrue(on.isAgentReady());
		assertEquals(2, on.getStocks().size());
		assertEquals("HAL", on.getStocks().get(0).getSymbol());
		assertEquals("HOLD", on.getStocks().get(0).getDecision());
		assertEquals(9, on.getStocks().get(0).getStep());
		assertEquals(27, on.getStocks().get(0).getTotalSteps());
		assertNull(on.getStocks().get(1).getStatus());
		assertEquals(0, on.getStocks().get(1).getStep());
	}

	@Test
	void aRunNeedsAHeldSymbolAndAnAgentThatIsOn() {
		assertEquals("Choose one of the listed stocks.", service.run(request("HAL'; --", null)).getNote());
		assertEquals("Choose one of the listed stocks.", service.run(null).getNote());
		assertTrue(service.run(request("HAL", null)).getNote().startsWith("The AI agent is not set up"));
		verify(agent, never()).run(anyString(), anyString(), anyString(), anyString());
	}

	@Test
	void theAgentsRefusalsBecomeNotesNotErrors() {
		agentOn();
		when(agent.run(anyString(), anyString(), anyString(), eq("BEL"))).thenThrow(new AgentFailure("NOT_HELD", 0));
		when(agent.run(anyString(), anyString(), anyString(), eq("HAL"))).thenThrow(new AgentFailure("UNAUTHORIZED", 0));
		when(agent.run(anyString(), anyString(), anyString(), eq("ITC"))).thenThrow(new AgentFailure("UNREACHABLE", 0));

		assertEquals("Nobody holds that stock now.", service.run(request("bel", null)).getNote());
		assertTrue(service.run(request("HAL", null)).getNote().contains("refused the key"));
		assertTrue(service.run(request("ITC", null)).getNote().contains("could not be reached"));
		assertTrue(queued.isEmpty());
	}

	@Test
	void startingARunAsksTheAgentForTheUserAndTheStockAndAdvancesItInTheBackgroundUntilItEnds() {
		agentOn();
		when(agent.run("https://ai-agent.test", "agent-secret", USER, "HAL")).thenReturn(json("{\"ok\":true,\"runId\":\"" + RUN + "\",\"created\":true,\"status\":\"queued\",\"nextStep\":0}"));
		when(advisor.findRun(RUN)).thenReturn(row("HAL", RUN, "queued", 0, null));
		when(agent.advance("https://ai-agent.test", "agent-secret", RUN)).thenReturn(json("{\"ok\":true,\"status\":\"running\",\"step\":0,\"nextStep\":1,\"retryAfterMs\":13000}"),
				json("{\"ok\":true,\"status\":\"running\",\"waiting\":true,\"retryAfterMs\":4000}"), json("{\"ok\":true,\"status\":\"completed\",\"done\":true,\"decision\":\"HOLD\"}"));

		AdvisorRunDto started = service.run(request("hal", null));

		assertEquals(RUN, started.getRunId());
		assertEquals("queued", started.getStatus());
		assertTrue(started.isRunning());
		assertEquals(1, queued.size());
		verify(agent, never()).advance(anyString(), anyString(), anyString());

		queued.get(0).run();

		verify(agent, times(3)).advance("https://ai-agent.test", "agent-secret", RUN);
		assertEquals(List.of(13000L, 4000L), waits);
	}

	@Test
	void aRunThatIsAlreadyBeingAdvancedOrAlreadyCompletedStartsNoSecondDriver() {
		agentOn();
		when(agent.run(anyString(), anyString(), anyString(), anyString())).thenReturn(json("{\"ok\":true,\"runId\":\"" + RUN + "\",\"status\":\"running\",\"nextStep\":3}"));
		service.run(request("HAL", null));
		service.run(request("HAL", null));
		assertEquals(1, queued.size(), "the second press finds it already running");
		when(agent.advance(anyString(), anyString(), anyString())).thenReturn(json("{\"ok\":true,\"status\":\"completed\",\"done\":true}"));

		queued.get(0).run();
		queued.clear();
		when(agent.run(anyString(), anyString(), anyString(), anyString())).thenReturn(json("{\"ok\":true,\"runId\":\"" + RUN + "\",\"status\":\"completed\",\"nextStep\":9}"));
		service.run(request("HAL", null));
		assertTrue(queued.isEmpty());
	}

	@Test
	void aBusyModelWaitsAndTriesAgainButAFailedRunOrAWrongKeyEndsThePass() {
		agentOn();
		when(agent.run(anyString(), anyString(), anyString(), anyString())).thenReturn(json("{\"ok\":true,\"runId\":\"" + RUN + "\",\"status\":\"running\",\"nextStep\":2}"));
		when(agent.advance(anyString(), anyString(), anyString())).thenThrow(new AgentFailure("AI_DEFERRED", 13000, "queued")).thenThrow(new AgentFailure("AI_GATEWAY_ERROR", 6000, "retrying"))
				.thenThrow(new AgentFailure("AI_GATEWAY_ERROR", 0, "failed"));

		service.run(request("HAL", null));
		queued.get(0).run();

		verify(agent, times(3)).advance(anyString(), anyString(), anyString());
		assertEquals(List.of(13000L, 6000L), waits);
	}

	@Test
	void repeatedTroubleReachingTheAgentEndsThePassAfterEightTries() {
		agentOn();
		when(agent.run(anyString(), anyString(), anyString(), anyString())).thenReturn(json("{\"ok\":true,\"runId\":\"" + RUN + "\",\"status\":\"running\",\"nextStep\":2}"));
		when(agent.advance(anyString(), anyString(), anyString())).thenThrow(new AgentFailure("UNREACHABLE", 0));

		service.run(request("HAL", null));
		queued.get(0).run();

		verify(agent, times(8)).advance(anyString(), anyString(), anyString());
		assertEquals(7, waits.size());
		assertTrue(waits.stream().allMatch(w -> w == 5000L), "no wait given: five seconds");
	}

	@Test
	void theNewsResearchIsAskedAgainWhileTheAgentSaysStocksAreLeftAndTheStoredHeadlinesAreCounted() {
		agentOn();
		when(agent.research("https://ai-agent.test", "agent-secret")).thenReturn(json("{\"ok\":true,\"stored\":7,\"remaining\":3}"), json("{\"ok\":true,\"stored\":4,\"remaining\":0}"));

		assertEquals(11, service.researchHeldStocks());

		verify(agent, times(2)).research("https://ai-agent.test", "agent-secret");
	}

	@Test
	void theNewsResearchDoesNothingWhenTheAgentIsNotSetUpAndKeepsWhatItStoredWhenTheAgentFailsLater() {
		when(connections.findAll()).thenReturn(List.of());
		assertEquals(-1, service.researchHeldStocks());
		verify(agent, never()).research(anyString(), anyString());

		agentOn();
		when(agent.research(anyString(), anyString())).thenReturn(json("{\"ok\":true,\"stored\":5,\"remaining\":2}")).thenThrow(new AgentFailure("UNREACHABLE", 0));
		assertEquals(5, service.researchHeldStocks());
	}

	@Test
	void aRunWhoseDriverStoppedIsTakenUpAgainFromItsSavedStepAndDrivenToTheEnd() {
		agentOn();
		when(advisor.findStalledRuns(3)).thenReturn(List.of(row("BEL", null, "queued", 0, null), row("ONGC", RUN, "running", 6, null)));
		when(agent.advance("https://ai-agent.test", "agent-secret", RUN)).thenReturn(json("{\"ok\":true,\"status\":\"running\",\"step\":6,\"nextStep\":7,\"retryAfterMs\":13000}"),
				json("{\"ok\":true,\"status\":\"completed\",\"done\":true}"));

		assertEquals(1, service.resumeStalledRuns(), "the row without a run id is skipped");
		assertEquals(1, queued.size());
		assertEquals(0, service.resumeStalledRuns(), "while it waits or runs, the next ticks do not take it again");
		assertEquals(1, queued.size());

		queued.get(0).run();

		verify(agent, times(2)).advance("https://ai-agent.test", "agent-secret", RUN);
		verify(agent, never()).run(anyString(), anyString(), anyString(), anyString());
	}

	@Test
	void nothingIsTakenUpWhenNothingStalledOrTheAgentIsNotSetUpAndOneServerGivesUpAfterThreeTries() {
		when(advisor.findStalledRuns(3)).thenReturn(List.of());
		assertEquals(0, service.resumeStalledRuns());
		verify(connections, never()).findAll();

		when(advisor.findStalledRuns(3)).thenReturn(List.of(row("ONGC", RUN, "running", 6, null)));
		when(connections.findAll()).thenReturn(List.of());
		assertEquals(0, service.resumeStalledRuns());

		agentOn();
		when(agent.advance(anyString(), anyString(), anyString())).thenThrow(new AgentFailure("UNREACHABLE", 0));
		for (int i = 0; i < 3; i++) {
			assertEquals(1, service.resumeStalledRuns());
			queued.get(queued.size() - 1).run();
		}
		assertEquals(0, service.resumeStalledRuns(), "the fourth time it is left for a press on Run");
		assertEquals(3, queued.size());
	}

	@Test
	void runAllQueuesEveryStockNotAlreadyRunningOrDoneTodayAndEachIsStartedAndDrivenOnTheWorker() {
		agentOn();
		WealthAdvisorStockEntity today = row("BEL", RUN, "completed", 9, "HOLD");
		today.setRunAt(Timestamp.from(Instant.now()));
		when(advisor.findStocks()).thenReturn(List.of(row("HAL", null, null, null, null), today, row("ITC", "33333333-3333-3333-3333-333333333333", "failed", 4, null), row("LT", null, null, null, null)));
		when(agent.run(anyString(), anyString(), anyString(), eq("HAL"))).thenReturn(json("{\"ok\":true,\"runId\":\"44444444-4444-4444-4444-444444444444\",\"status\":\"running\"}"));
		when(agent.run(anyString(), anyString(), anyString(), eq("ITC"))).thenReturn(json("{\"ok\":true,\"runId\":\"33333333-3333-3333-3333-333333333333\",\"status\":\"running\"}"));
		when(agent.run(anyString(), anyString(), anyString(), eq("LT"))).thenThrow(new AgentFailure("NOT_HELD", 0));
		when(agent.advance(anyString(), anyString(), anyString())).thenReturn(json("{\"ok\":true,\"status\":\"completed\",\"done\":true}"));

		AdvisorListDto list = service.runAll();

		assertEquals(3, queued.size(), "BEL was run to the end today and is left alone");
		assertTrue(list.getStocks().get(0).isRunning(), "a queued stock shows as running");
		assertFalse(list.getStocks().get(1).isRunning());
		queued.forEach(Runnable::run);
		verify(agent, never()).run(anyString(), anyString(), anyString(), eq("BEL"));
		verify(agent).advance("https://ai-agent.test", "agent-secret", "44444444-4444-4444-4444-444444444444");
		verify(agent).advance("https://ai-agent.test", "agent-secret", "33333333-3333-3333-3333-333333333333");
		queued.clear();
		service.runAll();
		assertEquals(3, queued.size(), "after they finished a new press queues them again");
	}

	@Test
	void runAgainAfterAFinishedRunAsksTheAgentForANewRunAndAnyOtherStateForTheRunOfTheDay() {
		agentOn();
		when(advisor.findLatestRun("AWL")).thenReturn(row("AWL", RUN, "completed", 9, "DATA REQUIRED"));
		when(advisor.findLatestRun("HAL")).thenReturn(row("HAL", RUN, "failed", 4, null));
		when(agent.run(anyString(), anyString(), anyString(), eq("AWL"), anyString())).thenReturn(json("{\"ok\":true,\"runId\":\"" + RUN + "\",\"status\":\"queued\"}"));
		when(agent.run(anyString(), anyString(), anyString(), eq("HAL"))).thenReturn(json("{\"ok\":true,\"runId\":\"" + RUN + "\",\"status\":\"running\"}"));

		service.run(request("AWL", null));
		service.run(request("HAL", null));

		verify(agent).run(eq("https://ai-agent.test"), eq("agent-secret"), eq(USER), eq("AWL"), org.mockito.ArgumentMatchers.startsWith("again-"));
		verify(agent).run("https://ai-agent.test", "agent-secret", USER, "HAL");
	}

	@Test
	void runAllLooksAgainAtADataRequiredResultFromTodayButLeavesARealDebateOfTodayAlone() {
		agentOn();
		WealthAdvisorStockEntity closedToday = row("AWL", RUN, "completed", 9, "DATA REQUIRED");
		closedToday.setRunAt(Timestamp.from(Instant.now()));
		WealthAdvisorStockEntity debatedToday = row("BEL", RUN, "completed", 9, "HOLD");
		debatedToday.setRunAt(Timestamp.from(Instant.now()));
		when(advisor.findStocks()).thenReturn(List.of(closedToday, debatedToday));
		when(agent.run(anyString(), anyString(), anyString(), eq("AWL"), anyString())).thenReturn(json("{\"ok\":true,\"runId\":\"" + RUN + "\",\"status\":\"completed\"}"));

		service.runAll();

		assertEquals(1, queued.size());
		queued.get(0).run();
		verify(agent).run(anyString(), anyString(), anyString(), eq("AWL"), org.mockito.ArgumentMatchers.startsWith("again-"));
		verify(agent, never()).run(anyString(), anyString(), anyString(), eq("BEL"));
		verify(agent, never()).run(anyString(), anyString(), anyString(), eq("BEL"), anyString());
	}

	@Test
	void runAllDoesNothingWithoutTheAgentAndIsForAnAdminOnly() {
		when(advisor.findStocks()).thenReturn(List.of(row("HAL", null, null, null, null)));

		assertFalse(service.runAll().isAgentReady());
		assertTrue(queued.isEmpty());

		doThrow(new KarthiException(BaseError.PROVIDER_INVALID)).when(context).requireAdmin();
		assertThrows(KarthiException.class, () -> service.runAll());
	}

	@Test
	void theDetailGivesTheRunWithItsMessagesAndTheReadableText() {
		when(advisor.findRun(RUN)).thenReturn(row("HAL", RUN, "completed", 9, "BUY"));
		WealthAdvisorMessageEntity json = new WealthAdvisorMessageEntity();
		json.setSequenceNo(0);
		json.setRoundNo(1);
		json.setSpeaker("Bull Analyst · Nemotron Free");
		json.setMessageType("opening");
		json.setSummary("Short.");
		json.setContent("{\"message\":\"The long argument.\",\"summary\":\"Short.\"}");
		json.setPosition("BUY");
		json.setModel("nvidia/x");
		WealthAdvisorMessageEntity plain = new WealthAdvisorMessageEntity();
		plain.setSequenceNo(1);
		plain.setContent("plain text");
		WealthAdvisorMessageEntity broken = new WealthAdvisorMessageEntity();
		broken.setSequenceNo(2);
		broken.setContent("{not json");
		when(advisor.findMessages(RUN)).thenReturn(List.of(json, plain, broken));

		AdvisorRunDto detail = service.detail(request(null, RUN));

		assertEquals("BUY", detail.getDecision());
		assertEquals(3, detail.getMessages().size());
		assertEquals("The long argument.", detail.getMessages().get(0).getText());
		assertEquals("BUY", detail.getMessages().get(0).getPosition());
		assertEquals("plain text", detail.getMessages().get(1).getText());
		assertEquals("{not json", detail.getMessages().get(2).getText());
	}

	@Test
	void aRunThatIsNotTheUsersOrNotValidIsANoteAndNothingIsRead() {
		when(advisor.findRun(RUN)).thenReturn(null);

		assertEquals("Choose a run.", service.detail(request(null, "nope")).getNote());
		assertEquals("That run was not found.", service.detail(request(null, RUN)).getNote());
		verify(advisor, never()).findMessages(any());
	}

	@Test
	void startingARunIsForAnAdminOnlyButTheListAndTheDetailAreForEveryUser() {
		doThrow(new KarthiException(BaseError.PROVIDER_INVALID)).when(context).requireAdmin();
		when(advisor.findStocks()).thenReturn(List.of(row("HAL", RUN, "completed", 9, "HOLD")));
		when(advisor.findRun(RUN)).thenReturn(row("HAL", RUN, "completed", 9, "HOLD"));

		assertThrows(KarthiException.class, () -> service.run(request("HAL", null)));
		assertThrows(KarthiException.class, () -> service.runAll());
		AdvisorListDto list = service.list();
		assertFalse(list.isCanRun(), "a user who is not an admin may look but not run");
		assertEquals(1, list.getStocks().size());
		assertEquals("HOLD", service.detail(request(null, RUN)).getDecision());
		verify(agent, never()).run(anyString(), anyString(), anyString(), anyString());
	}

	@Test
	void anAdminSeesThatTheyMayRunFromTheList() {
		when(advisor.findStocks()).thenReturn(List.of());

		assertTrue(service.list().isCanRun());
	}

	@Test
	void aRunByHandUsesAHolderOfTheStockNotTheCallerWhenTheCallerDoesNotHoldIt() {
		agentOn();
		String holder = "99999999-9999-9999-9999-999999999999";
		when(advisor.findHolder("HAL", USER)).thenReturn(holder);
		when(agent.run("https://ai-agent.test", "agent-secret", holder, "HAL")).thenReturn(json("{\"ok\":true,\"runId\":\"" + RUN + "\",\"status\":\"running\"}"));
		when(advisor.findRun(RUN)).thenReturn(row("HAL", RUN, "running", 1, null));

		AdvisorRunDto started = service.run(request("HAL", null));

		assertEquals(RUN, started.getRunId());
		verify(agent).run("https://ai-agent.test", "agent-secret", holder, "HAL");
	}

	@Test
	void aStockNobodyHoldsIsRefusedWithANoteAndTheAgentIsNotAsked() {
		agentOn();
		when(advisor.findHolder("HAL", USER)).thenReturn(null);

		assertEquals("Nobody holds that stock now.", service.run(request("HAL", null)).getNote());
		verify(agent, never()).run(anyString(), anyString(), anyString(), anyString());
	}

	@Test
	void theNewStocksAreRunOneAfterAnotherWithTheirHolderAndNothingRunsWithoutTheAgent() {
		WealthAdvisorStockEntity hal = row("HAL", null, null, null, null);
		hal.setUserId("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
		WealthAdvisorStockEntity bel = row("BEL", null, null, null, null);
		bel.setUserId("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
		when(advisor.findNewStocks()).thenReturn(List.of(hal, bel));
		assertEquals(2, service.newStockCount());
		assertEquals(0, service.runNewStocks(), "the agent is not set up");
		verify(agent, never()).run(anyString(), anyString(), anyString(), anyString());

		agentOn();
		when(agent.run(anyString(), anyString(), anyString(), anyString())).thenReturn(json("{\"ok\":true,\"runId\":\"" + RUN + "\",\"status\":\"completed\"}"));

		assertEquals(2, service.runNewStocks());

		verify(agent).run("https://ai-agent.test", "agent-secret", "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa", "HAL");
		verify(agent).run("https://ai-agent.test", "agent-secret", "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb", "BEL");
		assertTrue(queued.isEmpty(), "the job runs them on its own thread, not the worker");
	}

	private static AdvisorRequestDto request(String symbol, String runId) {
		AdvisorRequestDto dto = new AdvisorRequestDto();
		dto.setSymbol(symbol);
		dto.setRunId(runId);
		return dto;
	}
}
