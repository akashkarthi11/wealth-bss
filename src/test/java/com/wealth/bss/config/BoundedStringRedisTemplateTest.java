package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;

class BoundedStringRedisTemplateTest {

	private final RedisConnectionFactory factory = mock(RedisConnectionFactory.class);

	@Test
	void anAnswerIsPassedOn() {
		RedisConnection connection = mock(RedisConnection.class);
		when(factory.getConnection()).thenReturn(connection);
		when(connection.get(any())).thenReturn("v".getBytes(StandardCharsets.UTF_8));
		assertEquals("v", new BoundedStringRedisTemplate(factory).opsForValue().get("k"));
	}

	// What happened on the server: one connect never ends and holds a lock that cannot be interrupted, and every other call waits for that lock.
	@Test
	void aConnectThatNeverEndsFailsEveryCallInsteadOfHoldingIt() throws Exception {
		ReentrantLock shared = new ReentrantLock();
		CountDownLatch never = new CountDownLatch(1);
		when(factory.getConnection()).thenAnswer(call -> {
			shared.lock();
			never.await();
			return null;
		});
		StringRedisTemplate redis = new BoundedStringRedisTemplate(factory, Duration.ofMillis(200), 3);
		assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
			for (int i = 0; i < 6; i++) {
				assertThrows(QueryTimeoutException.class, () -> redis.opsForValue().get("k"));
			}
		});
		never.countDown();
	}

	@Test
	void everyCallGoesThroughTheGateOfTheConnection() {
		RedisConnection connection = mock(RedisConnection.class);
		when(factory.getConnection()).thenReturn(connection);
		when(connection.get(any())).thenReturn("v".getBytes(StandardCharsets.UTF_8));
		RedisEndpoint endpoint = mock(RedisEndpoint.class);
		BoundedStringRedisTemplate redis = new BoundedStringRedisTemplate(factory);
		ReflectionTestUtils.setField(redis, "endpoint", endpoint);

		when(endpoint.call(any())).thenAnswer(call -> ((Supplier<?>) call.getArgument(0)).get());
		assertEquals("v", redis.opsForValue().get("k"));

		doThrow(new QueryTimeoutException("Redis: the connection is being changed")).when(endpoint).call(any());
		assertThrows(QueryTimeoutException.class, () -> redis.opsForValue().get("k"));
	}

	@Test
	void itIsTheTemplateTheApplicationGets() {
		new ApplicationContextRunner().withBean(RedisConnectionFactory.class, () -> factory).withUserConfiguration(BoundedStringRedisTemplate.class)
				.withConfiguration(AutoConfigurations.of(RedisAutoConfiguration.class))
				.run(context -> assertEquals(BoundedStringRedisTemplate.class, context.getBean(StringRedisTemplate.class).getClass()));
	}
}
