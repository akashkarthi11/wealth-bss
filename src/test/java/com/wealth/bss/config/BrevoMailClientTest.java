package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

// The Brevo sender with the HTTP call replaced: nothing is sent until the key and sender are set, and only a 201 counts as sent.
class BrevoMailClientTest {

	@Test
	void nothingIsSentUntilTheKeyAndTheSenderAreSet() {
		List<String> posted = new ArrayList<>();
		BrevoMailClient noKey = new BrevoMailClient("", "me@example.com", "Me", (key, body) -> {
			posted.add(body);
			return 201;
		});
		BrevoMailClient noSender = new BrevoMailClient("k", "", "Me", (key, body) -> {
			posted.add(body);
			return 201;
		});

		assertFalse(noKey.isConfigured());
		assertFalse(noSender.isConfigured());
		assertFalse(noKey.send("a@b.com", "A", "s", "t"));
		assertFalse(noSender.send("a@b.com", "A", "s", "t"));
		assertTrue(posted.isEmpty());
	}

	@Test
	void anAcceptedEmailCarriesTheSenderTheRecipientAndTheText() {
		List<String> posted = new ArrayList<>();
		BrevoMailClient client = new BrevoMailClient("secret-key", "me@example.com", "Me", (key, body) -> {
			posted.add(key + "|" + body);
			return 201;
		});

		assertTrue(client.isConfigured());
		assertTrue(client.send("arun@example.com", "Arun S", "Reminder", "Hi Arun"));
		assertEquals(1, posted.size());
		assertTrue(posted.get(0).startsWith("secret-key|"));
		assertTrue(posted.get(0).contains("\"email\":\"arun@example.com\""));
		assertTrue(posted.get(0).contains("\"email\":\"me@example.com\""));
		assertTrue(posted.get(0).contains("\"textContent\":\"Hi Arun\""));
	}

	@Test
	void aRefusedOrUnreachableSendCountsAsNotSent() {
		BrevoMailClient refused = new BrevoMailClient("k", "me@example.com", "Me", (key, body) -> 400);
		BrevoMailClient down = new BrevoMailClient("k", "me@example.com", "Me", (key, body) -> {
			throw new IllegalStateException("no route");
		});

		assertFalse(refused.send("a@b.com", "A", "s", "t"));
		assertFalse(down.send("a@b.com", "A", "s", "t"));
		assertFalse(refused.send(" ", "A", "s", "t"), "no address, nothing to send");
	}

	@Test
	void anAddressIsMaskedForTheLog() {
		assertEquals("a***@e***.com", BrevoMailClient.mask("arun@example.com"));
		assertEquals("***", BrevoMailClient.mask("nonsense"));
		assertEquals("", BrevoMailClient.mask(null));
	}
}
