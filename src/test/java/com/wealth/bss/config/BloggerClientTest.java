package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.wealth.bss.config.ExternalApiException.Code;

// The Blogger calls are checked against a local server that answers like Blogger; nothing reaches the real one and the token is made up.
class BloggerClientTest {

	private static final String TOKEN = "made-up-token-for-tests";
	private static final String BLOG = "1234567890";
	private static final String POST = "987654321";
	private static final ObjectMapper JSON = new ObjectMapper();

	private record Seen(String method, String address, String authorization, String body) {
	}

	private record Answer(int status, String body) {
	}

	private HttpServer server;
	private BloggerClient client;
	private final List<Seen> seen = new CopyOnWriteArrayList<>();
	private volatile Function<Seen, Answer> answers = one -> new Answer(200, "{}");

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			Seen one = new Seen(exchange.getRequestMethod(), exchange.getRequestURI().toString(), exchange.getRequestHeaders().getFirst("Authorization"),
					new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			seen.add(one);
			byte[] bytes = answers.apply(one).body().getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(answers.apply(one).status(), bytes.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(bytes);
			}
			exchange.close();
		});
		server.start();
		client = new BloggerClient(new ExternalApiCaller(null), "http://127.0.0.1:" + server.getAddress().getPort());
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	@Test
	void theBlogsOfTheAccountAreRead() {
		answers = one -> new Answer(200, "{\"items\":[{\"id\":\"" + BLOG + "\",\"name\":\"Digital notes\",\"url\":\"http://digital-notes.blogspot.com/\"},{\"id\":\"not-a-number\",\"url\":\"http://x.blogspot.com/\"}]}");
		List<BloggerClient.Blog> blogs = client.blogs(TOKEN);
		assertEquals(List.of(new BloggerClient.Blog(BLOG, "Digital notes", "http://digital-notes.blogspot.com/")), blogs);
		assertEquals("GET", seen.get(0).method());
		assertEquals("/blogger/v3/users/self/blogs", seen.get(0).address());
		assertEquals("Bearer " + TOKEN, seen.get(0).authorization());
	}

	@Test
	void anAccountWithoutBlogsGivesAnEmptyList() {
		assertTrue(client.blogs(TOKEN).isEmpty());
	}

	@Test
	void aPostIsMadeAsADraft() throws IOException {
		answers = one -> new Answer(200, "{\"id\":\"" + POST + "\",\"status\":\"DRAFT\"}");
		BloggerClient.Post post = client.draft(TOKEN, BLOG, "A title", "<p>Text</p>", List.of("Safety", "AI"));
		assertEquals(new BloggerClient.Post(POST, null, null, "DRAFT"), post);
		assertEquals("POST", seen.get(0).method());
		assertEquals("/blogger/v3/blogs/" + BLOG + "/posts?isDraft=true", seen.get(0).address());
		JsonNode body = JSON.readTree(seen.get(0).body());
		assertEquals("A title", body.path("title").asText());
		assertEquals("<p>Text</p>", body.path("content").asText());
		assertEquals("AI", body.path("labels").path(1).asText());
		assertEquals(1, seen.size());
	}

	@Test
	void aDraftIsChangedInPlace() {
		answers = one -> new Answer(200, "{\"id\":\"" + POST + "\",\"status\":\"DRAFT\"}");
		client.change(TOKEN, BLOG, POST, "New title", "<p>New</p>", List.of());
		assertEquals("PATCH", seen.get(0).method());
		assertEquals("/blogger/v3/blogs/" + BLOG + "/posts/" + POST, seen.get(0).address());
	}

	@Test
	void aDraftIsScheduledAtTheTimeGiven() {
		answers = one -> new Answer(200, "{\"id\":\"" + POST + "\",\"status\":\"SCHEDULED\",\"url\":\"http://digital-notes.blogspot.com/2026/12/a-title.html\",\"published\":\"2026-12-31T17:15:00+05:30\"}");
		BloggerClient.Post post = client.schedule(TOKEN, BLOG, POST, Instant.parse("2026-12-31T11:45:00Z"));
		assertEquals("http://digital-notes.blogspot.com/2026/12/a-title.html", post.url());
		assertEquals(Instant.parse("2026-12-31T11:45:00Z"), post.onlineAt());
		assertEquals("/blogger/v3/blogs/" + BLOG + "/posts/" + POST + "/publish?publishDate=2026-12-31T11%3A45%3A00Z", seen.get(0).address());
		assertEquals("POST", seen.get(0).method());
	}

	@Test
	void theOnlinePostsAreReadPageByPageWithHttpsAddresses() {
		answers = one -> new Answer(200, one.address().contains("pageToken=next-1")
				? "{\"items\":[{\"id\":\"222\",\"url\":\"http://digital-notes.blogspot.com/2026/12/b.html\",\"title\":\"B\",\"content\":\"<p>b</p>\"}]}"
				: "{\"nextPageToken\":\"next-1\",\"items\":[{\"id\":\"111\",\"url\":\"http://digital-notes.blogspot.com/2026/12/a.html\",\"title\":\"A\",\"content\":\"<p>a</p>\",\"labels\":[\"AI\",\"Careers\"]},"
						+ "{\"id\":\"not-a-number\",\"url\":\"http://digital-notes.blogspot.com/x.html\"}]}");
		List<BloggerClient.LivePost> posts = client.livePosts(TOKEN, BLOG);
		assertEquals(List.of(new BloggerClient.LivePost("111", "https://digital-notes.blogspot.com/2026/12/a.html", "A", "<p>a</p>", List.of("AI", "Careers")),
				new BloggerClient.LivePost("222", "https://digital-notes.blogspot.com/2026/12/b.html", "B", "<p>b</p>", List.of())), posts);
		assertEquals("/blogger/v3/blogs/" + BLOG + "/posts?status=live&fetchBodies=true&orderBy=published&maxResults=50", seen.get(0).address());
		assertEquals("/blogger/v3/blogs/" + BLOG + "/posts?status=live&fetchBodies=true&orderBy=published&maxResults=50&pageToken=next-1", seen.get(1).address());
		assertEquals(2, seen.size());
	}

	@Test
	void onlyTheTextOfAPostIsChanged() throws IOException {
		answers = one -> new Answer(200, "{\"id\":\"" + POST + "\",\"status\":\"LIVE\",\"content\":\"<p>kept</p>\"}");
		assertEquals("<p>kept</p>", client.content(TOKEN, BLOG, POST, "<p>New</p>"));
		assertEquals("PATCH", seen.get(0).method());
		assertEquals("/blogger/v3/blogs/" + BLOG + "/posts/" + POST, seen.get(0).address());
		JsonNode body = JSON.readTree(seen.get(0).body());
		assertEquals("<p>New</p>", body.path("content").asText());
		assertEquals(1, body.size());
	}

	@Test
	void thePageViewsAreRead() {
		answers = one -> new Answer(200, "{\"counts\":[{\"timeRange\":\"ALL_TIME\",\"count\":\"412\"}]}");
		assertEquals(412L, client.pageViews(TOKEN, BLOG));
		assertEquals("/blogger/v3/blogs/" + BLOG + "/pageviews?range=all", seen.get(0).address());
	}

	@Test
	void anAnswerWithoutACountIsNotANumber() {
		assertEquals(Code.MAPPING_FAILED, assertThrows(ExternalApiException.class, () -> client.pageViews(TOKEN, BLOG)).code());
	}

	@Test
	void anApiThatIsOffIsASetUpFault() {
		answers = one -> new Answer(403, "{\"error\":{\"code\":403,\"errors\":[{\"reason\":\"accessNotConfigured\"}]}}");
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.blogs(TOKEN)).code());
	}

	@Test
	void aRefusedTokenIsASignInFault() {
		answers = one -> new Answer(401, "{\"error\":{\"code\":401}}");
		ExternalApiException e = assertThrows(ExternalApiException.class, () -> client.blogs(TOKEN));
		assertEquals(Code.AUTH_REFUSED, e.code());
		assertTrue(e.refused());
	}

	@Test
	void aRefusalNeverCarriesTheAnswerBody() {
		answers = one -> new Answer(400, "{\"error\":{\"code\":400,\"message\":\"secret words of the answer\",\"errors\":[{\"reason\":\"invalid\"}]}}");
		ExternalApiException e = assertThrows(ExternalApiException.class, () -> client.draft(TOKEN, BLOG, "t", "h", List.of()));
		assertEquals(Code.REFUSED, e.code());
		assertEquals("Blogger answered HTTP 400 (invalid)", e.getMessage());
	}

	@Test
	void anIdThatIsNotANumberIsNeverSent() {
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.pageViews(TOKEN, "12/../3")).code());
		assertEquals(Code.CONFIG_ERROR, assertThrows(ExternalApiException.class, () -> client.blogs(" ")).code());
		assertNull(seen.stream().findFirst().orElse(null));
	}
}
