package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

// Adding a line to a video's description, against a local server that answers like YouTube. The token is made up.
class YoutubeClientDescriptionTest {

	private static final String TOKEN = "made-up-token-for-tests";
	private static final String VIDEO = "abcDEF_123-";
	private static final String URL = "https://digital-notes.blogspot.com/2026/12/a-title.html";
	private static final ObjectMapper JSON = new ObjectMapper();

	private record Seen(String method, String address, String body) {
	}

	private HttpServer server;
	private YoutubeClient client;
	private final List<Seen> seen = new CopyOnWriteArrayList<>();
	private volatile String video = "{\"items\":[]}";

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			seen.add(new Seen(exchange.getRequestMethod(), exchange.getRequestURI().toString(), new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
			byte[] bytes = ("GET".equals(exchange.getRequestMethod()) ? video : "{\"id\":\"" + VIDEO + "\"}").getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(200, bytes.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(bytes);
			}
			exchange.close();
		});
		server.start();
		String base = "http://127.0.0.1:" + server.getAddress().getPort();
		client = new YoutubeClient(new ExternalApiCaller(null), base + "/token", base);
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private static String item(String description, String localizations) {
		return "{\"items\":[{\"id\":\"" + VIDEO + "\",\"snippet\":{\"title\":\"A title\",\"description\":" + JSON.valueToTree(description) + ",\"categoryId\":\"28\",\"tags\":[\"one\",\"two\"],"
				+ "\"defaultLanguage\":\"en\",\"defaultAudioLanguage\":\"en\"}" + (localizations == null ? "" : ",\"localizations\":" + localizations) + "}]}";
	}

	@Test
	void theLineBecomesTheSecondParagraphAndEveryOtherFieldIsSentBack() throws IOException {
		video = item("First paragraph.\n\nSecond paragraph.\n\n#a #b #c", null);
		assertEquals(YoutubeClient.Added.ADDED, client.addToDescription(TOKEN, VIDEO, "Written guide: " + URL, URL));
		Seen put = seen.get(1);
		assertEquals("PUT", put.method());
		assertEquals("/youtube/v3/videos?part=snippet", put.address());
		JsonNode body = JSON.readTree(put.body());
		assertEquals(VIDEO, body.path("id").asText());
		assertEquals("First paragraph.\n\nWritten guide: " + URL + "\n\nSecond paragraph.\n\n#a #b #c", body.path("snippet").path("description").asText());
		assertEquals("A title", body.path("snippet").path("title").asText());
		assertEquals("28", body.path("snippet").path("categoryId").asText());
		assertEquals("two", body.path("snippet").path("tags").path(1).asText());
		assertEquals("en", body.path("snippet").path("defaultLanguage").asText());
		assertFalse(body.has("localizations"));
	}

	@Test
	void theOtherLanguagesGetTheLineToo() throws IOException {
		video = item("One paragraph only.", "{\"ta\":{\"title\":\"Tamil title\",\"description\":\"Tamil first.\\n\\nTamil second.\"}}");
		assertEquals(YoutubeClient.Added.ADDED, client.addToDescription(TOKEN, VIDEO, "Written guide: " + URL, URL));
		assertEquals("/youtube/v3/videos?part=snippet,localizations", seen.get(1).address());
		JsonNode body = JSON.readTree(seen.get(1).body());
		assertEquals("One paragraph only.\n\nWritten guide: " + URL, body.path("snippet").path("description").asText());
		assertEquals("Tamil first.\n\nWritten guide: " + URL + "\n\nTamil second.", body.path("localizations").path("ta").path("description").asText());
		assertEquals("Tamil title", body.path("localizations").path("ta").path("title").asText());
	}

	@Test
	void aDescriptionThatHasTheLinkIsLeftAlone() {
		video = item("First.\n\nWritten guide: " + URL, null);
		assertEquals(YoutubeClient.Added.THERE, client.addToDescription(TOKEN, VIDEO, "Written guide: " + URL, URL));
		assertEquals(1, seen.size());
	}

	@Test
	void aFullDescriptionIsNotChanged() {
		video = item("x".repeat(4990), null);
		assertEquals(YoutubeClient.Added.TOO_LONG, client.addToDescription(TOKEN, VIDEO, "Written guide: " + URL, URL));
		assertTrue(seen.stream().noneMatch(one -> "PUT".equals(one.method())));
	}
}
