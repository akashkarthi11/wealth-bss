package com.wealth.bss.config;

import java.time.Instant;

import org.springframework.stereotype.Component;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.logger.KarthiLogger;

// The settings of the news research job: on or off and how often it runs (hours). The table wealth_settings keeps them (EnvironmentSettings reads them at boot and saves every change); this holds
// what is in use, and how the last run ended (in memory, for the Environment screen).
@Component
public class ResearchJobSettings {

	private static final KarthiLogger LOGGER = new KarthiLogger(ResearchJobSettings.class);

	// One immutable set, swapped whole, so a tick never sees half of a change.
	public record Values(boolean enabled, int intervalHours) {
	}

	private volatile Values values = defaults();
	private volatile Instant lastRunAt;
	private volatile String lastNote;

	public static Values defaults() {
		return new Values(true, WealthServiceConstants.RESEARCH_JOB_DEFAULT_HOURS);
	}

	public Values current() {
		return values;
	}

	public boolean isCustomised() {
		return !values.equals(defaults());
	}

	public void set(Values next) {
		this.values = next;
		LOGGER.info("News research job settings set: " + (next.enabled() ? "on" : "off") + ", every " + next.intervalHours() + " hours");
	}

	public void reset() {
		this.values = defaults();
		LOGGER.info("News research job settings reset to the deployed ones");
	}

	public static boolean valid(Values candidate) {
		return candidate != null && candidate.intervalHours() >= WealthServiceConstants.RESEARCH_JOB_MIN_HOURS && candidate.intervalHours() <= WealthServiceConstants.RESEARCH_JOB_MAX_HOURS;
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
