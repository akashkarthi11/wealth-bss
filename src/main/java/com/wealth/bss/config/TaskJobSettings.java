package com.wealth.bss.config;

import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.logger.KarthiLogger;

// The cron of the BFF task job, set on the Environment screen. Blank means no override: the BFF uses its own env cron. The table wealth_settings keeps it
// (EnvironmentSettings reads it at boot and saves every change); this holds what is in use.
@Component
public class TaskJobSettings {

	private static final KarthiLogger LOGGER = new KarthiLogger(TaskJobSettings.class);

	// One immutable value, swapped whole.
	public record Values(String cron) {
	}

	private volatile Values values = defaults();

	public static Values defaults() {
		return new Values("");
	}

	public Values current() {
		return values;
	}

	public boolean isCustomised() {
		return !values.equals(defaults());
	}

	public void set(Values next) {
		this.values = next;
		LOGGER.info("Task job cron set by an admin");
	}

	public void reset() {
		this.values = defaults();
		LOGGER.info("Task job cron reset: the BFF env cron is used");
	}

	// Blank (no override) or a six-field Spring cron expression.
	public static boolean valid(Values candidate) {
		if (candidate == null || candidate.cron() == null) {
			return false;
		}
		String cron = candidate.cron().trim();
		return cron.isEmpty() || cron.length() <= WealthServiceConstants.TASK_JOB_CRON_MAX_LENGTH && CronExpression.isValidExpression(cron);
	}
}
