package com.wealth.bss.nexus.serviceimple;

import java.sql.Timestamp;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.config.KafkaEndpoint;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusCacheService;
import com.wealth.bss.nexus.service.IfNexusEventService;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.CachedValueDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class NexusReadServiceImple implements IfNexusReadService {

	private static final KarthiLogger LOGGER = new KarthiLogger(NexusReadServiceImple.class);

	// What a refresh needs to run again: the type to store and the loader of the service that asked first.
	private record Loader(Class<?> type, Supplier<?> supplier) {
	}

	// The refresh request that travels through Kafka (or is handed over inside the BSS): which read, for whom, whether age is ignored, and when it was asked.
	record Refresh(String name, String userId, boolean forced, long requestedAt) {
	}

	private final IfNexusCacheService cache;
	private final IfNexusEventService events;
	private final KafkaEndpoint kafka;
	private final ObjectMapper mapper;
	private final LongSupplier clock;
	private final ExecutorService executor;
	private final ConcurrentHashMap<String, Loader> loaders = new ConcurrentHashMap<>();

	@Autowired
	public NexusReadServiceImple(IfNexusCacheService cache, IfNexusEventService events, KafkaEndpoint kafka, ObjectMapper mapper) {
		this(cache, events, kafka, mapper, System::currentTimeMillis, Executors.newFixedThreadPool(2, runnable -> {
			Thread thread = new Thread(runnable, "nexus-refresh");
			thread.setDaemon(true);
			return thread;
		}));
	}

	NexusReadServiceImple(IfNexusCacheService cache, IfNexusEventService events, KafkaEndpoint kafka, ObjectMapper mapper, LongSupplier clock, ExecutorService executor) {
		this.cache = cache;
		this.events = events;
		this.kafka = kafka;
		this.mapper = mapper;
		this.clock = clock;
		this.executor = executor;
		this.events.onRefresh(this::onRefreshMessage);
	}

	@Override
	public <T> CachedValueDto<T> read(String name, Class<T> type, Supplier<T> loader) {
		String userId = RequestHeaderUtil.getUserId();
		if (userId == null) {
			return fresh(loader.get());
		}
		loaders.put(name, new Loader(type, loader));
		String key = key(name, userId);
		CachedValueDto<T> cached = load(key, type);
		if (cached == null) {
			return fill(key, type, loader);
		}
		if (clock.getAsLong() - cached.getFetchedAt().getTime() < refreshMillis()) {
			return cached;
		}
		cached.setStale(true);
		request(new Refresh(name, userId, false, clock.getAsLong()), key);
		return cached;
	}

	@Override
	public <T> CachedValueDto<T> hardRefresh(String name, Class<T> type, Supplier<T> loader) {
		String userId = RequestHeaderUtil.getUserId();
		if (userId == null) {
			return fresh(loader.get());
		}
		loaders.put(name, new Loader(type, loader));
		String key = key(name, userId);
		CachedValueDto<T> cached = load(key, type);
		if (cached == null) {
			return fill(key, type, loader);
		}
		if (cache.tryLock(WealthServiceConstants.NEXUS_HARD_PREFIX + userId, Duration.ofSeconds(WealthServiceConstants.NEXUS_HARD_REFRESH_SECONDS))) {
			request(new Refresh(name, userId, true, clock.getAsLong()), key);
		}
		cached.setStale(true);
		return cached;
	}

	@Override
	public void evict(String name, String userId) {
		if (userId != null) {
			cache.remove(key(name, userId));
			// the balances shown are built from the user's transactions, so a change to them drops the accounts overview too
			if (WealthServiceConstants.NEXUS_READ_TRANSACTIONS.equals(name)) {
				cache.remove(key(WealthServiceConstants.NEXUS_READ_ACCOUNTS, userId));
			}
			// the payment alerts and the interest view are kept for hours and are built from the transactions, so a change to them moves their version;
			// a change to the accounts alone (a broker fetch moves holdings, not card bills or interest) does not: the services that change what these two read drop them themselves
			if (WealthServiceConstants.NEXUS_READ_TRANSACTIONS.equals(name)) {
				moveVersion(WealthServiceConstants.NEXUS_READ_ALERTS, userId);
				moveVersion(WealthServiceConstants.NEXUS_READ_INTEREST, userId);
			}
			// the rewards screen reads transactions and the account cards
			if (WealthServiceConstants.NEXUS_READ_TRANSACTIONS.equals(name) || WealthServiceConstants.NEXUS_READ_ACCOUNTS.equals(name)) {
				moveVersion(WealthServiceConstants.NEXUS_READ_REWARDS, userId);
			}
			moveVersion(name, userId);
		}
	}

	// The remembered variants of this user are found through a version: a new one leaves the old copies unread until they expire.
	private void moveVersion(String name, String userId) {
		try {
			cache.put(versionKey(name, userId), String.valueOf(clock.getAsLong()), Duration.ofDays(WealthServiceConstants.NEXUS_MEMO_VERSION_DAYS));
		} catch (RuntimeException e) {
			LOGGER.warn("A cache version could not be moved (" + e.getClass().getSimpleName() + ")");
		}
	}

	@Override
	public <T> T remember(String name, String variant, Duration ttl, TypeReference<T> type, Supplier<T> loader) {
		String userId = RequestHeaderUtil.getUserId();
		if (userId == null) {
			return loader.get();
		}
		String version = null;
		try {
			version = cache.get(versionKey(name, userId));
		} catch (RuntimeException e) {
			LOGGER.warn("A cache version could not be read (" + e.getClass().getSimpleName() + ")");
		}
		// the copy is written in the background: the version in the key keeps a late write from ever being read after a change
		return memo(WealthServiceConstants.NEXUS_KEY_PREFIX + "memo-" + name + ":" + userId + ":" + (version == null ? "0" : version) + ":" + digest(variant), ttl, type, loader, true);
	}

	@Override
	public <T> T rememberShared(String name, String variant, Duration ttl, TypeReference<T> type, Supplier<T> loader) {
		return memo(sharedKey(name, variant), ttl, type, loader, false);
	}

	@Override
	public void evictShared(String name, String variant) {
		try {
			cache.remove(sharedKey(name, variant));
		} catch (RuntimeException e) {
			LOGGER.warn("A shared cache entry could not be dropped (" + e.getClass().getSimpleName() + ")");
		}
	}

	private String versionKey(String name, String userId) {
		return WealthServiceConstants.NEXUS_KEY_PREFIX + "memo-version-" + name + ":" + userId;
	}

	private String sharedKey(String name, String variant) {
		return WealthServiceConstants.NEXUS_KEY_PREFIX + "shared-" + name + ":" + digest(variant);
	}

	// The variant as a short fixed-length text, so a long filter never makes a long key.
	private static String digest(String variant) {
		try {
			byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest((variant == null ? "" : variant).getBytes(java.nio.charset.StandardCharsets.UTF_8));
			StringBuilder hex = new StringBuilder();
			for (int i = 0; i < 8; i++) {
				hex.append(String.format("%02x", hash[i]));
			}
			return hex.toString();
		} catch (java.security.NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	// A hit is read back; a miss, or a copy that cannot be read, runs the loader and stores its answer. A cache problem never reaches the caller.
	private <T> T memo(String key, Duration ttl, TypeReference<T> type, Supplier<T> loader, boolean background) {
		try {
			String json = cache.get(key);
			if (json != null) {
				return mapper.readValue(json, type);
			}
		} catch (RuntimeException | com.fasterxml.jackson.core.JsonProcessingException e) {
			LOGGER.warn("A remembered read could not be used (" + e.getClass().getSimpleName() + ")");
		}
		T value = loader.get();
		if (value != null) {
			try {
				String json = mapper.writeValueAsString(value);
				if (background) {
					executor.execute(() -> store(key, json, ttl));
				} else {
					store(key, json, ttl);
				}
			} catch (RuntimeException | com.fasterxml.jackson.core.JsonProcessingException e) {
				LOGGER.warn("A read could not be remembered (" + e.getClass().getSimpleName() + ")");
			}
		}
		return value;
	}

	private void store(String key, String json, Duration ttl) {
		try {
			cache.put(key, json, ttl);
		} catch (RuntimeException e) {
			LOGGER.warn("A read could not be remembered (" + e.getClass().getSimpleName() + ")");
		}
	}

	private String key(String name, String userId) {
		return WealthServiceConstants.NEXUS_KEY_PREFIX + name + ":" + userId;
	}

	private long refreshMillis() {
		return kafka.refreshSeconds() * 1000L;
	}

	private <T> CachedValueDto<T> fresh(T data) {
		CachedValueDto<T> value = new CachedValueDto<>();
		value.setData(data);
		value.setFetchedAt(new Timestamp(clock.getAsLong()));
		return value;
	}

	// The first call for a key reads the database once and stores the result.
	private <T> CachedValueDto<T> fill(String key, Class<T> type, Supplier<T> loader) {
		CachedValueDto<T> value = fresh(loader.get());
		store(key, value);
		return value;
	}

	private <T> void store(String key, CachedValueDto<T> value) {
		try {
			cache.put(key, mapper.writeValueAsString(value), Duration.ofSeconds(WealthServiceConstants.NEXUS_READ_EXPIRY_SECONDS));
		} catch (com.fasterxml.jackson.core.JsonProcessingException e) {
			LOGGER.warn("A read could not be cached (" + e.getClass().getSimpleName() + ")");
		}
	}

	// A value that cannot be read back counts as missing.
	private <T> CachedValueDto<T> load(String key, Class<T> type) {
		String json = cache.get(key);
		if (json == null) {
			return null;
		}
		try {
			JavaType javaType = mapper.getTypeFactory().constructParametricType(CachedValueDto.class, type);
			CachedValueDto<T> value = mapper.readValue(json, javaType);
			return value == null || value.getData() == null || value.getFetchedAt() == null ? null : value;
		} catch (com.fasterxml.jackson.core.JsonProcessingException e) {
			LOGGER.warn("A cached read could not be read back (" + e.getClass().getSimpleName() + ")");
			return null;
		}
	}

	// One request per key at a time: a short lock is taken first. A forced request is already limited per user.
	private void request(Refresh refresh, String key) {
		if (!refresh.forced() && !cache.tryLock(WealthServiceConstants.NEXUS_LOCK_PREFIX + key, Duration.ofSeconds(WealthServiceConstants.NEXUS_LOCK_SECONDS))) {
			return;
		}
		executor.execute(() -> dispatch(refresh, key));
	}

	// Kafka when it is Active and takes the message; otherwise the BSS refreshes by itself (rules 10a).
	private void dispatch(Refresh refresh, String key) {
		try {
			if (kafka.isEnabled() && kafka.isConfigured() && events.publishRefresh(key, mapper.writeValueAsString(refresh))) {
				return;
			}
			run(refresh);
		} catch (RuntimeException | com.fasterxml.jackson.core.JsonProcessingException e) {
			LOGGER.warn("A refresh request failed (" + e.getClass().getSimpleName() + "); the cached value stays and the next stale read asks again");
		}
	}

	private void onRefreshMessage(String payload) {
		try {
			run(mapper.readValue(payload, Refresh.class));
		} catch (com.fasterxml.jackson.core.JsonProcessingException e) {
			LOGGER.warn("A refresh request could not be read (" + e.getClass().getSimpleName() + ")");
		}
	}

	// Reads the database and writes the value. A request made before the stored value was read is skipped unless it is forced. A failure keeps the old value.
	void run(Refresh refresh) {
		Loader loader = loaders.get(refresh.name());
		if (loader == null || refresh.userId() == null) {
			return;
		}
		String key = key(refresh.name(), refresh.userId());
		if (!refresh.forced()) {
			CachedValueDto<?> current = load(key, loader.type());
			if (current != null && current.getFetchedAt().getTime() >= refresh.requestedAt()) {
				return;
			}
		}
		String previous = RequestHeaderUtil.getUserId();
		RequestHeaderUtil.setUserId(refresh.userId());
		try {
			store(key, fresh(loader.supplier().get()));
		} catch (RuntimeException e) {
			LOGGER.warn("A refresh could not read the database (" + e.getClass().getSimpleName() + "); the old value stays");
		} finally {
			RequestHeaderUtil.setUserId(previous);
		}
	}
}
