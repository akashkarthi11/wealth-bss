package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wealth.bss.config.ShareChanges.ShareChange;

class ShareChangesTest {

	private static final LocalDate EX = LocalDate.of(2026, 12, 23);

	private static double factorOf(String subject) {
		return ShareChanges.parse(EX, subject).factor().doubleValue();
	}

	// the subjects are NSE's own texts
	@Test
	void splitsAndBonusesAreReadFromNsesWords() {
		assertEquals(5, factorOf("Face Value Split (Sub-Division) - From Rs 10/- Per Share To Rs 2/- Per Share"), 1e-9);
		assertEquals(10, factorOf("Face Value Split (Sub-Division) - From Rs 10/- Per Share To Re 1/- Per Share"), 1e-9);
		assertEquals(4, factorOf("Bonus 3:1"), 1e-9);
		assertEquals(2, factorOf("Bonus 1:1"), 1e-9);
		assertEquals(1.5, factorOf("Bonus 1:2"), 1e-9);
		assertEquals(0.1, factorOf("Consolidation of Shares - From Re 1/- Per Share To Rs 10/- Per Share"), 1e-9);
		assertEquals(20, factorOf("Bonus 3:1/Face Value Split (Sub-Division) - From Rs 10/- Per Share To Rs 2/- Per Share"), 1e-9);
	}

	@Test
	void dividendsAndMeetingsDoNotTouchTheShareAndADemergerOrAnUnreadableSplitCannotBeCompared() {
		assertNull(ShareChanges.parse(EX, "Dividend - Rs 270 Per Share"));
		assertNull(ShareChanges.parse(EX, "Annual General Meeting/Dividend - Rs 170 Per Share"));
		assertNull(ShareChanges.parse(EX, "Bonus Debentures 1:1"));
		assertNull(ShareChanges.parse(EX, "Demerger").factor());
		assertNull(ShareChanges.parse(EX, "Face Value Split").factor());
		assertNull(ShareChanges.parse(EX, "Bonus Issue").factor());
	}

	@Test
	void onlyAChangeAfterTheFilingAndUpToTheDayCounts() {
		List<ShareChange> bosch = List.of(ShareChanges.parse(EX, "Bonus 3:1"), ShareChanges.parse(EX, "Face Value Split (Sub-Division) - From Rs 10/- Per Share To Rs 2/- Per Share"));
		LocalDate filed = LocalDate.of(2026, 11, 6);
		assertEquals(0, new BigDecimal("20").compareTo(ShareChanges.factor(bosch, filed, EX)));
		assertEquals(0, BigDecimal.ONE.compareTo(ShareChanges.factor(bosch, filed, EX.minusDays(1))), "not in force the day before");
		assertEquals(0, BigDecimal.ONE.compareTo(ShareChanges.factor(bosch, EX, EX.plusDays(9))), "a result filed on the ex-date or later counts the new shares");
		assertEquals("", ShareChanges.inForce(bosch, EX.minusDays(1)));
		assertEquals("2026-12-23x4,2026-12-23x5", ShareChanges.inForce(bosch, EX));
		assertNull(ShareChanges.factor(List.of(ShareChanges.parse(EX, "Demerger")), filed, EX));
	}

	@Test
	void whatIsStoredIsReadBackTheSameAndARowThatCannotBeReadIsNeverTakenAsNothing() throws Exception {
		List<ShareChange> changes = List.of(ShareChanges.parse(EX, "Bonus 3:1"), ShareChanges.parse(EX.plusDays(1), "Demerger"));
		ObjectMapper mapper = new ObjectMapper();
		ObjectNode node = mapper.createObjectNode();
		ShareChanges.write(node.putArray("changes"), changes);
		List<ShareChange> back = ShareChanges.read(mapper.readTree(node.toString()));
		assertEquals(ShareChanges.inForce(changes, EX.plusDays(5)), ShareChanges.inForce(back, EX.plusDays(5)));
		assertEquals("1970-01-01x?", ShareChanges.inForce(ShareChanges.read(mapper.readTree("{\"changes\":[{\"ex_date\":\"soon\"}]}")), EX));
	}

	@Test
	void aStepIsSeenUpAndDownButOnlyInsideTheRange() {
		double[] bosch = { 56100, 56900, 2845, 2900 };
		assertTrue(ShareChanges.steps(bosch, 1, 1.8));
		assertFalse(ShareChanges.steps(bosch, 3, 1.8), "the step is before the range");
		assertTrue(ShareChanges.steps(new double[] { 10, 100 }, 1, 1.8));
		assertFalse(ShareChanges.steps(new double[] { 900.5, 655.95 }, 1, 1.8), "a real one-day fall of 27%");
		assertFalse(ShareChanges.steps(new double[0], 1, 1.3));
	}
}
