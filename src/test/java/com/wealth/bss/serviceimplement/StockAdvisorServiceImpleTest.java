package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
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
import com.wealth.common.model.dto.advisor.AdvisorStockDto;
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
	void theListCarriesTheCiosConfidenceBiggestRiskAndEvidenceTagsOnceTheReportHasThem() {
		WealthAdvisorStockEntity withReport = row("BEL", RUN, "completed", 27, "DATA REQUIRED");
		withReport.setConfidence(new java.math.BigDecimal("42.00"));
		withReport.setBiggestRisk("Segment-level financial breakdown needed.");
		withReport.setEvidenceGate("{\"required_evidence_types\":[\"financial_statement\",\"technical_indicator\"],"
				+ "\"verified_evidence_types\":[\"technical_indicator\"],\"missing_evidence_types\":[\"financial_statement\"],\"action_gate\":\"DATA_REQUIRED\"}");
		WealthAdvisorStockEntity withoutReport = row("HAL", null, null, null, null);
		when(advisor.findStocks()).thenReturn(List.of(withReport, withoutReport));

		agentOn();
		List<AdvisorStockDto> stocks = service.list().getStocks();

		AdvisorStockDto bel = stocks.get(0);
		assertEquals(42, bel.getConfidence());
		assertEquals("Segment-level financial breakdown needed.", bel.getBiggestRisk());
		assertEquals(2, bel.getEvidenceTags().size());
		assertTrue(bel.getEvidenceTags().stream().anyMatch(tag -> "technical_indicator".equals(tag.getLabel()) && tag.isPresent()));
		assertTrue(bel.getEvidenceTags().stream().anyMatch(tag -> "financial_statement".equals(tag.getLabel()) && !tag.isPresent()));

		AdvisorStockDto hal = stocks.get(1);
		assertNull(hal.getConfidence());
		assertNull(hal.getBiggestRisk());
		assertNull(hal.getEvidenceTags());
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
	void theFiledResultsHistoryIsReadBeforeTheFirstStepAndAFailureThereNeverStopsTheDebate() {
		agentOn();
		com.wealth.bss.serviceinterface.IfDiscover2FinancialsService financials = mock(com.wealth.bss.serviceinterface.IfDiscover2FinancialsService.class);
		when(financials.collect("HAL", null)).thenThrow(new com.wealth.bss.config.NseFilingClient.Unavailable("NSE refused the request (HTTP 403)"));
		service.useFinancials(financials);
		when(agent.run("https://ai-agent.test", "agent-secret", USER, "HAL")).thenReturn(json("{\"ok\":true,\"runId\":\"" + RUN + "\",\"created\":true,\"status\":\"queued\",\"nextStep\":0}"));
		when(advisor.findRun(RUN)).thenReturn(row("HAL", RUN, "queued", 0, null));
		when(agent.advance("https://ai-agent.test", "agent-secret", RUN)).thenReturn(json("{\"ok\":true,\"status\":\"completed\",\"done\":true,\"decision\":\"HOLD\"}"));

		service.run(request("hal", null));
		verify(financials, never()).collect(anyString(), any());

		queued.get(0).run();

		org.mockito.InOrder order = org.mockito.Mockito.inOrder(financials, agent);
		order.verify(financials).collect("HAL", null);
		order.verify(agent).advance("https://ai-agent.test", "agent-secret", RUN);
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
	void redebateStaleRunsEveryStockNotAlreadyRunningOrDoneTodayOneAfterAnotherWithoutAnAdmin() {
		agentOn();
		WealthAdvisorStockEntity today = row("BEL", RUN, "completed", 9, "HOLD");
		today.setRunAt(Timestamp.from(Instant.now()));
		when(advisor.findStocks()).thenReturn(List.of(row("HAL", null, null, null, null), today, row("ITC", "33333333-3333-3333-3333-333333333333", "failed", 4, null)));
		when(advisor.findHolder(eq("HAL"), isNull())).thenReturn("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
		when(advisor.findHolder(eq("ITC"), isNull())).thenReturn("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
		when(agent.run(anyString(), anyString(), anyString(), eq("HAL"))).thenReturn(json("{\"ok\":true,\"runId\":\"44444444-4444-4444-4444-444444444444\",\"status\":\"completed\"}"));
		when(agent.run(anyString(), anyString(), anyString(), eq("ITC"))).thenReturn(json("{\"ok\":true,\"runId\":\"33333333-3333-3333-3333-333333333333\",\"status\":\"completed\"}"));

		assertEquals(2, service.redebateStale(), "BEL was run to the end today and is left alone");

		verify(agent, never()).run(anyString(), anyString(), anyString(), eq("BEL"));
		verify(agent).run("https://ai-agent.test", "agent-secret", "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa", "HAL");
		verify(agent).run("https://ai-agent.test", "agent-secret", "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb", "ITC");
		assertTrue(queued.isEmpty(), "the job runs them on its own thread, not the worker");
	}

	@Test
	void redebateStaleLooksAgainAtADataRequiredResultFromTodayButLeavesARealDebateOfTodayAlone() {
		agentOn();
		WealthAdvisorStockEntity closedToday = row("AWL", RUN, "completed", 9, "DATA REQUIRED");
		closedToday.setRunAt(Timestamp.from(Instant.now()));
		WealthAdvisorStockEntity debatedToday = row("BEL", RUN, "completed", 9, "HOLD");
		debatedToday.setRunAt(Timestamp.from(Instant.now()));
		when(advisor.findStocks()).thenReturn(List.of(closedToday, debatedToday));
		when(advisor.findHolder(eq("AWL"), isNull())).thenReturn(USER);
		when(agent.run(anyString(), anyString(), anyString(), eq("AWL"), anyString())).thenReturn(json("{\"ok\":true,\"runId\":\"" + RUN + "\",\"status\":\"completed\"}"));

		assertEquals(1, service.redebateStale());

		verify(agent).run(anyString(), anyString(), anyString(), eq("AWL"), org.mockito.ArgumentMatchers.startsWith("again-"));
		verify(agent, never()).run(anyString(), anyString(), anyString(), eq("BEL"));
		verify(agent, never()).run(anyString(), anyString(), anyString(), eq("BEL"), anyString());
	}

	@Test
	void redebateStaleDoesNothingWithoutTheAgentAndNeedsNoAdmin() {
		when(advisor.findStocks()).thenReturn(List.of(row("HAL", null, null, null, null)));

		assertEquals(0, service.redebateStale(), "the agent is not set up");
		assertTrue(queued.isEmpty());

		doThrow(new KarthiException(BaseError.PROVIDER_INVALID)).when(context).requireAdmin();
		assertEquals(0, service.redebateStale(), "never needs an admin: the job has no signed-in user");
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

	private static com.wealth.bss.common.model.entity.WealthAdvisorPredictionEntity due(String id, String instrumentId, java.time.LocalDate asOfDay, int horizonDays, String referencePrice) {
		com.wealth.bss.common.model.entity.WealthAdvisorPredictionEntity row = new com.wealth.bss.common.model.entity.WealthAdvisorPredictionEntity();
		row.setId(id);
		row.setInstrumentId(instrumentId);
		row.setTicker("HAL");
		row.setAction("BUY");
		row.setAsOf(Timestamp.valueOf(asOfDay.atStartOfDay()));
		row.setReferencePrice(new java.math.BigDecimal(referencePrice));
		row.setHorizonDays(horizonDays);
		return row;
	}

	@Test
	void aDuePredictionWithANearbyStoredPriceIsJudgedAgainstTheBandAndNothingElseIsChanged() {
		java.time.LocalDate today = java.time.LocalDate.now();
		com.wealth.bss.common.model.entity.WealthAdvisorPredictionEntity buyWin = due("p1", "inst-1", today.minusDays(30), 30, "100.00");
		com.wealth.bss.common.model.entity.WealthAdvisorPredictionEntity sellLoss = due("p2", "inst-1", today.minusDays(30), 30, "100.00");
		sellLoss.setAction("SELL");
		com.wealth.bss.common.model.entity.WealthAdvisorPredictionEntity holdFlat = due("p3", "inst-1", today.minusDays(30), 30, "100.00");
		holdFlat.setAction("HOLD");
		when(advisor.findDuePredictions(100)).thenReturn(List.of(buyWin, sellLoss, holdFlat));
		when(advisor.findNearestPrice(eq("inst-1"), eq(today.toString()), eq(5))).thenReturn(new java.math.BigDecimal("106.00"), new java.math.BigDecimal("94.00"), new java.math.BigDecimal("101.00"));

		assertEquals(3, service.evaluatePredictions());

		verify(advisor).insertEvaluation(eq("p1"), eq(new java.math.BigDecimal("106.00")), argThatReturnNear(6.0), eq("outperformed"), eq(null));
		verify(advisor).insertEvaluation(eq("p2"), eq(new java.math.BigDecimal("94.00")), argThatReturnNear(-6.0), eq("underperformed"), eq(null));
		verify(advisor).insertEvaluation(eq("p3"), eq(new java.math.BigDecimal("101.00")), argThatReturnNear(1.0), eq("in_line"), eq(null));
	}

	private static java.math.BigDecimal argThatReturnNear(double expected) {
		return org.mockito.ArgumentMatchers.argThat(v -> v != null && Math.abs(v.doubleValue() - expected) < 0.01);
	}

	@Test
	void aPredictionExactlyOnTheBandEdgeCountsAsInLineAndNothingIsEvaluatedTwice() {
		java.time.LocalDate today = java.time.LocalDate.now();
		com.wealth.bss.common.model.entity.WealthAdvisorPredictionEntity edge = due("p1", "inst-1", today.minusDays(90), 90, "100.00");
		when(advisor.findDuePredictions(100)).thenReturn(List.of(edge));
		when(advisor.findNearestPrice("inst-1", today.toString(), 5)).thenReturn(new java.math.BigDecimal("105.00"));

		assertEquals(1, service.evaluatePredictions());

		verify(advisor).insertEvaluation(eq("p1"), any(), argThatReturnNear(5.0), eq("in_line"), eq(null));
	}

	@Test
	void aDuePredictionWithNoNearbyPriceIsSkippedWithinItsGracePeriodAndMarkedInvalidOnceWellPastIt() {
		java.time.LocalDate today = java.time.LocalDate.now();
		com.wealth.bss.common.model.entity.WealthAdvisorPredictionEntity withinGrace = due("p1", "inst-1", today.minusDays(33), 30, "100.00");
		com.wealth.bss.common.model.entity.WealthAdvisorPredictionEntity pastGrace = due("p2", "inst-1", today.minusDays(60), 30, "100.00");
		when(advisor.findDuePredictions(100)).thenReturn(List.of(withinGrace, pastGrace));
		when(advisor.findNearestPrice(anyString(), anyString(), eq(5))).thenReturn(null);

		assertEquals(1, service.evaluatePredictions());

		verify(advisor, never()).insertEvaluation(eq("p1"), any(), any(), any(), any());
		verify(advisor).insertEvaluation(eq("p2"), eq(null), eq(null), eq("invalid"), any());
	}

	@Test
	void whenNothingIsDueNothingIsLookedUpOrWritten() {
		when(advisor.findDuePredictions(100)).thenReturn(List.of());
		assertEquals(0, service.evaluatePredictions());
		verify(advisor, never()).findNearestPrice(any(), any(), anyInt());
		verify(advisor, never()).insertEvaluation(any(), any(), any(), any(), any());
	}

	private static com.wealth.common.model.dto.advisor.AdvisorPredictionDto callOf(com.wealth.common.model.dto.advisor.AdvisorScorecardDto dto, String ticker, String action) {
		return dto.getCalls().stream().filter(c -> ticker.equals(c.getTicker()) && action.equals(c.getAction())).findFirst().orElseThrow();
	}

	@Test
	void theScorecardCountsJudgedCorrectPendingAndInvalidAndBreaksThemDownByActionAndByDebateLength() {
		com.wealth.bss.common.model.entity.WealthAdvisorPredictionEntity buyRight = scoreRow("HAL", "HAL Limited", "BUY", 27, "outperformed");
		com.wealth.bss.common.model.entity.WealthAdvisorPredictionEntity buyWrong = scoreRow("ONGC", "ONGC Limited", "BUY", 27, "underperformed");
		com.wealth.bss.common.model.entity.WealthAdvisorPredictionEntity holdRight = scoreRow("ITC", "ITC Limited", "HOLD", 9, "in_line");
		com.wealth.bss.common.model.entity.WealthAdvisorPredictionEntity stillPending = scoreRow("BEL", "BEL Limited", "SELL", 27, null);
		com.wealth.bss.common.model.entity.WealthAdvisorPredictionEntity neverMatched = scoreRow("TRENT", "Trent Limited", "SELL", 27, "invalid");
		when(advisor.findScorecard()).thenReturn(List.of(buyRight, buyWrong, holdRight, stillPending, neverMatched));

		com.wealth.common.model.dto.advisor.AdvisorScorecardDto dto = service.scorecard();

		assertEquals(3, dto.getJudged());
		assertEquals(2, dto.getCorrect());
		assertEquals(1, dto.getPending());
		assertEquals(1, dto.getInvalid());
		assertEquals(5, dto.getCalls().size());
		assertTrue(callOf(dto, "HAL", "BUY").isCorrect());
		assertFalse(callOf(dto, "ONGC", "BUY").isCorrect());
		assertTrue(callOf(dto, "ONGC", "BUY").isJudged(), "judged, just wrong");
		assertFalse(callOf(dto, "BEL", "SELL").isJudged(), "still pending");
		assertFalse(callOf(dto, "TRENT", "SELL").isJudged(), "could never be matched to a price");

		var byAction = dto.getByAction().stream().collect(java.util.stream.Collectors.toMap(com.wealth.common.model.dto.advisor.AdvisorScorecardGroupDto::getLabel, java.util.function.Function.identity()));
		assertEquals(2, byAction.get("BUY").getJudged());
		assertEquals(1, byAction.get("BUY").getCorrect());
		assertEquals(1, byAction.get("HOLD").getJudged());
		assertTrue(byAction.get("HOLD").getCorrect() == 1);
		assertFalse(byAction.containsKey("SELL"), "the two SELL rows are pending and invalid, neither is judged");

		var byLength = dto.getByDebateLength().stream().collect(java.util.stream.Collectors.toMap(com.wealth.common.model.dto.advisor.AdvisorScorecardGroupDto::getLabel, java.util.function.Function.identity()));
		assertEquals(2, byLength.get("27").getJudged());
		assertEquals(1, byLength.get("27").getCorrect());
		assertEquals(1, byLength.get("9").getJudged());
	}

	private static com.wealth.bss.common.model.entity.WealthAdvisorPredictionEntity scoreRow(String ticker, String company, String action, int totalSteps, String outcome) {
		com.wealth.bss.common.model.entity.WealthAdvisorPredictionEntity row = new com.wealth.bss.common.model.entity.WealthAdvisorPredictionEntity();
		row.setTicker(ticker);
		row.setCompany(company);
		row.setAction(action);
		row.setTotalSteps(totalSteps);
		row.setOutcome(outcome);
		row.setAsOf(Timestamp.from(Instant.now()));
		row.setReferencePrice(new java.math.BigDecimal("100.00"));
		row.setHorizonDays(30);
		return row;
	}

	@Test
	void aiDiscoverStartsTheDebateOfAShareNobodyHoldsAndAdvancesItInTheBackground() {
		assertFalse(service.agentReady());
		assertNull(service.startDiscovery(USER, "ABB"), "nothing starts without the agent");
		agentOn();
		assertTrue(service.agentReady());
		when(agent.runDiscovery("https://ai-agent.test", "agent-secret", USER, "ABB")).thenReturn(json("{\"ok\":true,\"runId\":\"" + RUN + "\",\"created\":true,\"status\":\"queued\",\"nextStep\":0}"));
		when(agent.advance("https://ai-agent.test", "agent-secret", RUN)).thenReturn(json("{\"ok\":true,\"status\":\"completed\",\"done\":true,\"decision\":\"BUY\"}"));

		assertEquals(RUN, service.startDiscovery(USER, "ABB"));

		verify(advisor, never()).findHolder(anyString(), anyString());
		verify(agent, never()).run(anyString(), anyString(), anyString(), anyString());
		assertEquals(1, queued.size());
		verify(agent, never()).advance(anyString(), anyString(), anyString());
		queued.get(0).run();
		verify(agent).advance("https://ai-agent.test", "agent-secret", RUN);
	}

	@Test
	void aiDiscoverGetsNoRunWhenTheAgentRefusesOrAnswersWithoutARunAndACompletedRunIsNotDrivenAgain() {
		agentOn();
		when(agent.runDiscovery("https://ai-agent.test", "agent-secret", USER, "TRENT")).thenThrow(new AgentFailure("NOT_FOUND", 0));
		assertNull(service.startDiscovery(USER, "TRENT"));
		when(agent.runDiscovery("https://ai-agent.test", "agent-secret", USER, "ITC")).thenReturn(json("{\"ok\":true}"));
		assertNull(service.startDiscovery(USER, "ITC"));
		when(agent.runDiscovery("https://ai-agent.test", "agent-secret", USER, "ABB")).thenReturn(json("{\"ok\":true,\"runId\":\"" + RUN + "\",\"created\":false,\"status\":\"completed\"}"));
		assertEquals(RUN, service.startDiscovery(USER, "ABB"));
		assertTrue(queued.isEmpty());
	}

	@Test
	void aDebateGivesWayWhileDiscover2IsRanking() {
		agentOn();
		com.wealth.bss.serviceinterface.IfDiscover2JobService discover2 = mock(com.wealth.bss.serviceinterface.IfDiscover2JobService.class);
		when(discover2.needsTheAi()).thenReturn(true, true, false);
		service.useDiscover2(discover2);
		when(agent.run(anyString(), anyString(), anyString(), anyString())).thenReturn(json("{\"ok\":true,\"runId\":\"" + RUN + "\",\"status\":\"running\"}"));
		when(agent.advance(anyString(), anyString(), anyString())).thenReturn(json("{\"ok\":true,\"status\":\"completed\",\"done\":true}"));
		AdvisorRequestDto request = new AdvisorRequestDto();
		request.setSymbol("AAA");
		service.run(request);
		queued.forEach(Runnable::run);
		assertEquals(List.of(20000L, 20000L), waits);
		verify(agent, times(1)).advance(anyString(), anyString(), anyString());
	}
}
