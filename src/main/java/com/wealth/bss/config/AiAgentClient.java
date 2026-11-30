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

	// A refusal of the agent: its code (AI_DEFERRED, BAD_ANSWER, AI_OFF, PACK_INVALID, UNAUTHORIZED and so on, or UNREACHABLE and BAD_RESPONSE from this side) and, when it asked to wait, how long.
	public static class AgentFailure extends RuntimeException {

		private static final long serialVersionUID = 1L;

		private final String code;
		private final long retryAfterMillis;

		public AgentFailure(String code, long retryAfterMillis) {
			super("The AI agent answered " + code);
			this.code = code;
			this.retryAfterMillis = retryAfterMillis;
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

	public AiAgentClient() {
		this(null);
	}

	@Autowired
	public AiAgentClient(IfApiUsageService usage) {
		this.usage = usage;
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

	// One step on the agent's own made-up company: proves the whole path to the model without any stored evidence.
	public JsonNode selftest(String baseUrl, String secret, int step) {
		ObjectNode body = mapper.createObjectNode();
		body.put("action", "selftest");
		body.put("step", step);
		return call(baseUrl, secret, body, "selftest", STEP_SECONDS);
	}

	private JsonNode call(String baseUrl, String secret, ObjectNode body, String endpoint, int seconds) {
		HttpRequest request;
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
				throw new AgentFailure(code.isBlank() ? "HTTP_" + response.statusCode() : code, Math.max(0, answer.path("retryAfterMs").asLong(0)));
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
