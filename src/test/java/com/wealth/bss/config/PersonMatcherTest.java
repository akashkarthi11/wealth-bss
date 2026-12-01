package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class PersonMatcherTest {

	private static final String LAVANYA = "p-lavanya";
	private static final String ARUN = "p-arun";
	private static final String ARUN_KUMAR = "p-arun-kumar";

	private PersonMatcher matcher() {
		return new PersonMatcher().add("lavanya", LAVANYA).add("arun s", ARUN).add("arun kumar", ARUN_KUMAR).add("lav@okaxis", LAVANYA);
	}

	@Test
	void aNameInsideAFullDescriptionMatches() {
		assertEquals(LAVANYA, matcher().find("Received from Lavanya (UPI ref 123456; transaction SBI123)"));
		assertEquals(LAVANYA, matcher().find("LAVANYA"));
		assertEquals(ARUN, matcher().find("Transfer received from Mr Arun S via PhonePe"));
	}

	@Test
	void aNameMustBeWholeWords() {
		assertNull(matcher().find("Lavanyas Bakery"));
		assertNull(new PersonMatcher().add("ann", "p-ann").find("Joanne Stores"));
	}

	@Test
	void aUpiIdMatchesEvenWhenTheNameDoesNot() {
		assertEquals(LAVANYA, matcher().find("UPI/123456/lav@okaxis/payment"));
	}

	@Test
	void theLongestMatchWinsAndAnEqualTieBetweenPeopleIsNoMatch() {
		PersonMatcher m = new PersonMatcher().add("arun", ARUN).add("arun kumar", ARUN_KUMAR);
		assertEquals(ARUN_KUMAR, m.find("Received from Arun Kumar"));
		PersonMatcher tie = new PersonMatcher().add("sam lee", "p1").add("sam lee", "p2");
		assertNull(tie.find("Received from Sam Lee"));
		assertEquals("p1", new PersonMatcher().add("sam lee", "p1").add("sam lee", "p1").find("Sam Lee"));
	}

	@Test
	void shortNamesBlanksAndNothingAreIgnored() {
		PersonMatcher m = new PersonMatcher().add("jo", "p-jo").add("", "p-x").add(null, "p-y");
		assertNull(m.find("Received from Jo"));
		assertNull(matcher().find(null));
		assertNull(matcher().find("   "));
		assertNull(matcher().find("Salary credit"));
	}

	@Test
	void theFirstUpiIdOfATextIsFound() {
		assertEquals("arun.s@okhdfcbank", PersonMatcher.upiIn("UPI/Arun S/Arun.S@OkHdfcBank/ref 1"));
		assertNull(PersonMatcher.upiIn("Received from Arun S"));
		assertNull(PersonMatcher.upiIn(null));
	}
}
