package com.wealth.bss.config;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.wealth.common.logger.KarthiLogger;

// Watches the main database and, when it stops answering, serves every query from the standby (read-only) until the main one is back.
// Off when WEALTH_FALLBACK_JDBC_URL is empty. The standby copy is refilled by the hourly database copy job.
@Component
@ConditionalOnProperty(name = "wealth.jdbc.url")
public class DatabaseFailover {

	private static final KarthiLogger LOGGER = new KarthiLogger(DatabaseFailover.class);
	static final int FAILURES_BEFORE_SWITCH = 3;

	private final PostgresEndpoint postgres;
	private final String url;
	private final String username;
	private final String password;
	private int failures;
	private boolean primaryOff;
	private boolean standbyOff;
	private boolean secondOff;
	private int active;

	private final String url2;
	private final String username2;
	private final String password2;

	public DatabaseFailover(PostgresEndpoint postgres, String url, String username, String password) {
		this(postgres, url, username, password, "", "", "");
	}

	// The second standby (WEALTH_STANDBY2_*): copied into too, and used only when the first standby does not answer.
	@Autowired
	public DatabaseFailover(PostgresEndpoint postgres, @Value("${WEALTH_FALLBACK_JDBC_URL:}") String url, @Value("${WEALTH_FALLBACK_DB_USERNAME:}") String username,
			@Value("${WEALTH_FALLBACK_DB_PASSWORD:}") String password, @Value("${WEALTH_STANDBY2_JDBC_URL:}") String url2, @Value("${WEALTH_STANDBY2_DB_USERNAME:}") String username2,
			@Value("${WEALTH_STANDBY2_DB_PASSWORD:}") String password2) {
		this.postgres = postgres;
		this.url = jdbc(url);
		this.username = username == null ? "" : username;
		this.password = password == null ? "" : password;
		this.url2 = jdbc(url2);
		this.username2 = username2 == null ? "" : username2;
		this.password2 = password2 == null ? "" : password2;
	}

	private static String jdbc(String url) {
		String trimmed = url == null ? "" : url.trim();
		return trimmed.startsWith("postgresql://") ? "jdbc:" + trimmed : trimmed;
	}

	public boolean isSecondConfigured() {
		return !url2.isEmpty();
	}

	// Whether the second standby answers with its own address and sign-in.
	public boolean isSecondUp() {
		return isSecondConfigured() && postgres.canConnect(url2, username2, password2);
	}

	// Queries are served from the second standby right now.
	public boolean isServingSecond() {
		return active == 2 && postgres.isOnFallback();
	}

	// Either standby is set: the automatic switch has somewhere to go.
	private boolean anyConfigured() {
		return isConfigured() || isSecondConfigured();
	}

	// The standby queries move to: the first when it answers, else the second when it answers, else the first.
	private int pickStandby() {
		if (usable1() && (!usable2() || postgres.canConnect(url, username, password))) {
			return 1;
		}
		if (usable2() && postgres.canConnect(url2, username2, password2)) {
			return 2;
		}
		return usable1() ? 1 : (usable2() ? 2 : (isConfigured() ? 1 : 2));
	}

	private void switchTo(int standby) {
		if (standby == 1) {
			postgres.fallbackTo(url, username, password);
		} else {
			postgres.fallbackTo(url2, username2, password2);
		}
		active = standby;
	}

	private void switchToStandby() {
		switchTo(pickStandby());
	}

	// Serving from one standby that stops answering while the other one does: queries move to the other.
	private void hopIfStandbyDown() {
		if (!usable1() || !usable2() || active == 0 || !postgres.isOnFallback()) {
			return;
		}
		boolean onFirst = active == 1;
		boolean nowUp = onFirst ? postgres.canConnect(url, username, password) : postgres.canConnect(url2, username2, password2);
		if (nowUp) {
			return;
		}
		boolean otherUp = onFirst ? postgres.canConnect(url2, username2, password2) : postgres.canConnect(url, username, password);
		if (otherUp) {
			switchTo(onFirst ? 2 : 1);
			LOGGER.warn("The " + (onFirst ? "first" : "second") + " standby stopped answering; queries now use the " + (onFirst ? "second" : "first") + " standby, read-only");
		}
	}

	// host:port of a JDBC address (port 5432 when none is written); blank when it cannot be read.
	public static String hostPort(String jdbcUrl) {
		java.util.regex.Matcher found = java.util.regex.Pattern.compile("^(?:jdbc:)?postgres(?:ql)?://(?:[^@/]*@)?([^/:?]+)(?::(\\d{1,5}))?(?:[/?].*)?$").matcher(jdbcUrl == null ? "" : jdbcUrl.trim());
		return found.matches() ? found.group(1) + ":" + (found.group(2) == null ? "5432" : found.group(2)) : "";
	}

	public boolean isConfigured() {
		return !url.isEmpty();
	}

	public boolean isOnFallback() {
		return postgres.isOnFallback();
	}

	// Whether the standby answers with its own address and sign-in.
	public boolean isStandbyUp() {
		return isConfigured() && postgres.canConnect(url, username, password);
	}

	public boolean isPrimaryActive() {
		return !primaryOff;
	}

	public boolean isStandbyActive() {
		return !standbyOff;
	}

	public boolean isSecondActive() {
		return !secondOff;
	}

	// A standby the automatic switch and the copy may use: set and switched on.
	private boolean usable1() {
		return isConfigured() && !standbyOff;
	}

	private boolean usable2() {
		return isSecondConfigured() && !secondOff;
	}

	public boolean isAnyStandbyActive() {
		return usable1() || usable2();
	}

	// Admin switch (the two standby switches are saved in wealth_settings, env_switches; this one is not: when it is off the table cannot be read). Off serves every query from the standby, read-only.
	public synchronized boolean setPrimaryActive(boolean on) {
		if (on) {
			if (!postgres.isPrimaryUp()) {
				return false;
			}
			postgres.restorePrimary();
			failures = 0;
			primaryOff = false;
		} else {
			switchToStandby();
			primaryOff = true;
		}
		return true;
	}

	// Off stops the automatic switch to the standby and the copy into it.
	public synchronized void setStandbyActive(boolean on) {
		standbyOff = !on;
		failures = 0;
	}

	// The same for the second standby.
	public synchronized void setSecondActive(boolean on) {
		secondOff = !on;
		failures = 0;
	}

	public String url() {
		return url;
	}

	public String username() {
		return username;
	}

	public String password() {
		return password;
	}

	public String url2() {
		return url2;
	}

	public String username2() {
		return username2;
	}

	public String password2() {
		return password2;
	}

	// One probe of the main database; three misses in a row switch to the standby, one hit while on the standby switches back.
	@Scheduled(fixedDelayString = "${WEALTH_FALLBACK_CHECK_MILLIS:15000}", initialDelayString = "${WEALTH_FALLBACK_CHECK_MILLIS:15000}")
	public synchronized void check() {
		if (!anyConfigured()) {
			return;
		}
		if (primaryOff) {
			if (!postgres.isOnFallback()) {
				switchToStandby();
			} else {
				hopIfStandbyDown();
			}
			return;
		}
		if (!usable1() && !usable2()) {
			return;
		}
		boolean up = postgres.isPrimaryUp();
		if (postgres.isOnFallback()) {
			if (up) {
				postgres.restorePrimary();
				failures = 0;
				LOGGER.warn("The main database answers again; queries use it, no longer the standby");
			} else {
				hopIfStandbyDown();
			}
			return;
		}
		failures = up ? 0 : failures + 1;
		if (failures >= FAILURES_BEFORE_SWITCH) {
			switchToStandby();
			LOGGER.warn("The main database did not answer " + failures + " times in a row; queries now use the standby, read-only");
		}
	}
}
