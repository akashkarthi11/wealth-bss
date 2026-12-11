package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

import org.junit.jupiter.api.Test;

class MovieTicketSignerTest {

	private static final String MOVIE = "11111111-2222-3333-4444-555555555555";

	@Test
	void aGoodTicketVerifiesAndCarriesItsParts() {
		MovieTicketSigner signer = new MovieTicketSigner("some-config-key");
		MovieTicketSigner.Ticket ticket = signer.verify(signer.issue("watch", MOVIE, "7", Duration.ofMinutes(5)));
		assertNotNull(ticket);
		assertEquals("watch", ticket.scope());
		assertEquals(MOVIE, ticket.movieId());
		assertEquals("7", ticket.userId());
	}

	@Test
	void alteredExpiredOrForeignTicketsAreRefused() {
		MovieTicketSigner signer = new MovieTicketSigner("some-config-key");
		String token = signer.issue("watch", MOVIE, "7", Duration.ofMinutes(5));
		assertNull(signer.verify(token + "x"));
		assertNull(signer.verify("x" + token));
		assertNull(signer.verify(null));
		assertNull(signer.verify("nodot"));
		assertNull(signer.verify(signer.issue("watch", MOVIE, "7", Duration.ofSeconds(-5))));
		assertNull(new MovieTicketSigner("another-key").verify(token));
	}

	@Test
	void withoutTheKeyNothingIsIssuedOrAccepted() {
		MovieTicketSigner signer = new MovieTicketSigner("");
		assertFalse(signer.available());
		assertNull(signer.issue("watch", MOVIE, "7", Duration.ofMinutes(5)));
		assertTrue(new MovieTicketSigner("k").available());
		assertNull(signer.verify("a.b"));
	}
}
