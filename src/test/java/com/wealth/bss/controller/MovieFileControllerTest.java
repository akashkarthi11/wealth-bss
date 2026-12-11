package com.wealth.bss.controller;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class MovieFileControllerTest {

	private static final long MB = 1024 * 1024;

	@Test
	void noRangeMeansTheWholeFile() {
		assertArrayEquals(new long[] { 0, 99 }, MovieFileController.bounds(null, 100));
	}

	@Test
	void readsFirstLastOpenEndedAndTailRanges() {
		assertArrayEquals(new long[] { 10, 19 }, MovieFileController.bounds("bytes=10-19", 100));
		assertArrayEquals(new long[] { 90, 99 }, MovieFileController.bounds("bytes=90-", 100));
		assertArrayEquals(new long[] { 90, 99 }, MovieFileController.bounds("bytes=-10", 100));
		assertArrayEquals(new long[] { 0, 99 }, MovieFileController.bounds("bytes=0-5000", 100));
	}

	@Test
	void aSliceIsNeverLargerThanTheSliceSize() {
		assertArrayEquals(new long[] { 0, 16 * MB - 1 }, MovieFileController.bounds("bytes=0-", 5000 * MB));
	}

	@Test
	void badOrImpossibleRangesAreRefused() {
		assertNull(MovieFileController.bounds("bytes=100-200", 100));
		assertNull(MovieFileController.bounds("bytes=20-10", 100));
		assertNull(MovieFileController.bounds("bytes=0-1,5-6", 100));
		assertNull(MovieFileController.bounds("items=0-1", 100));
		assertNull(MovieFileController.bounds("bytes=a-b", 100));
		assertNull(MovieFileController.bounds("bytes=0-1", 0));
	}
}
