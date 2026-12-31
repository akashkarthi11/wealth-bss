package com.wealth.bss.config;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

// No caller ever waits without limit for Redis: on 30 Dec 2026 one connect that never ended held Lettuce's shared-connection lock and stopped every request.
// A call that takes too long fails like any other Redis error, so the callers use their internal cache. It replaces Spring Boot's StringRedisTemplate.
@Component
public class BoundedStringRedisTemplate extends StringRedisTemplate {

	static final Duration WAIT = Duration.ofSeconds(3);
	// Calls that can be waiting at once; past this a call fails at once, so stuck ones cannot pile up without end.
	static final int WAITING_MAX = 200;

	private final ExecutorService calls = Executors.newVirtualThreadPerTaskExecutor();
	private final Semaphore free;
	private final Duration wait;
	// Keeps a call out while the connection is being changed; absent in the unit tests.
	@Autowired(required = false)
	private RedisEndpoint endpoint;

	@Autowired
	public BoundedStringRedisTemplate(RedisConnectionFactory connectionFactory) {
		this(connectionFactory, WAIT, WAITING_MAX);
	}

	BoundedStringRedisTemplate(RedisConnectionFactory connectionFactory, Duration wait, int waitingMax) {
		super(connectionFactory);
		this.wait = wait;
		this.free = new Semaphore(waitingMax);
	}

	// Every operation of the template comes through here.
	@Override
	public <T> T execute(RedisCallback<T> action, boolean exposeConnection, boolean pipeline) {
		if (!free.tryAcquire()) {
			throw new QueryTimeoutException("Redis: too many calls are already waiting");
		}
		Future<T> call = calls.submit(() -> {
			try {
				return endpoint == null ? super.execute(action, exposeConnection, pipeline) : endpoint.call(() -> super.execute(action, exposeConnection, pipeline));
			} finally {
				free.release();
			}
		});
		try {
			return call.get(wait.toMillis(), TimeUnit.MILLISECONDS);
		} catch (TimeoutException e) {
			call.cancel(true);
			throw new QueryTimeoutException("Redis did not answer in " + wait.toMillis() + " ms");
		} catch (InterruptedException e) {
			call.cancel(true);
			Thread.currentThread().interrupt();
			throw new QueryTimeoutException("The wait for Redis was interrupted");
		} catch (ExecutionException e) {
			if (e.getCause() instanceof RuntimeException cause) {
				throw cause;
			}
			if (e.getCause() instanceof Error cause) {
				throw cause;
			}
			throw new IllegalStateException(e.getCause());
		}
	}
}
