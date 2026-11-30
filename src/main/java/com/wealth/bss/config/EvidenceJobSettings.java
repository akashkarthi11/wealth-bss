package com.wealth.bss.config;

import java.time.Instant;

import org.springframework.stereotype.Component;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.logger.KarthiLogger;

// The settings of the daily stock evidence job: on or off and the time it starts each weekday (IST). The table wealth_settings keeps them (EnvironmentSettings reads them at boot and saves
// every change); this holds what is in use, and how the last run ended (in memory, for the Environment screen).
@Component
public class EvidenceJobSettings {

	private static final KarthiLogger LOGGER = new KarthiLogger(EvidenceJobSettings.class);

	// One immutable set, swapped whole, so a tick never sees half of a change.
	public record Values(boolean enabled, int runHour, int runMinute) {
		public int minuteOfDay() {
			return runHour * 60 + runMinute;
		}
	}

	private volatile Values values = defaults();
	private volatile Instant lastRunAt;
	private volatile String lastNote;

	public static Values defaults() {
		return new Values(true, WealthServiceConstants.EVIDENCE_JOB_DEFAULT_HOUR, WealthServiceConstants.EVIDENCE_JOB_DEFAULT_MINUTE);
	}

	public Values current() {
		return values;
	}

	public boolean isCustomised() {
		return !values.equals(defaults());
	}

	public void set(Values next) {
		this.values = next;
		LOGGER.info("Stock evidence job settings set: " + (next.enabled() ? "on" : "off"));
	}

	public void reset() {
		this.values = defaults();
		LOGGER.info("Stock evidence job settings reset to the deployed ones");
	}

	// A time inside the allowed hours (after the close).
	public static boolean valid(Values candidate) {
		if (candidate == null || candidate.runHour() < 0 || candidate.runHour() > 23 || candidate.runMinute() < 0 || candidate.runMinute() > 59) {
			return false;
		}
		return candidate.minuteOfDay() >= WealthServiceConstants.EVIDENCE_JOB_EARLIEST_MINUTE_OF_DAY && candidate.minuteOfDay() <= WealthServiceConstants.EVIDENCE_JOB_LATEST_MINUTE_OF_DAY;
	}

	public void finished(Instant at, String note) {
		this.lastRunAt = at;
		this.lastNote = note;
	}

	public Instant lastRunAt() {
		return lastRunAt;
	}

	public String lastNote() {
		return lastNote;
	}
}
