package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

// Checked against a local server that answers as the write-ups say Agnes AI does; nothing here reaches the real one. The key is made up.
class AgnesClientTest {

	private static final String KEY = "made-up-agnes-key";

	private HttpServer server;
	private AgnesClient client;
	private final AtomicReference<String> path = new AtomicReference<>();
	private final AtomicReference<String> proof = new AtomicReference<>();
	private final AtomicReference<String> body = new AtomicReference<>();
	private volatile int code = 200;
	private volatile String answer = "{}";

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			path.set(exchange.getRequestURI().toString());
			proof.set(exchange.getRequestHeaders().getFirst("Authorization"));
			body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(code, bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		});
		server.start();
		client = new AgnesClient(new ExternalApiCaller(null), "http://127.0.0.1:" + server.getAddress().getPort() + "/", KEY, "agnes-video-2.5-flash", "first_frame");
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	@Test
	void aClipIsAskedForWithThePictureAndTheKeyOnlyInTheHeader() throws IOException {
		answer = "{\"video_id\":\"vid_1\",\"status\":\"queued\"}";
		AgnesClient.Made made = client.make("turn the head", "data:image/jpeg;base64,AAAA", 5);
		assertTrue(made.ok());
		assertEquals("vid_1", made.id());
		assertEquals("/v1/videos", path.get());
		assertEquals("Bearer " + KEY, proof.get());
		JsonNode sent = new ObjectMapper().readTree(body.get());
		assertEquals("agnes-video-2.5-flash", sent.path("model").asText());
		assertEquals("turn the head", sent.path("prompt").asText());
		assertEquals("data:image/jpeg;base64,AAAA", sent.path("first_frame").asText());
		assertEquals("keyframe", sent.path("mode").asText());
		assertEquals("720P", sent.path("size").asText());
		assertFalse(sent.has("aspect_ratio"));
		assertFalse(sent.has("frame_rate"));
		assertEquals("5", sent.path("seconds").asText());
		assertFalse(body.get().contains(KEY));
	}

	@Test
	void aRefusalGivesAgnessOwnWords() {
		code = 400;
		answer = "{\"error\":{\"message\":\"unknown field image\"}}";
		AgnesClient.Made made = client.make("words", null, 5);
		assertFalse(made.ok());
		assertTrue(made.said().startsWith("400 "));
		assertTrue(made.said().contains("unknown field image"));
	}

	@Test
	void aFullQueueIsToldApartFromARefusal() throws IOException {
		code = 503;
		answer = "{\"code\":\"video_queue_full\",\"message\":\"video queue is full, please retry later\",\"data\":null}";
		AgnesClient.Made made = client.make("words", null, 5);
		assertFalse(made.ok());
		assertTrue(made.full());
		assertEquals("9:16", new ObjectMapper().readTree(body.get()).path("aspect_ratio").asText());
		assertEquals("text", new ObjectMapper().readTree(body.get()).path("mode").asText());
		code = 400;
		answer = "{\"code\":\"invalid_request\"}";
		assertFalse(client.make("words", null, 5).full());
	}

	@Test
	void anAnswerWithoutAnIdIsNotTaken() {
		answer = "{\"message\":\"ok\"}";
		assertFalse(client.make("words", null, 5).ok());
	}

	@Test
	void theStateAndTheClipAddressAreFoundWhereverTheyAre() {
		answer = "{\"data\":{\"status\":\"COMPLETED\",\"result\":{\"videos\":[{\"url\":\"https://files.example.com/a/clip.mp4?sig=1\"}]}}}";
		AgnesClient.Now now = client.now("vid 1");
		assertEquals("/agnesapi?video_id=vid+1&model_name=agnes-video-2.5-flash", path.get());
		assertEquals("completed", now.state());
		assertEquals("https://files.example.com/a/clip.mp4?sig=1", now.address());
	}

	@Test
	void aClipAddressThatIsNotHttpsIsNotUsed() {
		answer = "{\"status\":\"completed\",\"url\":\"http://files.example.com/clip.mp4\"}";
		assertEquals("", client.now("vid_1").address());
		assertNull(client.fetch("http://127.0.0.1:" + server.getAddress().getPort() + "/clip.mp4", 100));
		assertNull(client.fetch("file:///etc/passwd", 100));
	}

	@Test
	void theKeyIsCheckedWithTheModelList() {
		answer = "{\"data\":[]}";
		assertEquals("", client.check());
		assertEquals("/v1/models", path.get());
		code = 401;
		answer = "{\"error\":\"bad key\"}";
		assertTrue(client.check().startsWith("401 "));
	}

	@Test
	void withoutAKeyItIsNotReady() {
		assertTrue(client.ready());
		assertFalse(new AgnesClient(new ExternalApiCaller(null), "https://example.com", " ", "m", "image").ready());
	}
}
