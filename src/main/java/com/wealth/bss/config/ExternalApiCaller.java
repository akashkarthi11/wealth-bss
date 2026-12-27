package com.wealth.bss.config;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.function.Function;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.nexus.service.IfApiUsageService;
import com.wealth.common.logger.KarthiLogger;

// The one place a call to an outside API is sent: time limit, usage count, result code and retry. Logs only the provider, the endpoint name and the code.
@Component
public class ExternalApiCaller {

	private static final KarthiLogger LOGGER = new KarthiLogger(ExternalApiCaller.class);
	private static final int SECONDS = 15;
	private static final long RETRY_PAUSE_MILLIS = 500;
	private static final ObjectMapper JSON = new ObjectMapper();

	// provider and endpoint are the usage names; label is the name in messages. retry is for reads only, never for a sign-in. beforeSend (may be null) runs before every try.
	public record Call(String provider, String label, String endpoint, HttpRequest request, boolean retry, Runnable beforeSend) {

		public Call(String provider, String label, String endpoint, HttpRequest request, boolean retry) {
			this(provider, label, endpoint, request, retry, null);
		}
	}

	// The answer as it came, whatever its status. location = its Location header (null when it has none).
	public record Reply(int status, String body, String location) {

		public Reply(int status, String body) {
			this(status, body, null);
		}

		public boolean ok() {
			return status >= 200 && status < 300;
		}

		// The body as JSON; an empty object when it is not JSON.
		public JsonNode json() {
			try {
				JsonNode node = JSON.readTree(body == null ? "" : body);
				return node == null || node.isMissingNode() ? JSON.createObjectNode() : node;
			} catch (JsonProcessingException e) {
				return JSON.createObjectNode();
			}
		}
	}

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(SECONDS)).followRedirects(HttpClient.Redirect.NEVER).build();
	private final IfApiUsageService usage;

	// usage is null in a test that does not need counting.
	public ExternalApiCaller(IfApiUsageService usage) {
		this.usage = usage;
	}

	// Sends the call and returns what the reader makes of the answer; the reader throws ExternalApiException for an answer that is not good.
	// A read is tried once more only when the connection failed; a timeout is not, so a caller never waits twice the limit.
	public <T> T send(Call call, Function<Reply, T> reader) {
		try {
			return once(call, reader);
		} catch (ExternalApiException e) {
			if (!call.retry() || e.code() != Code.UNREACHABLE || Thread.currentThread().isInterrupted()) {
				throw e;
			}
			LOGGER.warn(call.label() + " " + call.endpoint() + " did not connect; trying once more");
			pause(call.label());
			return once(call, reader);
		}
	}

	private <T> T once(Call call, Function<Reply, T> reader) {
		if (call.beforeSend() != null) {
			call.beforeSend().run();
		}
		long started = System.nanoTime();
		boolean worked = false;
		try {
			HttpResponse<String> response = http.send(call.request(), HttpResponse.BodyHandlers.ofString());
			T result = reader.apply(new Reply(response.statusCode(), response.body(), response.headers().firstValue("Location").orElse(null)));
			worked = true;
			return result;
		} catch (HttpTimeoutException e) {
			throw new ExternalApiException(Code.TIMEOUT, call.label() + " did not answer in time");
		} catch (IOException e) {
			throw new ExternalApiException(Code.UNREACHABLE, call.label() + " could not be reached");
		} catch (InterruptedException e) {
			throw interrupted(call.label());
		} finally {
			if (usage != null) {
				usage.recordExternal(call.provider(), call.endpoint(), worked, (System.nanoTime() - started) / 1_000_000L);
			}
		}
	}

	private static void pause(String label) {
		try {
			Thread.sleep(RETRY_PAUSE_MILLIS);
		} catch (InterruptedException e) {
			throw interrupted(label);
		}
	}

	static ExternalApiException interrupted(String label) {
		Thread.currentThread().interrupt();
		return new ExternalApiException(Code.UNREACHABLE, "The " + label + " call was interrupted");
	}

	// The result code of a status that is not 2xx.
	public static Code codeOf(int status) {
		if (status == 401 || status == 403) {
			return Code.AUTH_REFUSED;
		}
		if (status == 429) {
			return Code.SLOW_DOWN;
		}
		return status >= 400 && status < 500 ? Code.REFUSED : Code.REMOTE_ERROR;
	}

	// A request with the time limit that asks for JSON.
	public static HttpRequest.Builder request(String url) {
		return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(SECONDS)).header("Accept", "application/json");
	}

	// The address without its last slashes. Keys and tokens go only to an https address, or to this machine in a test.
	public static String root(String label, String baseUrl) {
		String root = baseUrl == null ? "" : baseUrl.trim();
		while (root.endsWith("/")) {
			root = root.substring(0, root.length() - 1);
		}
		if (!usable(root)) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The " + label + " address is not usable");
		}
		return root;
	}

	private static boolean usable(String root) {
		try {
			URI uri = URI.create(root);
			boolean local = "127.0.0.1".equals(uri.getHost()) || "localhost".equals(uri.getHost());
			return uri.getHost() != null && ("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()) && local);
		} catch (IllegalArgumentException e) {
			return false;
		}
	}
}
