package com.wealth.bss.config;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wealth.bss.config.AiAgentClient.AgentFailure;
import com.wealth.bss.nexus.service.IfApiUsageService;
import com.wealth.common.logger.KarthiLogger;

// AI Discover 2's calls to the AI agent (provider ai-agent): one research role for a share (d2_agent) and the ranking of the researched shares (d2_rank). The BSS sends all the data in the request, so the
// agent reads nothing from this server. The secret goes in a bearer header and is never logged; nothing of a request or an answer is logged. Every call is counted once as outside usage.
@Component
public class Discover2AgentClient {

	private static final KarthiLogger LOGGER = new KarthiLogger(Discover2AgentClient.class);
	private static final String PROVIDER = "ai-agent";
	private static final String PATH = "/api/agent";
	private static final int ROLE_SECONDS = 70;
	private static final int RANK_SECONDS = 75;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NEVER).build();
	private final ObjectMapper mapper = new ObjectMapper();
	private final IfApiUsageService usage;

	public Discover2AgentClient() {
		this(null);
	}

	@Autowired
	public Discover2AgentClient(IfApiUsageService usage) {
		this.usage = usage;
	}

	// One research role for one share: request holds role, ticker, name, sector, screen and sources. The agent's checked answer (available, score, finding, concern, evidenceIds). AgentFailure on refusal.
	public JsonNode role(String baseUrl, String secret, ObjectNode request) {
		request.put("action", "d2_agent");
		return call(baseUrl, secret, request, "d2_agent", ROLE_SECONDS);
	}

	// The portfolio manager's ranking of the researched shares: request holds top and candidates. The answer holds ranked and dropped.
	public JsonNode rank(String baseUrl, String secret, ObjectNode request) {
		request.put("action", "d2_rank");
		return call(baseUrl, secret, request, "d2_rank", RANK_SECONDS);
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
				LOGGER.warn("The AI agent refused an AI Discover 2 request: HTTP " + response.statusCode() + " " + code);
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
