package com.wealth.bss.config;

import java.util.Arrays;
import java.util.List;

import org.springframework.stereotype.Component;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.logger.KarthiLogger;

// The settings of the timed Gmail read (bank alert mails and statements): on or off, the interval a user has until they pick one, and the intervals they may pick.
// The table wealth_settings keeps them (EnvironmentSettings reads them at boot and saves every change); this holds what is in use.
@Component
public class GmailJobSettings {

	private static final KarthiLogger LOGGER = new KarthiLogger(GmailJobSettings.class);

	// One immutable set, swapped whole, so a tick never sees half of a change.
	public record Values(boolean enabled, int defaultMinutes, List<Integer> minutes) {
	}

	private volatile Values values = defaults();

	public static Values defaults() {
		return new Values(true, WealthServiceConstants.GMAIL_INTERVAL_DEFAULT, Arrays.stream(WealthServiceConstants.GMAIL_INTERVALS).boxed().toList());
	}

	public Values current() {
		return values;
	}

	public boolean isCustomised() {
		return !values.equals(defaults());
	}

	public void set(Values next) {
		this.values = next;
		LOGGER.info("Gmail timed read settings changed by an admin: " + (next.enabled() ? "on" : "off"));
	}

	public void reset() {
		this.values = defaults();
		LOGGER.info("Gmail timed read settings reset to the deployed ones");
	}

	// A set is usable when the intervals are some of the supported ones (no repeats) and the default is one of them.
	public static boolean valid(Values candidate) {
		if (candidate == null || candidate.minutes() == null || candidate.minutes().isEmpty() || candidate.minutes().size() != candidate.minutes().stream().distinct().count()) {
			return false;
		}
		boolean supported = candidate.minutes().stream().allMatch(minutes -> minutes != null && Arrays.stream(WealthServiceConstants.GMAIL_INTERVALS).anyMatch(one -> one == minutes));
		return supported && candidate.minutes().contains(candidate.defaultMinutes());
	}

	public boolean allowed(int minutes) {
		return values.minutes().contains(minutes);
	}

	// The saved interval if it is still allowed, else the default.
	public int intervalOr(int savedMinutes) {
		return allowed(savedMinutes) ? savedMinutes : values.defaultMinutes();
	}
}
