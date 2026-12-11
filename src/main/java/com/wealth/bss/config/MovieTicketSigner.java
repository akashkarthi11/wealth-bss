package com.wealth.bss.config;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.wealth.common.logger.KarthiLogger;

// Signs the short-lived tickets the browser sends to the movie address (HMAC-SHA256, key derived from WEALTH_CONFIG_KEY). Without that key no ticket is issued or accepted.
@Component
public class MovieTicketSigner {

	private static final KarthiLogger LOGGER = new KarthiLogger(MovieTicketSigner.class);
	private static final String ALGORITHM = "HmacSHA256";

	// What a good ticket says: what it is for, the movie, the user it was issued to and when it ends (epoch seconds).
	public record Ticket(String scope, String movieId, String userId, long expiresAt) {
	}

	private final byte[] key;

	public MovieTicketSigner(@Value("${WEALTH_CONFIG_KEY:}") String configKey) {
		byte[] derived = null;
		if (configKey != null && !configKey.isBlank()) {
			try {
				derived = MessageDigest.getInstance("SHA-256").digest(("wealth-movie-ticket:" + configKey.trim()).getBytes(StandardCharsets.UTF_8));
			} catch (GeneralSecurityException e) {
				LOGGER.warn("Movie tickets are off: " + e.getClass().getSimpleName());
			}
		}
		this.key = derived;
	}

	public boolean available() {
		return key != null;
	}

	// Returns null when there is no key.
	public String issue(String scope, String movieId, String userId, Duration lifetime) {
		if (key == null) {
			return null;
		}
		long expires = System.currentTimeMillis() / 1000 + lifetime.toSeconds();
		String payload = Base64.getUrlEncoder().withoutPadding().encodeToString((scope + "|" + movieId + "|" + userId + "|" + expires).getBytes(StandardCharsets.UTF_8));
		return payload + "." + sign(payload);
	}

	// Returns null when the ticket is missing, altered, malformed or past its end.
	public Ticket verify(String token) {
		if (key == null || token == null) {
			return null;
		}
		int dot = token.indexOf('.');
		if (dot <= 0) {
			return null;
		}
		String payload = token.substring(0, dot);
		if (!MessageDigest.isEqual(sign(payload).getBytes(StandardCharsets.UTF_8), token.substring(dot + 1).getBytes(StandardCharsets.UTF_8))) {
			return null;
		}
		try {
			String[] parts = new String(Base64.getUrlDecoder().decode(payload), StandardCharsets.UTF_8).split("\\|");
			long expires = Long.parseLong(parts[3]);
			return parts.length == 4 && expires > System.currentTimeMillis() / 1000 ? new Ticket(parts[0], parts[1], parts[2], expires) : null;
		} catch (RuntimeException e) {
			return null;
		}
	}

	private String sign(String payload) {
		try {
			Mac mac = Mac.getInstance(ALGORITHM);
			mac.init(new SecretKeySpec(key, ALGORITHM));
			return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("Movie ticket signing failed");
		}
	}
}
