package com.wealth.bss.config;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wealth.bss.nexus.service.IfApiUsageService;
import com.wealth.common.logger.KarthiLogger;

// The AI agent project on Vercel (provider ai-agent): the BSS opens every connection and sends the evidence pack inside the request, so the agent needs no access to this server. The secret goes
// in a bearer header and is never logged. Every call is counted once as outside usage (provider ai-agent). Nothing of a pack or an answer is logged.
@Component
public class AiAgentClient {

	private static final KarthiLogger LOGGER = new KarthiLogger(AiAgentClient.class);
	private static final String PROVIDER = "ai-agent";
	private static final String PATH = "/api/agent";
	private static final int STEP_SECONDS = 75;
	private static final int HEALTH_SECONDS = 20;
	private static final long STANDBY_PICK_MILLIS = 60_000;

	// A refusal of the agent: its code (AI_DEFERRED, BAD_ANSWER, AI_OFF, PACK_INVALID, UNAUTHORIZED and so on, or UNREACHABLE and BAD_RESPONSE from this side) and, when it asked to wait, how long.
	public static class AgentFailure extends RuntimeException {

		private static final long serialVersionUID = 1L;

		private final String code;
		private final long retryAfterMillis;
		private final String status;

		public AgentFailure(String code, long retryAfterMillis) {
			this(code, retryAfterMillis, "");
		}

		// status = the run status the agent reported with the refusal (retrying, queued, failed, partially_completed), or empty.
		public AgentFailure(String code, long retryAfterMillis, String status) {
			super("The AI agent answered " + code);
			this.code = code;
			this.retryAfterMillis = retryAfterMillis;
			this.status = status == null ? "" : status;
		}

		public String getStatus() {
			return status;
		}

		public String getCode() {
			return code;
		}

		public long getRetryAfterMillis() {
			return retryAfterMillis;
		}
	}

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NEVER).build();
	private final ObjectMapper mapper = new ObjectMapper();
	private final IfApiUsageService usage;
	private final DatabaseFailover failover;
	private volatile int standbyPick;
	private volatile long standbyPickedAt;

	public AiAgentClient() {
		this(null);
	}

	public AiAgentClient(IfApiUsageService usage) {
		this(usage, null);
	}

	@Autowired
	public AiAgentClient(IfApiUsageService usage, DatabaseFailover failover) {
		this.usage = usage;
		this.failover = failover;
	}

	// The standby the agent works in (1 or 2, 0 = none): the first when it answers, else the second. Only the number is sent; the agent holds both addresses. Looked up at most once a minute.
	int agentStandby() {
		if (failover == null) {
			return 0;
		}
		long now = System.currentTimeMillis();
		if (now - standbyPickedAt > STANDBY_PICK_MILLIS) {
			standbyPick = failover.isStandbyActive() && failover.isStandbyUp() ? 1 : failover.isSecondActive() && failover.isSecondUp() ? 2 : 0;
			standbyPickedAt = now;
		}
		return standbyPick;
	}

	// Whether the agent answers and accepts the secret; with model = true it also makes one small model call. The agent's answer (service, model, whether it has a sign-in).
	public JsonNode health(String baseUrl, String secret, boolean model) {
		ObjectNode body = mapper.createObjectNode();
		body.put("action", "health");
		if (model) {
			body.put("model", true);
		}
		return call(baseUrl, secret, body, "health", model ? STEP_SECONDS : HEALTH_SECONDS);
	}

	// One step of the debate (0 to 8) for the pack: the agent's checked answer (speaker, message, summary, keyEvidence, position or decision, model, usage). AgentFailure when the agent refuses.
	public JsonNode step(String baseUrl, String secret, Map<String, Object> pack, int step) {
		ObjectNode body = mapper.createObjectNode();
		body.put("action", "step");
		body.put("step", step);
		body.set("pack", mapper.valueToTree(pack));
		return call(baseUrl, secret, body, "step", STEP_SECONDS);
	}

	// Starts (or finds) the run of a stock the user holds; the agent answers its run id, status and next step.
	public JsonNode run(String baseUrl, String secret, String userId, String ticker) {
		return run(baseUrl, secret, userId, ticker, null);
	}

	// The same with an idempotency key: a run is one per stock and day unless a key is given, so a key makes a new run (Run again after a finished one).
	public JsonNode run(String baseUrl, String secret, String userId, String ticker, String idempotencyKey) {
		ObjectNode body = mapper.createObjectNode();
		body.put("action", "run");
		body.put("userId", userId);
		body.put("ticker", ticker);
		if (idempotencyKey != null && !idempotencyKey.isBlank()) {
			body.put("idempotencyKey", idempotencyKey);
		}
		return call(baseUrl, secret, body, "run", HEALTH_SECONDS);
	}

	// AI Discover: the run of a share nobody has to hold. The agent starts it only for a share the search has picked; the user is only the owner of the run.
	public JsonNode runDiscovery(String baseUrl, String secret, String userId, String ticker) {
		ObjectNode body = mapper.createObjectNode();
		body.put("action", "run");
		body.put("userId", userId);
		body.put("ticker", ticker);
		body.put("discover", true);
		return call(baseUrl, secret, body, "run", HEALTH_SECONDS);
	}

	// Advances a run by one step (the agent reads the evidence from the database and saves the result itself); the answer says whether it is completed and how long to wait before the next call.
	public JsonNode advance(String baseUrl, String secret, String runId) {
		ObjectNode body = mapper.createObjectNode();
		body.put("action", "advance");
		body.put("runId", runId);
		return call(baseUrl, secret, body, "advance", STEP_SECONDS);
	}


	// The 3 hourly research: the agent searches Google News for every held stock and saves the fresh, relevant headlines as unverified evidence. The answer says how many were stored and how many stocks are left (the agent works within a time budget).
	public JsonNode research(String baseUrl, String secret) {
		ObjectNode body = mapper.createObjectNode();
		body.put("action", "research");
		return call(baseUrl, secret, body, "research", STEP_SECONDS);
	}
	// The statement text (personal details already hidden) in; the model's JSON answer as text under "answer" out: the transactions and the headline figures. The caller checks every row and figure.
	public JsonNode extractStatement(String baseUrl, String secret, String text) {
		ObjectNode body = mapper.createObjectNode();
		body.put("action", "extract_statement");
		body.put("text", text);
		return call(baseUrl, secret, body, "extract_statement", STEP_SECONDS);
	}

	// Is a bank line held for review the same payment as one of its stored candidates? One model call in the agent; the answer is a suggestion (verdict, candidate_id, reason, confidence).
	public JsonNode judgeMatch(String baseUrl, String secret, JsonNode request) {
		ObjectNode body = request.deepCopy();
		body.put("action", "judge_match");
		return call(baseUrl, secret, body, "judge_match", STEP_SECONDS);
	}

	// AI Life: the user's figures and findings in (totals only: no name, account or payee); the model's wording of a plan out (summary, steps that each name a finding).
	public JsonNode lifePlan(String baseUrl, String secret, JsonNode facts) {
		ObjectNode body = mapper.createObjectNode();
		body.put("action", "life_plan");
		body.set("facts", facts);
		return call(baseUrl, secret, body, "life_plan", STEP_SECONDS);
	}

	// Order Blocks: one share's daily candles and setup in (request holds symbol, name, sector, bars, facts); the verdict, the indicators the agent relied on and its rationale out. Nothing is stored by the agent.
	public JsonNode verifyOrderBlock(String baseUrl, String secret, ObjectNode request) {
		ObjectNode body = request.deepCopy();
		body.put("action", "ob_verify");
		return call(baseUrl, secret, body, "ob_verify", STEP_SECONDS);
	}

	// One step on the agent's own made-up company: proves the whole path to the model without any stored evidence.
	public JsonNode selftest(String baseUrl, String secret, int step) {
		ObjectNode body = mapper.createObjectNode();
		body.put("action", "selftest");
		body.put("step", step);
		return call(baseUrl, secret, body, "selftest", STEP_SECONDS);
	}

	private JsonNode call(String baseUrl, String secret, ObjectNode body, String endpoint, int seconds) {
		HttpRequest request;
		int standby = agentStandby();
		if (standby > 0) {
			body.put("standby", standby);
		}
		try {
			request = HttpRequest.newBuilder(URI.create(baseUrl.replaceAll("/+$", "") + PATH)).timeout(Duration.ofSeconds(seconds)).header("Authorization", "Bearer " + secret)
					.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body))).build();
		} catch (IOException | IllegalArgumentException e) {
			throw new AgentFailure("BAD_REQUEST", 0);
		}
		long started = System.nanoTime();
		boolean worked = false;
		try {
			HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
			JsonNode answer;
			try {
				answer = mapper.readTree(response.body());
			} catch (IOException e) {
				LOGGER.warn("The AI agent answered with something that is not JSON: HTTP " + response.statusCode());
				throw new AgentFailure("BAD_RESPONSE", 0);
			}
			if (answer == null || !answer.isObject()) {
				throw new AgentFailure("BAD_RESPONSE", 0);
			}
			if (response.statusCode() < 200 || response.statusCode() >= 300 || !answer.path("ok").asBoolean(false)) {
				String code = answer.path("code").asText("");
				LOGGER.warn("The AI agent refused a request: HTTP " + response.statusCode() + " " + code);
				throw new AgentFailure(code.isBlank() ? "HTTP_" + response.statusCode() : code, Math.max(0, answer.path("retryAfterMs").asLong(0)), answer.path("status").asText(""));
			}
			worked = true;
			return answer;
		} catch (IOException e) {
			LOGGER.warn("The AI agent could not be reached (" + e.getClass().getSimpleName() + ")");
			throw new AgentFailure("UNREACHABLE", 0);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new AgentFailure("UNREACHABLE", 0);
		} finally {
			if (usage != null) {
				usage.recordExternal(PROVIDER, endpoint, worked, (System.nanoTime() - started) / 1_000_000L);
			}
		}
	}
}
