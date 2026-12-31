package com.wealth.bss.config;

import java.net.URI;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.stereotype.Component;

import com.wealth.common.logger.KarthiLogger;

// The Redis host, port, user and password the BSS uses. An admin can point the first Redis elsewhere or change its sign-in; the database and TLS setting
// stay as deployed. An optional second Redis can stand in for it: each has its own Active / Inactive switch and the first one that is active is used.
// The password is never returned or logged. The address is kept in memory (a restart returns to the deployed one); the switches are saved in wealth_settings.
@Component
public class RedisEndpoint {

	private static final KarthiLogger LOGGER = new KarthiLogger(RedisEndpoint.class);

	private final LettuceConnectionFactory factory;
	private final boolean configured;
	private final String defaultHost;
	private final int defaultPort;
	private final String defaultUsername;
	private final RedisPassword defaultPassword;
	private String host1;
	private int port1;
	private String username1;
	private RedisPassword password1;
	private volatile boolean credentialsChanged;
	// The second Redis, from its own deployed URL. Blank means there is none.
	private final String host2;
	private final int port2;
	private final String username2;
	private final RedisPassword password2;
	// The Active / Inactive switches. With both inactive nothing reads or writes Redis (cache, login limits, the sync lock). Saved in wealth_settings (env_switches).
	private volatile boolean firstOn = true;
	private volatile boolean secondOn = true;
	// Which Redis the live connection points at now: 1, 2 or 0 (neither).
	private volatile int applied = 1;
	// Every Redis call holds the gate and a change of the connection holds it alone, so no call is inside while it is stopped and started.
	private final ReentrantReadWriteLock gate = new ReentrantReadWriteLock();
	private volatile boolean changing;
	// How long a change waits for the calls that are still running.
	long drainMillis = 5000;

	public RedisEndpoint(RedisConnectionFactory connectionFactory, String url) {
		this(connectionFactory, url, "");
	}

	@Autowired
	public RedisEndpoint(RedisConnectionFactory connectionFactory, @Value("${spring.data.redis.url:}") String url, @Value("${WEALTH_REDIS2_URL:}") String secondUrl) {
		if (!(connectionFactory instanceof LettuceConnectionFactory lettuce)) {
			throw new IllegalStateException("The BSS expects a Lettuce Redis connection");
		}
		this.factory = lettuce;
		this.configured = url != null && !url.isBlank();
		RedisStandaloneConfiguration config = lettuce.getStandaloneConfiguration();
		this.defaultHost = lettuce.getHostName();
		this.defaultPort = lettuce.getPort();
		this.defaultUsername = config.getUsername();
		this.defaultPassword = config.getPassword();
		this.host1 = defaultHost;
		this.port1 = defaultPort;
		this.username1 = defaultUsername;
		this.password1 = defaultPassword;
		URI second = parse(secondUrl);
		this.host2 = second == null ? null : second.getHost();
		this.port2 = second == null || second.getPort() < 0 ? 6379 : second.getPort();
		String[] login = second == null || second.getUserInfo() == null ? new String[0] : second.getUserInfo().split(":", 2);
		this.username2 = login.length > 0 && !login[0].isEmpty() ? login[0] : null;
		this.password2 = login.length > 1 ? RedisPassword.of(login[1]) : RedisPassword.none();
	}

	private static URI parse(String text) {
		if (text == null || text.isBlank()) {
			return null;
		}
		try {
			URI uri = URI.create(text.trim());
			return uri.getHost() == null ? null : uri;
		} catch (IllegalArgumentException e) {
			LOGGER.warn("The second Redis address is not a valid URL and is ignored");
			return null;
		}
	}

	public boolean isConfigured() {
		return configured;
	}

	// True while some Redis is active and in use; false for the moment its connection is being changed.
	public boolean isEnabled() {
		return serving() != 0 && !changing;
	}

	// Runs one Redis call. While the connection is being changed it fails at once, so the caller uses its internal cache.
	public <T> T call(Supplier<T> work) {
		if (changing || !gate.readLock().tryLock()) {
			throw new QueryTimeoutException("Redis: the connection is being changed");
		}
		try {
			return work.get();
		} finally {
			gate.readLock().unlock();
		}
	}

	public boolean isFirstOn() {
		return firstOn;
	}

	public boolean isSecondConfigured() {
		return host2 != null;
	}

	public boolean isSecondOn() {
		return secondOn;
	}

	// True while the second Redis is the one in use (the first is inactive).
	public boolean isServingSecond() {
		return serving() == 2;
	}

	public void setEnabled(boolean enabled) {
		this.firstOn = enabled;
		LOGGER.info("Redis switched " + (enabled ? "on" : "off") + " by an admin");
		reconcile();
	}

	public void setSecondEnabled(boolean enabled) {
		this.secondOn = enabled;
		LOGGER.info("The second Redis switched " + (enabled ? "on" : "off") + " by an admin");
		reconcile();
	}

	private int serving() {
		if (firstOn) {
			return 1;
		}
		return secondOn && isSecondConfigured() ? 2 : 0;
	}

	// Points the live connection at the Redis that should serve now, when that is not the one it points at.
	private synchronized void reconcile() {
		int target = serving();
		if (target != 0 && target != applied) {
			push(target);
		}
	}

	// New calls are turned away first, the running ones are waited for, and only then is the connection stopped and started.
	private void push(int which) {
		changing = true;
		boolean alone = alone();
		try {
			if (!alone) {
				LOGGER.warn("Redis calls were still running after " + drainMillis + " ms; the connection is changed anyway");
			}
			RedisStandaloneConfiguration config = factory.getStandaloneConfiguration();
			config.setHostName(which == 1 ? host1 : host2);
			config.setPort(which == 1 ? port1 : port2);
			config.setUsername(which == 1 ? username1 : username2);
			config.setPassword(which == 1 ? password1 : password2);
			factory.stop();
			factory.start();
			applied = which;
		} finally {
			if (alone) {
				gate.writeLock().unlock();
			}
			changing = false;
		}
	}

	private boolean alone() {
		try {
			return gate.writeLock().tryLock(drainMillis, TimeUnit.MILLISECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	public String defaultAddress() {
		return defaultHost + ":" + defaultPort;
	}

	public String current() {
		return host1 + ":" + port1;
	}

	public String secondAddress() {
		return host2 == null ? "" : host2 + ":" + port2;
	}

	public String secondUsername() {
		return username2 == null ? "" : username2;
	}

	public String username() {
		return username1 == null ? "" : username1;
	}

	public boolean isPasswordSet() {
		return password1.isPresent();
	}

	public boolean isCustomised() {
		return !current().equals(defaultAddress()) || credentialsChanged;
	}

	// Points the first Redis at another host and port and, when given, another user and password (null keeps the current one).
	public synchronized void set(String host, int port, String username, String password) {
		host1 = host;
		port1 = port;
		if (username != null) {
			username1 = username;
			credentialsChanged = true;
		}
		if (password != null) {
			password1 = RedisPassword.of(password);
			credentialsChanged = true;
		}
		if (applied == 1) {
			push(1);
		}
		LOGGER.info("Redis settings changed by an admin");
	}

	public synchronized void reset() {
		host1 = defaultHost;
		port1 = defaultPort;
		username1 = defaultUsername;
		password1 = defaultPassword;
		credentialsChanged = false;
		if (applied == 1) {
			push(1);
		}
		LOGGER.info("Redis settings reset to the deployed ones by an admin");
	}

	// A PING with these settings (null user or password = the first Redis's own), on a throwaway connection.
	public boolean isUp(String host, int port, String username, String password) {
		return ping(host, port, username != null ? username : username1, password != null ? RedisPassword.of(password) : password1);
	}

	// A PING of the second Redis with its deployed settings.
	public boolean isSecondUp() {
		return isSecondConfigured() && ping(host2, port2, username2, password2);
	}

	private boolean ping(String host, int port, String username, RedisPassword password) {
		RedisStandaloneConfiguration config = new RedisStandaloneConfiguration(host, port);
		config.setUsername(username);
		config.setPassword(password);
		config.setDatabase(factory.getStandaloneConfiguration().getDatabase());
		LettuceConnectionFactory probe = new LettuceConnectionFactory(config, factory.getClientConfiguration());
		try {
			probe.afterPropertiesSet();
			try (RedisConnection connection = probe.getConnection()) {
				return "PONG".equalsIgnoreCase(connection.ping());
			}
		} catch (RuntimeException e) {
			LOGGER.warn("Redis probe failed: " + e.getClass().getSimpleName());
			return false;
		} finally {
			probe.destroy();
		}
	}
}
