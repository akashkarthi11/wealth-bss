package com.wealth.bss.config;

import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.logger.KarthiLogger;

// The cron of the standby database copy job, set on the Environment screen. Blank means no override: the BFF uses its own env cron (WEALTH_DATABASE_COPY_CRON). The table wealth_settings
// keeps it (EnvironmentSettings reads it at boot and saves every change); this holds what is in use.
@Component
public class DatabaseCopyJobSettings {

	private static final KarthiLogger LOGGER = new KarthiLogger(DatabaseCopyJobSettings.class);

	// One immutable value, swapped whole.
	public static final String TARGET_STANDBY = "standby";
	public static final String TARGET_SECOND = "second";
	public static final String TARGET_BOTH = "both";

	// target: which standby the copy goes into (standby, second or both).
	public record Values(boolean enabled, String cron, String target) {
		public Values(boolean enabled, String cron) {
			this(enabled, cron, TARGET_BOTH);
		}
	}

	private volatile Values values = defaults();

	public static Values defaults() {
		return new Values(true, "", TARGET_BOTH);
	}

	public boolean copiesToFirst() {
		return !TARGET_SECOND.equals(values.target());
	}

	public boolean copiesToSecond() {
		return !TARGET_STANDBY.equals(values.target());
	}

	public Values current() {
		return values;
	}

	public boolean isCustomised() {
		return !values.equals(defaults());
	}

	public void set(Values next) {
		this.values = next;
		LOGGER.info("Database copy job settings set by an admin: " + (next.enabled() ? "on" : "off"));
	}

	public void reset() {
		this.values = defaults();
		LOGGER.info("Database copy job settings reset: the BFF env cron is used");
	}

	// Blank (no override) or a six-field Spring cron expression.
	public static boolean valid(Values candidate) {
		if (candidate == null || candidate.cron() == null || !(TARGET_STANDBY.equals(candidate.target()) || TARGET_SECOND.equals(candidate.target()) || TARGET_BOTH.equals(candidate.target()))) {
			return false;
		}
		String cron = candidate.cron().trim();
		return cron.isEmpty() || cron.length() <= WealthServiceConstants.DATABASE_COPY_JOB_CRON_MAX_LENGTH && CronExpression.isValidExpression(cron);
	}
}
