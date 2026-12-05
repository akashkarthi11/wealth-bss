package com.wealth.bss.config;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.common.logger.KarthiLogger;

// Sends one plain-text email through Brevo's HTTPS API. Set on the server only: BREVO_API_KEY, BREVO_SENDER_EMAIL (a sender verified in Brevo) and BREVO_SENDER_NAME.
// Nothing is sent, and isConfigured is false, until the key and sender address are both set. The address and the key are never logged.
@Component
public class BrevoMailClient {

	private static final KarthiLogger LOGGER = new KarthiLogger(BrevoMailClient.class);
	private static final String URL = "https://api.brevo.com/v3/smtp/email";
	private static final int SECONDS = 20;
	private static final int CREATED = 201;

	private final String apiKey;
	private final String senderEmail;
	private final String senderName;
	private final ObjectMapper json = new ObjectMapper();
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(SECONDS)).build();
	// Posts the JSON body with the key and returns the HTTP status; replaced in tests.
	private final BiFunction<String, String, Integer> post;

	@Autowired
	public BrevoMailClient(@Value("${BREVO_API_KEY:}") String apiKey, @Value("${BREVO_SENDER_EMAIL:}") String senderEmail, @Value("${BREVO_SENDER_NAME:}") String senderName) {
		this.apiKey = apiKey == null ? "" : apiKey.trim();
		this.senderEmail = senderEmail == null ? "" : senderEmail.trim();
		this.senderName = senderName == null ? "" : senderName.trim();
		this.post = this::postJson;
	}

	BrevoMailClient(String apiKey, String senderEmail, String senderName, BiFunction<String, String, Integer> post) {
		this.apiKey = apiKey;
		this.senderEmail = senderEmail;
		this.senderName = senderName;
		this.post = post;
	}

	public boolean isConfigured() {
		return !apiKey.isEmpty() && !senderEmail.isEmpty();
	}

	// True when Brevo accepted the email. False when it is not configured or Brevo refused it.
	public boolean send(String toEmail, String toName, String subject, String text) {
		if (!isConfigured() || toEmail == null || toEmail.isBlank()) {
			return false;
		}
		String body;
		try {
			body = json.writeValueAsString(Map.of("sender", Map.of("name", senderName.isEmpty() ? "Wealth" : senderName, "email", senderEmail), "to", List.of(Map.of("email", toEmail, "name", toName == null ? "" : toName)),
					"subject", subject, "textContent", text));
		} catch (JsonProcessingException e) {
			return false;
		}
		try {
			int status = post.apply(apiKey, body);
			if (status != CREATED) {
				LOGGER.warn("Brevo did not accept the email to " + mask(toEmail) + " | status=" + status);
			}
			return status == CREATED;
		} catch (RuntimeException e) {
			LOGGER.warn("Brevo could not be reached for the email to " + mask(toEmail) + " | " + e.getClass().getSimpleName());
			return false;
		}
	}

	private int postJson(String key, String body) {
		try {
			HttpRequest request = HttpRequest.newBuilder(URI.create(URL)).timeout(Duration.ofSeconds(SECONDS)).header("api-key", key).header("content-type", "application/json")
					.header("accept", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
			return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		} catch (java.io.IOException e) {
			throw new IllegalStateException(e);
		}
	}

	// a***@d***.com: enough to tell two log lines apart, not enough to read the address.
	public static String mask(String email) {
		if (email == null) {
			return "";
		}
		int at = email.indexOf('@');
		int dot = email.lastIndexOf('.');
		if (at < 1 || dot < at) {
			return "***";
		}
		return email.charAt(0) + "***@" + email.charAt(at + 1) + "***" + email.substring(dot);
	}
}
