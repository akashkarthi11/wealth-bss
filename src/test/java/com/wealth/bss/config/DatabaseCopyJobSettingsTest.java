package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DatabaseCopyJobSettingsTest {

	@Test
	void theCopyGoesIntoBothStandbysByDefault() {
		DatabaseCopyJobSettings settings = new DatabaseCopyJobSettings();
		assertEquals("both", settings.current().target());
		assertTrue(settings.copiesToFirst());
		assertTrue(settings.copiesToSecond());
		assertFalse(settings.isCustomised());
	}

	@Test
	void aChosenStandbyIsTheOnlyOneCopiedInto() {
		DatabaseCopyJobSettings settings = new DatabaseCopyJobSettings();
		settings.set(new DatabaseCopyJobSettings.Values(true, "", "second"));
		assertFalse(settings.copiesToFirst());
		assertTrue(settings.copiesToSecond());
		settings.set(new DatabaseCopyJobSettings.Values(true, "", "standby"));
		assertTrue(settings.copiesToFirst());
		assertFalse(settings.copiesToSecond());
		assertTrue(settings.isCustomised());
	}

	@Test
	void onlyTheThreeKnownTargetsAreValid() {
		assertTrue(DatabaseCopyJobSettings.valid(new DatabaseCopyJobSettings.Values(true, "", "both")));
		assertTrue(DatabaseCopyJobSettings.valid(new DatabaseCopyJobSettings.Values(true, "0 7 * * * *", "second")));
		assertFalse(DatabaseCopyJobSettings.valid(new DatabaseCopyJobSettings.Values(true, "", "third")));
		assertFalse(DatabaseCopyJobSettings.valid(new DatabaseCopyJobSettings.Values(true, "", null)));
		assertTrue(DatabaseCopyJobSettings.valid(new DatabaseCopyJobSettings.Values(true, "")));
	}
}
