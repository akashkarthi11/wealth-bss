package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

// The one-time code of the standard authenticator, checked against the SHA-1 test values of RFC 6238 (secret "12345678901234567890"; the RFC lists 8 digits, the last 6 are used here).
class UpstoxTotpTest {

	private static final String SECRET = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";

	@Test
	void theCodeMatchesTheRfc6238TestValues() {
		assertEquals("287082", UpstoxClient.totpCode(SECRET, 59_000L));
		assertEquals("081804", UpstoxClient.totpCode(SECRET, 1_111_111_109_000L));
		assertEquals("050471", UpstoxClient.totpCode(SECRET, 1_111_111_111_000L));
		assertEquals("005924", UpstoxClient.totpCode(SECRET, 1_234_567_890_000L));
	}

	@Test
	void theSecretMayHaveSpacesDashesAndLowerCaseAndAnythingElseIsRefused() {
		assertEquals(UpstoxClient.totpCode(SECRET, 59_000L), UpstoxClient.totpCode("gezd gnbv-gy3t qojq gezd gnbv gy3t qojq", 59_000L));
		UpstoxClient.Failure bad = assertThrows(UpstoxClient.Failure.class, () -> UpstoxClient.totpCode("not base32 !", 0L));
		assertTrue(bad.refused());
		assertThrows(UpstoxClient.Failure.class, () -> UpstoxClient.totpCode("", 0L));
	}
}
