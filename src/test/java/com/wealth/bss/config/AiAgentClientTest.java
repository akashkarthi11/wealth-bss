package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.wealth.bss.config.AiAgentClient.AgentFailure;
import com.wealth.bss.nexus.service.IfApiUsageService;

// The client against a local server that answers like the agent.
class AiAgentClientTest {

	private HttpServer server;
	private String base;
	private final AtomicReference<String> path = new AtomicReference<>();
	private final AtomicReference<String> auth = new AtomicReference<>();
	private final AtomicReference<String> sent = new AtomicReference<>();
	private volatile int code = 200;
	private volatile String answer = "{\"ok\":true,\"speaker\":\"Bull\",\"message\":\"m\",\"summary\":\"s\",\"model\":\"nvidia/x\"}";
	private IfApiUsageService usage;
	private AiAgentClient client;

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			path.set(exchange.getRequestURI().toString());
			auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
			sent.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(code, bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		});
		server.start();
		base = "http://127.0.0.1:" + server.getAddress().getPort();
		usage = mock(IfApiUsageService.class);
		client = new AiAgentClient(usage);
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	@Test
	void aStepSendsThePackInsideTheRequestWithTheSecretAsABearerTokenAndReturnsTheCheckedAnswer() throws Exception {
		Map<String, Object> pack = new LinkedHashMap<>();
		pack.put("asset_type", "indian_equity");
		pack.put("action_gate", "EVIDENCE_READY");

		JsonNode result = client.step(base + "/", "agent-secret", pack, 3);

		assertEquals("Bull", result.path("speaker").asText());
		assertEquals("/api/agent", path.get());
		assertEquals("Bearer agent-secret", auth.get());
		JsonNode body = new ObjectMapper().readTree(sent.get());
		assertEquals("step", body.path("action").asText());
		assertEquals(3, body.path("step").asInt());
		assertEquals("EVIDENCE_READY", body.path("pack").path("action_gate").asText());
		verify(usage).recordExternal(eq("ai-agent"), eq("step"), eq(true), anyLong());
	}

	@Test
	void healthAndSelftestAskForTheirOwnActions() throws Exception {
		client.health(base, "k", true);
		JsonNode health = new ObjectMapper().readTree(sent.get());
		assertEquals("health", health.path("action").asText());
		assertTrue(health.path("model").asBoolean());

		client.selftest(base, "k", 8);
		JsonNode selftest = new ObjectMapper().readTree(sent.get());
		assertEquals("selftest", selftest.path("action").asText());
		assertEquals(8, selftest.path("step").asInt());

		client.health(base, "k", false);
		assertTrue(new ObjectMapper().readTree(sent.get()).path("model").isMissingNode());
	}

	@Test
	void aRefusalKeepsTheAgentsCodeAndHowLongToWait() {
		code = 429;
		answer = "{\"ok\":false,\"code\":\"AI_DEFERRED\",\"retryAfterMs\":20000}";

		AgentFailure failure = assertThrows(AgentFailure.class, () -> client.step(base, "k", Map.of(), 0));

		assertEquals("AI_DEFERRED", failure.getCode());
		assertEquals(20000L, failure.getRetryAfterMillis());
		verify(usage).recordExternal(eq("ai-agent"), eq("step"), eq(false), anyLong());
	}

	@Test
	void anAnswerThatIsNotTheAgentsFormatIsAFailureWithoutTheText() {
		code = 502;
		answer = "<html>Bad gateway</html>";
		assertEquals("BAD_RESPONSE", assertThrows(AgentFailure.class, () -> client.health(base, "k", false)).getCode());

		code = 200;
		answer = "[1,2]";
		assertEquals("BAD_RESPONSE", assertThrows(AgentFailure.class, () -> client.health(base, "k", false)).getCode());

		code = 500;
		answer = "{\"nothing\":1}";
		assertEquals("HTTP_500", assertThrows(AgentFailure.class, () -> client.health(base, "k", false)).getCode());

		code = 200;
		answer = "{\"ok\":false,\"code\":\"UNAUTHORIZED\"}";
		assertEquals("UNAUTHORIZED", assertThrows(AgentFailure.class, () -> client.health(base, "k", false)).getCode());
	}

	@Test
	void anAddressNobodyAnswersIsUnreachableNotAnError() {
		server.stop(0);

		assertEquals("UNREACHABLE", assertThrows(AgentFailure.class, () -> client.health(base, "k", false)).getCode());
	}


	@Test
	void aStatementTextIsSentForExtractionAndTheJsonAnswerTextComesBack() throws Exception {
		answer = "{\"ok\":true,\"answer\":\"{\\\"rows\\\":[]}\",\"model\":\"nvidia/x\"}";

		JsonNode result = client.extractStatement(base, "agent-secret", "Statement text 19 Sep 26 Google 149.00");

		assertEquals("{\"rows\":[]}", result.path("answer").asText());
		JsonNode body = new ObjectMapper().readTree(sent.get());
		assertEquals("extract_statement", body.path("action").asText());
		assertEquals("Statement text 19 Sep 26 Google 149.00", body.path("text").asText());
		assertEquals("Bearer agent-secret", auth.get());
		verify(usage).recordExternal(eq("ai-agent"), eq("extract_statement"), eq(true), anyLong());
	}

	@Test
	void aDiscoveryRunAsksForTheRunActionWithTheDiscoverMark() throws Exception {
		answer = "{\"ok\":true,\"runId\":\"r1\",\"status\":\"queued\"}";
		assertEquals("r1", client.runDiscovery(base, "k", "user-1", "ABB").path("runId").asText());
		JsonNode body = new ObjectMapper().readTree(sent.get());
		assertEquals("run", body.path("action").asText());
		assertEquals("user-1", body.path("userId").asText());
		assertEquals("ABB", body.path("ticker").asText());
		assertTrue(body.path("discover").asBoolean());

		client.run(base, "k", "user-1", "HAL");
		assertTrue(new ObjectMapper().readTree(sent.get()).path("discover").isMissingNode(), "a run of a held stock carries no mark");
	}

	@Test
	void theAgentIsToldWhichStandbyToWorkInAndOnlyByNumber() {
		DatabaseFailover failover = mock(DatabaseFailover.class);
		org.mockito.Mockito.when(failover.isStandbyActive()).thenReturn(true);
		org.mockito.Mockito.when(failover.isStandbyUp()).thenReturn(false);
		org.mockito.Mockito.when(failover.isSecondActive()).thenReturn(true);
		org.mockito.Mockito.when(failover.isSecondUp()).thenReturn(true);
		assertEquals(2, new AiAgentClient(usage, failover).agentStandby(), "the first does not answer: the second");
		org.mockito.Mockito.when(failover.isStandbyUp()).thenReturn(true);
		assertEquals(1, new AiAgentClient(usage, failover).agentStandby());
		org.mockito.Mockito.when(failover.isStandbyActive()).thenReturn(false);
		org.mockito.Mockito.when(failover.isSecondUp()).thenReturn(false);
		assertEquals(0, new AiAgentClient(usage, failover).agentStandby());
		assertEquals(0, new AiAgentClient(usage).agentStandby());
	}
}
