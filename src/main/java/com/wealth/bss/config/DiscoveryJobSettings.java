package com.wealth.bss.config;

import org.springframework.stereotype.Component;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.logger.KarthiLogger;

// AI Discover's daily debate cap. The table wealth_settings keeps it (EnvironmentSettings reads it at boot and saves every change); this holds what is in use (in memory, for the Environment screen).
@Component
public class DiscoveryJobSettings {

	private static final KarthiLogger LOGGER = new KarthiLogger(DiscoveryJobSettings.class);

	public record Values(int maxDebatesPerDay) {
	}

	private volatile Values values = defaults();

	public static Values defaults() {
		return new Values(WealthServiceConstants.DISCOVERY_JOB_DEFAULT_DEBATES);
	}

	public Values current() {
		return values;
	}

	public boolean isCustomised() {
		return !values.equals(defaults());
	}

	public void set(Values next) {
		this.values = next;
		LOGGER.info("AI Discover's daily debate cap set: " + next.maxDebatesPerDay());
	}

	public void reset() {
		this.values = defaults();
		LOGGER.info("AI Discover's daily debate cap reset to the deployed one");
	}

	public static boolean valid(Values candidate) {
		return candidate != null && candidate.maxDebatesPerDay() >= WealthServiceConstants.DISCOVERY_JOB_MIN_DEBATES && candidate.maxDebatesPerDay() <= WealthServiceConstants.DISCOVERY_JOB_MAX_DEBATES;
	}
}
