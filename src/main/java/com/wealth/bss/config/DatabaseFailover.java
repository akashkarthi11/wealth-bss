package com.wealth.bss.config;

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

	public DatabaseFailover(PostgresEndpoint postgres, @Value("${WEALTH_FALLBACK_JDBC_URL:}") String url, @Value("${WEALTH_FALLBACK_DB_USERNAME:}") String username,
			@Value("${WEALTH_FALLBACK_DB_PASSWORD:}") String password) {
		this.postgres = postgres;
		String trimmed = url == null ? "" : url.trim();
		this.url = trimmed.startsWith("postgresql://") ? "jdbc:" + trimmed : trimmed;
		this.username = username == null ? "" : username;
		this.password = password == null ? "" : password;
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

	// Whether the standby answers with its own address and sign-in (a live probe, not a cached value).
	public boolean isStandbyUp() {
		return isConfigured() && postgres.canConnect(url, username, password);
	}

	public boolean isPrimaryActive() {
		return !primaryOff;
	}

	public boolean isStandbyActive() {
		return !standbyOff;
	}

	// Admin switch (kept in memory; a restart turns both on). Off serves every query from the standby, read-only.
	public synchronized boolean setPrimaryActive(boolean on) {
		if (on) {
			if (!postgres.isPrimaryUp()) {
				return false;
			}
			postgres.restorePrimary();
			failures = 0;
			primaryOff = false;
		} else {
			postgres.fallbackTo(url, username, password);
			primaryOff = true;
		}
		return true;
	}

	// Off stops the automatic switch to the standby and the copy into it.
	public synchronized void setStandbyActive(boolean on) {
		standbyOff = !on;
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

	// One probe of the main database; three misses in a row switch to the standby, one hit while on the standby switches back.
	@Scheduled(fixedDelayString = "${WEALTH_FALLBACK_CHECK_MILLIS:15000}", initialDelayString = "${WEALTH_FALLBACK_CHECK_MILLIS:15000}")
	public synchronized void check() {
		if (!isConfigured()) {
			return;
		}
		if (primaryOff) {
			if (!postgres.isOnFallback()) {
				postgres.fallbackTo(url, username, password);
			}
			return;
		}
		if (standbyOff) {
			return;
		}
		boolean up = postgres.isPrimaryUp();
		if (postgres.isOnFallback()) {
			if (up) {
				postgres.restorePrimary();
				failures = 0;
				LOGGER.warn("The main database answers again; queries use it, no longer the standby");
			}
			return;
		}
		failures = up ? 0 : failures + 1;
		if (failures >= FAILURES_BEFORE_SWITCH) {
			postgres.fallbackTo(url, username, password);
			LOGGER.warn("The main database did not answer " + failures + " times in a row; queries now use the standby, read-only");
		}
	}
}
