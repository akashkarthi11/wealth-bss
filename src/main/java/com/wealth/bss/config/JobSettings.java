package com.wealth.bss.config;

import java.util.Arrays;
import java.util.List;

import org.springframework.stereotype.Component;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.logger.KarthiLogger;

// The settings of the timed Angel One fetch: on or off, the interval a user has until they pick one, the intervals they may pick, and the holiday guard
// (identical holdings in this many runs over this many minutes pause a user for the day). The table wealth_settings keeps them (EnvironmentSettings reads them at boot
// and saves every change); this holds what is in use. The deployed defaults are in WealthServiceConstants.
@Component
public class JobSettings {

	private static final KarthiLogger LOGGER = new KarthiLogger(JobSettings.class);

	// One immutable set, swapped whole, so a tick never sees half of a change.
	public record Values(boolean enabled, int defaultMinutes, List<Integer> minutes, int holidayRuns, int holidayMinutes) {
	}

	private volatile Values values = defaults();

	public static Values defaults() {
		return new Values(true, WealthServiceConstants.BROKER_INTERVAL_DEFAULT, Arrays.stream(WealthServiceConstants.BROKER_INTERVALS).boxed().toList(),
				WealthServiceConstants.BROKER_UNCHANGED_RUNS, (int) (WealthServiceConstants.BROKER_UNCHANGED_MILLIS / 60_000L));
	}

	public Values current() {
		return values;
	}

	public boolean isCustomised() {
		return !values.equals(defaults());
	}

	public void set(Values next) {
		this.values = next;
		LOGGER.info("Angel One fetch job settings changed by an admin: " + (next.enabled() ? "on" : "off"));
	}

	public void reset() {
		this.values = defaults();
		LOGGER.info("Angel One fetch job settings reset to the deployed ones");
	}

	// A set is usable when the intervals are some of the supported ones (no repeats), the default is one of them and the holiday guard is in range.
	public static boolean valid(Values candidate) {
		if (candidate == null || candidate.minutes() == null || candidate.minutes().isEmpty() || candidate.minutes().size() != candidate.minutes().stream().distinct().count()) {
			return false;
		}
		boolean supported = candidate.minutes().stream().allMatch(minutes -> minutes != null && Arrays.stream(WealthServiceConstants.BROKER_INTERVALS).anyMatch(one -> one == minutes));
		return supported && candidate.minutes().contains(candidate.defaultMinutes())
				&& candidate.holidayRuns() >= WealthServiceConstants.JOB_HOLIDAY_RUNS_MIN && candidate.holidayRuns() <= WealthServiceConstants.JOB_HOLIDAY_RUNS_MAX
				&& candidate.holidayMinutes() >= WealthServiceConstants.JOB_HOLIDAY_MINUTES_MIN && candidate.holidayMinutes() <= WealthServiceConstants.JOB_HOLIDAY_MINUTES_MAX;
	}

	public boolean allowed(int minutes) {
		return values.minutes().contains(minutes);
	}

	// The saved interval if it is still allowed, else the default.
	public int intervalOr(int savedMinutes) {
		return allowed(savedMinutes) ? savedMinutes : values.defaultMinutes();
	}
}
