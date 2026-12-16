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
	// defaultMinutes and minutes are for the bank alerts read; the statement ones are for the statements read.
	public record Values(boolean enabled, int defaultMinutes, List<Integer> minutes, int statementDefaultMinutes, List<Integer> statementMinutes) {

		// The statements follow the alerts until they are set apart.
		public Values(boolean enabled, int defaultMinutes, List<Integer> minutes) {
			this(enabled, defaultMinutes, minutes, defaultMinutes, minutes);
		}
	}

	private volatile Values values = defaults();

	// From a saved or sent set: a statement list or default left out follows the alerts one.
	public static Values of(boolean enabled, int defaultMinutes, List<Integer> minutes, Integer statementDefaultMinutes, List<Integer> statementMinutes) {
		return new Values(enabled, defaultMinutes, minutes, statementDefaultMinutes == null ? defaultMinutes : statementDefaultMinutes, statementMinutes == null ? minutes : statementMinutes);
	}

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
		return candidate != null && validList(candidate.minutes(), candidate.defaultMinutes()) && validList(candidate.statementMinutes(), candidate.statementDefaultMinutes());
	}

	private static boolean validList(List<Integer> minutes, int defaultMinutes) {
		if (minutes == null || minutes.isEmpty() || minutes.size() != minutes.stream().distinct().count()) {
			return false;
		}
		boolean supported = minutes.stream().allMatch(one -> one != null && Arrays.stream(WealthServiceConstants.GMAIL_INTERVALS).anyMatch(known -> known == one));
		return supported && minutes.contains(defaultMinutes);
	}

	public boolean allowed(int minutes) {
		return values.minutes().contains(minutes);
	}

	public boolean allowedForStatements(int minutes) {
		return values.statementMinutes().contains(minutes);
	}

	// The saved interval if it is still allowed, else the default.
	public int intervalOr(int savedMinutes) {
		return allowed(savedMinutes) ? savedMinutes : values.defaultMinutes();
	}

	public int statementIntervalOr(int savedMinutes) {
		return allowedForStatements(savedMinutes) ? savedMinutes : values.statementDefaultMinutes();
	}
}
