package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.nexus.service.IfApiUsageService;

// The shared caller against a local server; nothing here reaches a real provider.
class ExternalApiCallerTest {

	private final IfApiUsageService usage = mock(IfApiUsageService.class);
	private final ExternalApiCaller caller = new ExternalApiCaller(usage);
	private final AtomicInteger asked = new AtomicInteger();
	private volatile boolean dropFirst;
	private volatile long delayMillis;
	private HttpServer server;
	private String base;

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			int count = asked.incrementAndGet();
			if (dropFirst && count == 1) {
				exchange.close();
				return;
			}
			try {
				Thread.sleep(delayMillis);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			exchange.sendResponseHeaders(200, 2);
			exchange.getResponseBody().write("{}".getBytes());
			exchange.close();
		});
		server.start();
		base = "http://127.0.0.1:" + server.getAddress().getPort();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private String send(boolean retry, Duration limit) {
		HttpRequest request = HttpRequest.newBuilder(URI.create(base)).version(java.net.http.HttpClient.Version.HTTP_1_1).timeout(limit).POST(HttpRequest.BodyPublishers.ofString("x")).build();
		return caller.send(new ExternalApiCaller.Call("p", "Provider", "read", request, retry), ExternalApiCaller.Reply::body);
	}

	@Test
	void aReadWhoseConnectionBrokeIsTriedOnceMoreAndEveryTryIsCounted() {
		dropFirst = true;
		assertEquals("{}", send(true, Duration.ofSeconds(5)));
		assertEquals(2, asked.get());
		verify(usage).recordExternal(org.mockito.ArgumentMatchers.eq("p"), org.mockito.ArgumentMatchers.eq("read"), org.mockito.ArgumentMatchers.eq(false), anyLong());
		verify(usage).recordExternal(org.mockito.ArgumentMatchers.eq("p"), org.mockito.ArgumentMatchers.eq("read"), org.mockito.ArgumentMatchers.eq(true), anyLong());
	}

	@Test
	void aCallThatIsNotAReadIsSentOnce() {
		dropFirst = true;
		assertEquals(Code.UNREACHABLE, assertThrows(ExternalApiException.class, () -> send(false, Duration.ofSeconds(5))).code());
		assertEquals(1, asked.get());
	}

	@Test
	void aTimeoutHasItsOwnCodeAndIsNotTriedAgain() {
		delayMillis = 600;
		ExternalApiException late = assertThrows(ExternalApiException.class, () -> send(true, Duration.ofMillis(150)));
		assertEquals(Code.TIMEOUT, late.code());
		assertEquals("Provider did not answer in time", late.getMessage());
		verify(usage, times(1)).recordExternal(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyBoolean(), anyLong());
	}

	@Test
	void everyStatusHasOneCode() {
		assertEquals(Code.AUTH_REFUSED, ExternalApiCaller.codeOf(401));
		assertEquals(Code.AUTH_REFUSED, ExternalApiCaller.codeOf(403));
		assertEquals(Code.SLOW_DOWN, ExternalApiCaller.codeOf(429));
		assertEquals(Code.REFUSED, ExternalApiCaller.codeOf(422));
		assertEquals(Code.REMOTE_ERROR, ExternalApiCaller.codeOf(503));
		assertEquals(Code.REMOTE_ERROR, ExternalApiCaller.codeOf(302));
		assertEquals("https://a.test", ExternalApiCaller.root("A", " https://a.test// "));
	}
}
