package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

class YoutubeClientSendTest {

	private HttpServer server;
	private String address;
	private YoutubeClient client;
	private final List<String> ranges = new CopyOnWriteArrayList<>();
	private volatile int code = 308;
	private volatile String range = "bytes=0-9";
	private volatile String answer = "";

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			ranges.add(exchange.getRequestHeaders().getFirst("Content-Range") + " " + exchange.getRequestBody().readAllBytes().length);
			if (range != null) {
				exchange.getResponseHeaders().add("Range", range);
			}
			byte[] body = answer.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(code, body.length == 0 ? -1 : body.length);
			if (body.length > 0) {
				exchange.getResponseBody().write(body);
			}
			exchange.close();
		});
		server.start();
		String root = "http://127.0.0.1:" + server.getAddress().getPort();
		client = new YoutubeClient(new ExternalApiCaller(null), root + "/token", root);
		address = root + "/upload/youtube/v3/videos?upload_id=abc";
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	@Test
	void askingOnlyTellsHowFarTheFileIs() {
		YoutubeClient.Sent sent = client.send(address, new byte[0], 0, 100);
		assertEquals(YoutubeClient.Session.State.WAITING, sent.state());
		assertEquals(10, sent.have());
		assertEquals(List.of("bytes */100 0"), ranges);
	}

	@Test
	void nothingHeldYetIsZero() {
		range = null;
		assertEquals(0, client.send(address, new byte[0], 0, 100).have());
	}

	@Test
	void aPieceGoesWithItsPlaceAndTheLastOneGivesTheVideo() {
		range = "bytes=0-49";
		assertEquals(50, client.send(address, new byte[40], 10, 100).have());
		code = 200;
		answer = "{\"id\":\"abcdefghijk\"}";
		YoutubeClient.Sent done = client.send(address, new byte[50], 50, 100);
		assertEquals(YoutubeClient.Session.State.DONE, done.state());
		assertEquals("abcdefghijk", done.videoId());
		assertEquals(List.of("bytes 10-49/100 40", "bytes 50-99/100 50"), ranges);
	}

	@Test
	void aClosedUploadSaysGone() {
		code = 404;
		assertEquals(YoutubeClient.Session.State.GONE, client.send(address, new byte[0], 0, 100).state());
	}

	@Test
	void aServerErrorIsThrownAndAForeignAddressIsNeverCalled() {
		code = 503;
		assertThrows(ExternalApiException.class, () -> client.send(address, new byte[10], 0, 100));
		ranges.clear();
		assertThrows(ExternalApiException.class, () -> client.send("http://127.0.0.1:1/elsewhere", new byte[0], 0, 100));
		assertThrows(ExternalApiException.class, () -> client.send(address, new byte[10], 95, 100));
		assertEquals(List.of(), ranges);
	}
}
