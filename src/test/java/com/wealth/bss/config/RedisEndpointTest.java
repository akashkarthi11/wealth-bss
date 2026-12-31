package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

class RedisEndpointTest {

	private LettuceConnectionFactory factory() {
		RedisStandaloneConfiguration config = new RedisStandaloneConfiguration("redis.example.com", 6379);
		config.setPassword(RedisPassword.of("secret"));
		LettuceConnectionFactory factory = new LettuceConnectionFactory(config);
		factory.afterPropertiesSet();
		factory.start();
		return factory;
	}

	@Test
	void theDeployedAddressIsTheDefaultAndANewOneCanBeSetAndReset() {
		LettuceConnectionFactory factory = factory();
		RedisEndpoint endpoint = new RedisEndpoint(factory, "redis://default:secret@redis.example.com:6379");
		assertEquals("redis.example.com:6379", endpoint.current());
		assertFalse(endpoint.isCustomised());

		endpoint.set("other.example.com", 6380, null, null);
		assertEquals("other.example.com:6380", endpoint.current());
		assertEquals("other.example.com", factory.getHostName());
		assertEquals(6380, factory.getPort());
		assertTrue(endpoint.isCustomised());
		assertEquals("redis.example.com:6379", endpoint.defaultAddress());

		endpoint.reset();
		assertEquals("redis.example.com:6379", endpoint.current());
		assertFalse(endpoint.isCustomised());
		factory.destroy();
	}

	@Test
	void thePasswordIsKeptWhenTheAddressChanges() {
		LettuceConnectionFactory factory = factory();
		RedisEndpoint endpoint = new RedisEndpoint(factory, "redis://default:secret@redis.example.com:6379");
		endpoint.set("other.example.com", 6380, null, null);
		assertEquals("secret", new String(factory.getStandaloneConfiguration().getPassword().get()));
		factory.destroy();
	}

	@Test
	void aNewUserAndPasswordAreUsedAndNeverReturnedAndResetRestoresTheDeployedOnes() {
		LettuceConnectionFactory factory = factory();
		RedisEndpoint endpoint = new RedisEndpoint(factory, "redis://default:secret@redis.example.com:6379");
		assertTrue(endpoint.isPasswordSet());
		assertFalse(endpoint.isCustomised());

		endpoint.set("redis.example.com", 6379, "alice", "new-secret");
		assertEquals("alice", endpoint.username());
		assertEquals("new-secret", new String(factory.getStandaloneConfiguration().getPassword().get()));
		assertTrue(endpoint.isCustomised());

		endpoint.reset();
		assertEquals("secret", new String(factory.getStandaloneConfiguration().getPassword().get()));
		assertFalse(endpoint.isCustomised());
		factory.destroy();
	}

	@Test
	void noUrlMeansNotConfigured() {
		LettuceConnectionFactory factory = factory();
		assertFalse(new RedisEndpoint(factory, "").isConfigured());
		assertTrue(new RedisEndpoint(factory, "redis://x").isConfigured());
		factory.destroy();
	}

	@Test
	void anUnreachableAddressIsNotUp() {
		LettuceConnectionFactory factory = factory();
		assertFalse(new RedisEndpoint(factory, "redis://x").isUp("127.0.0.1", 9, null, null));
		factory.destroy();
	}

	@Test
	void theSecondRedisServesWhileTheFirstIsInactiveAndEitherCanBeSwitched() {
		LettuceConnectionFactory factory = factory();
		RedisEndpoint endpoint = new RedisEndpoint(factory, "redis://default:secret@redis.example.com:6379", "redis://default:other@second.example.com:6380");
		assertTrue(endpoint.isSecondConfigured());
		assertEquals("second.example.com:6380", endpoint.secondAddress());
		assertFalse(endpoint.isServingSecond());

		endpoint.setEnabled(false);
		assertTrue(endpoint.isEnabled());
		assertTrue(endpoint.isServingSecond());
		assertEquals("second.example.com", factory.getHostName());
		assertEquals(6380, factory.getPort());
		assertEquals("other", new String(factory.getStandaloneConfiguration().getPassword().get()));
		assertEquals("redis.example.com:6379", endpoint.current());

		endpoint.setSecondEnabled(false);
		assertFalse(endpoint.isEnabled());

		endpoint.setEnabled(true);
		assertFalse(endpoint.isServingSecond());
		assertEquals("redis.example.com", factory.getHostName());
		assertEquals("secret", new String(factory.getStandaloneConfiguration().getPassword().get()));
		factory.destroy();
	}

	@Test
	void changingTheFirstWhileTheSecondServesDoesNotMoveTheLiveConnection() {
		LettuceConnectionFactory factory = factory();
		RedisEndpoint endpoint = new RedisEndpoint(factory, "redis://x", "redis://second.example.com:6380");
		endpoint.setEnabled(false);
		endpoint.set("other.example.com", 6381, null, null);
		assertEquals("second.example.com", factory.getHostName());
		endpoint.setEnabled(true);
		assertEquals("other.example.com", factory.getHostName());
		assertEquals(6381, factory.getPort());
		factory.destroy();
	}

	// A call that waits inside the gate until it is let go.
	private Thread held(RedisEndpoint endpoint, CountDownLatch inside, CountDownLatch letGo) {
		Thread call = new Thread(() -> endpoint.call(() -> {
			inside.countDown();
			try {
				letGo.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			return 1;
		}));
		call.start();
		return call;
	}

	@Test
	void aCallGivesItsAnswer() {
		LettuceConnectionFactory factory = factory();
		assertEquals("v", new RedisEndpoint(factory, "redis://x").call(() -> "v"));
		factory.destroy();
	}

	@Test
	void aChangeWaitsForTheRunningCallAndTurnsNewCallsAway() throws Exception {
		LettuceConnectionFactory factory = factory();
		RedisEndpoint endpoint = new RedisEndpoint(factory, "redis://x", "redis://second.example.com:6380");
		endpoint.drainMillis = 20000;
		CountDownLatch inside = new CountDownLatch(1);
		CountDownLatch letGo = new CountDownLatch(1);
		Thread call = held(endpoint, inside, letGo);
		assertTrue(inside.await(5, TimeUnit.SECONDS));

		Thread change = new Thread(() -> endpoint.setEnabled(false));
		change.start();
		for (int i = 0; i < 200 && endpoint.isEnabled(); i++) {
			Thread.sleep(10);
		}
		assertFalse(endpoint.isEnabled());
		assertThrows(QueryTimeoutException.class, () -> endpoint.call(() -> "v"));
		assertEquals("redis.example.com", factory.getHostName());
		assertTrue(change.isAlive());

		letGo.countDown();
		change.join(5000);
		call.join(5000);
		assertFalse(change.isAlive());
		assertEquals("second.example.com", factory.getHostName());
		assertTrue(endpoint.isEnabled());
		assertEquals("v", endpoint.call(() -> "v"));
		factory.destroy();
	}

	@Test
	void aCallThatNeverEndsDoesNotHoldAChangeForEver() throws Exception {
		LettuceConnectionFactory factory = factory();
		RedisEndpoint endpoint = new RedisEndpoint(factory, "redis://x", "redis://second.example.com:6380");
		endpoint.drainMillis = 200;
		CountDownLatch inside = new CountDownLatch(1);
		CountDownLatch never = new CountDownLatch(1);
		Thread call = held(endpoint, inside, never);
		assertTrue(inside.await(5, TimeUnit.SECONDS));

		assertTimeoutPreemptively(Duration.ofSeconds(5), () -> endpoint.setEnabled(false));
		assertEquals("second.example.com", factory.getHostName());
		assertTrue(endpoint.isEnabled());
		never.countDown();
		call.join(5000);
		assertEquals("v", endpoint.call(() -> "v"));
		factory.destroy();
	}

	@Test
	void withoutASecondRedisInactiveMeansOff() {
		LettuceConnectionFactory factory = factory();
		RedisEndpoint endpoint = new RedisEndpoint(factory, "redis://x", "");
		assertFalse(endpoint.isSecondConfigured());
		endpoint.setEnabled(false);
		assertFalse(endpoint.isEnabled());
		factory.destroy();
	}
}
