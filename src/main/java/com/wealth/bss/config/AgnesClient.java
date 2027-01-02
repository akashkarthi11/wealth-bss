package com.wealth.bss.config;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Iterator;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

// Agnes AI's video API: ask for one clip from a picture and words, ask how it is doing, fetch the finished clip.
// The key goes only in the Authorization header and is never logged. The request fields are the ones Agnes itself accepted on 2 Jan 2027.
@Component
public class AgnesClient {

	// ok: Agnes took the request. id: the clip's id. said: Agnes's own words when it refused, cut short. full: its queue had no room, so asking again later may work.
	public record Made(boolean ok, String id, String said, boolean full) {

		public Made(boolean ok, String id, String said) {
			this(ok, id, said, false);
		}
	}

	// state: Agnes's word for the clip in small letters; address: where the finished clip is, or empty; said: its answer cut short.
	public record Now(String state, String address, String said) {
	}

	private static final String PROVIDER = "agnes";
	private static final String LABEL = "Agnes AI";
	private static final int SAID_MAX = 400;
	private static final int FETCH_SECONDS = 120;

	private final ObjectMapper mapper = new ObjectMapper();
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build();
	private final ExternalApiCaller caller;
	private final String base;
	private final String key;
	private final String model;
	private final String imageField;

	public AgnesClient(ExternalApiCaller caller, @Value("${WEALTH_AGNES_URL:https://apihub.agnes-ai.com}") String base, @Value("${WEALTH_AGNES_KEY:}") String key,
			@Value("${WEALTH_AGNES_MODEL:agnes-video-2.5-flash}") String model, @Value("${WEALTH_AGNES_IMAGE_FIELD:first_frame}") String imageField) {
		this.caller = caller;
		this.base = base;
		this.key = key == null ? "" : key.trim();
		this.model = model;
		this.imageField = imageField;
	}

	public boolean ready() {
		return !key.isEmpty();
	}

	public String model() {
		return model;
	}

	// Asks Agnes for its model list, which proves the key: empty when it is accepted, else its answer cut short.
	public String check() {
		try {
			return caller.send(new ExternalApiCaller.Call(PROVIDER, LABEL, "check", request("/v1/models").GET().build(), true),
					reply -> reply.status() >= 200 && reply.status() < 300 ? "" : cut(reply.status() + " " + reply.body()));
		} catch (ExternalApiException | IllegalArgumentException e) {
			return cut(e.getMessage());
		}
	}

	// Asks for one 720P clip. picture is a data address of the first picture, or null for words alone.
	// With a picture the clip takes the picture's shape, and Agnes refuses a shape of its own; from words alone it is upright.
	public Made make(String words, String picture, int seconds) {
		ObjectNode body = mapper.createObjectNode();
		body.put("model", model);
		body.put("prompt", words);
		body.put("mode", picture == null ? "text" : "keyframe");
		body.put("seconds", String.valueOf(seconds));
		body.put("size", "720P");
		if (picture == null) {
			body.put("aspect_ratio", "9:16");
		} else {
			body.put(imageField, picture);
		}
		try {
			HttpRequest request = request("/v1/videos").header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
			return caller.send(new ExternalApiCaller.Call(PROVIDER, LABEL, "make", request, false), reply -> {
				JsonNode json = reply.json();
				String id = first(json, "video_id", "id", "task_id");
				boolean ok = reply.status() >= 200 && reply.status() < 300 && !id.isEmpty();
				return new Made(ok, id, ok ? "" : cut(reply.status() + " " + reply.body()), reply.status() == 503 || "video_queue_full".equals(json.path("code").asText("")));
			});
		} catch (ExternalApiException | IllegalArgumentException e) {
			return new Made(false, "", cut(e.getMessage()));
		}
	}

	// Two ways to ask are described; the first that answers is used.
	public Now now(String id) {
		String[] paths = { "/agnesapi?video_id=" + encode(id) + "&model_name=" + encode(model), "/v1/videos/" + encode(id) };
		Now last = new Now("", "", "");
		for (String path : paths) {
			try {
				Now now = caller.send(new ExternalApiCaller.Call(PROVIDER, LABEL, "status", request(path).GET().build(), true), reply -> {
					if (reply.status() < 200 || reply.status() >= 300) {
						return new Now("", "", cut(reply.status() + " " + reply.body()));
					}
					JsonNode json = reply.json();
					return new Now(first(json, "status", "state").toLowerCase(), clipAddress(json), cut(reply.body()));
				});
				if (!now.state().isEmpty() || !now.address().isEmpty()) {
					return now;
				}
				last = now;
			} catch (ExternalApiException | IllegalArgumentException e) {
				last = new Now("", "", cut(e.getMessage()));
			}
		}
		return last;
	}

	// The finished clip, or null when it is not a usable https address or is larger than max. No key is sent with it.
	public byte[] fetch(String address, long max) {
		try {
			URI uri = URI.create(address);
			if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
				return null;
			}
			HttpResponse<InputStream> answer = http.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(FETCH_SECONDS)).GET().build(), HttpResponse.BodyHandlers.ofInputStream());
			try (InputStream in = answer.body()) {
				if (answer.statusCode() != 200) {
					return null;
				}
				byte[] bytes = in.readNBytes((int) max + 1);
				return bytes.length == 0 || bytes.length > max ? null : bytes;
			}
		} catch (IOException | IllegalArgumentException e) {
			return null;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		}
	}

	private HttpRequest.Builder request(String path) {
		return ExternalApiCaller.request(ExternalApiCaller.root(LABEL, base) + path).header("Authorization", "Bearer " + key);
	}

	// The value of the first of these names, at the top or inside "data".
	private static String first(JsonNode json, String... names) {
		for (JsonNode where : new JsonNode[] { json, json.path("data") }) {
			for (String name : names) {
				String value = where.path(name).asText("");
				if (!value.isEmpty()) {
					return value;
				}
			}
		}
		return "";
	}

	// The first https address of a video file anywhere in the answer.
	static String clipAddress(JsonNode json) {
		if (json.isTextual()) {
			String text = json.asText();
			return text.matches("(?i)^https://\\S+\\.(mp4|webm|mov)(\\?\\S*)?$") ? text : "";
		}
		Iterator<JsonNode> inside = json.elements();
		while (inside.hasNext()) {
			String found = clipAddress(inside.next());
			if (!found.isEmpty()) {
				return found;
			}
		}
		return "";
	}

	private static String encode(String text) {
		return URLEncoder.encode(text, StandardCharsets.UTF_8);
	}

	private static String cut(String text) {
		String clean = text == null ? "" : text.replaceAll("\\s+", " ").trim();
		return clean.length() > SAID_MAX ? clean.substring(0, SAID_MAX) : clean;
	}
}
