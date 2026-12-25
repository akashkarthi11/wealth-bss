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

// The Video ideas call to the AI agent (provider ai-agent, action video_ideas). Only a day, a count, titles and public YouTube figures are sent: nothing about any user, never the YouTube key.
// The secret goes in a bearer header and is never logged; nothing of a request or an answer is logged. Every call is counted once as outside usage.
@Component
public class VideoIdeasAgentClient {

	private static final KarthiLogger LOGGER = new KarthiLogger(VideoIdeasAgentClient.class);
	private static final String PROVIDER = "ai-agent";
	private static final String PATH = "/api/agent";
	private static final String ACTION = "video_ideas";
	private static final int SECONDS = 80;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NEVER).build();
	private final ObjectMapper mapper = new ObjectMapper();
	private final IfApiUsageService usage;

	public VideoIdeasAgentClient() {
		this(null);
	}

	@Autowired
	public VideoIdeasAgentClient(IfApiUsageService usage) {
		this.usage = usage;
	}

	// request holds today, max, covered and (with a YouTube key saved) videos. The agent's checked answer (headlines, ideas with their sources and news counts). AgentFailure on refusal.
	public JsonNode ideas(String baseUrl, String secret, ObjectNode body) {
		body.put("action", ACTION);
		HttpRequest request;
		try {
			request = HttpRequest.newBuilder(URI.create(baseUrl.replaceAll("/+$", "") + PATH)).timeout(Duration.ofSeconds(SECONDS)).header("Authorization", "Bearer " + secret)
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
				LOGGER.warn("The AI agent refused a Video ideas request: HTTP " + response.statusCode() + " " + code);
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
				usage.recordExternal(PROVIDER, ACTION, worked, (System.nanoTime() - started) / 1_000_000L);
			}
		}
	}
}
