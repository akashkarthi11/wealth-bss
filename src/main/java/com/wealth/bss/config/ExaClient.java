package com.wealth.bss.config;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wealth.bss.nexus.service.IfApiUsageService;
import com.wealth.common.logger.KarthiLogger;

// One web search on Exa: a query in, the pages it found out, each with a summary shaped by the schema asked for. The key goes in a header and is never logged.
// Every call is counted once as outside usage (provider exa).
@Component
public class ExaClient {

	private static final KarthiLogger LOGGER = new KarthiLogger(ExaClient.class);
	private static final String PROVIDER = "exa";
	private static final int SECONDS = 45;
	private static final int UNAUTHORIZED = 401;
	private static final int PAYMENT_REQUIRED = 402;
	private static final int TOO_MANY = 429;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NEVER).build();
	private final ObjectMapper mapper = new ObjectMapper();
	private final IfApiUsageService usage;

	public ExaClient() {
		this(null);
	}

	@Autowired
	public ExaClient(IfApiUsageService usage) {
		this.usage = usage;
	}

	// The "results" array of Exa's answer (title, url, summary of each page). summaryQuestion and schema shape the summary of each page.
	// IllegalStateException, with a message fit for the screen, when Exa cannot be reached or refuses.
	public JsonNode search(String baseUrl, String apiKey, String query, int pages, String summaryQuestion, ObjectNode schema) {
		ObjectNode body = mapper.createObjectNode();
		body.put("query", query);
		body.put("type", "auto");
		body.put("numResults", pages);
		ObjectNode summary = body.putObject("contents").putObject("summary");
		summary.put("query", summaryQuestion);
		summary.set("schema", schema);
		HttpRequest request;
		try {
			request = HttpRequest.newBuilder(URI.create(baseUrl.replaceAll("/+$", "") + "/search")).timeout(Duration.ofSeconds(SECONDS)).header("x-api-key", apiKey)
					.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body))).build();
		} catch (IOException | IllegalArgumentException e) {
			throw new IllegalStateException("The Exa request could not be built");
		}
		long started = System.nanoTime();
		boolean worked = false;
		try {
			HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
			int status = response.statusCode();
			if (status < 200 || status >= 300) {
				LOGGER.warn("Exa refused a search: HTTP " + status);
				throw new IllegalStateException(refusal(status));
			}
			JsonNode results = mapper.readTree(response.body()).path("results");
			if (!results.isArray()) {
				throw new IllegalStateException("Exa sent an answer that could not be read");
			}
			worked = true;
			return results;
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("Exa sent an answer that could not be read");
		} catch (IOException e) {
			throw new IllegalStateException("Exa could not be reached");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("The Exa search was interrupted");
		} finally {
			if (usage != null) {
				usage.recordExternal(PROVIDER, "search", worked, (System.nanoTime() - started) / 1_000_000L);
			}
		}
	}

	private static String refusal(int status) {
		if (status == UNAUTHORIZED) {
			return "Exa did not accept the key (check it in Settings > Connections)";
		}
		if (status == PAYMENT_REQUIRED) {
			return "Exa has no search credit left on this key, or the key is missing";
		}
		if (status == TOO_MANY) {
			return "Exa is busy (too many searches); try again in a minute";
		}
		return "Exa refused the search (HTTP " + status + ")";
	}
}
