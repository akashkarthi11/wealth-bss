package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class PayeeKeyTest {

	@Test
	void theSamePayeeWithDifferentReferenceNumbersGivesOneKey() {
		assertEquals("swiggy order", PayeeKey.of("SWIGGY*ORDER 8841"));
		assertEquals("swiggy order", PayeeKey.of("Swiggy*Order 9920"));
	}

	@Test
	void wordsThatNameTheWayOfPayingAreDropped() {
		assertEquals("zepto", PayeeKey.of("UPI/412345678901/Zepto/ybl"));
		assertEquals("rahul sharma", PayeeKey.of("UPI-RAHUL SHARMA-9876543210@okaxis"));
		assertEquals("awfis", PayeeKey.of("POS AWFIS 55231 DEBIT"));
	}

	@Test
	void onlyTheFirstThreeWordsCountAndDifferentPayeesStayApart() {
		assertEquals("amazon pay india", PayeeKey.of("Amazon Pay India Private Limited"));
		assertNotEquals(PayeeKey.of("Swiggy Instamart"), PayeeKey.of("Swiggy Order"));
	}

	@Test
	void nothingLeftGivesNoKey() {
		assertNull(PayeeKey.of(null));
		assertNull(PayeeKey.of("   "));
		assertNull(PayeeKey.of("UPI 123456 7890"));
	}

	@Test
	void nonEnglishLettersAreKept() {
		assertEquals("கடை", PayeeKey.of("கடை 123"));
	}
}
