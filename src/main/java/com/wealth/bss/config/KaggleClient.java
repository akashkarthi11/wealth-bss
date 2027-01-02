package com.wealth.bss.config;

import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

// Kaggle's API for one user's key: is the key good, start a private script with a graphics card, and how that script is doing.
// The key goes only in the Authorization header and is never logged. Every call is counted as outside usage (provider kaggle).
@Component
public class KaggleClient {

	public enum Answer {
		OK, KEY_REFUSED, REFUSED, UNREACHABLE
	}

	// note: Kaggle's own words when it refused, cut short; empty otherwise.
	public record Result(Answer answer, String note) {
	}

	// status: Kaggle's word for the script (queued, running, complete, error, cancelled); failure: its message for an error.
	public record Status(Answer answer, String status, String failure) {
	}

	private static final String PROVIDER = "kaggle";
	private static final String LABEL = "Kaggle";
	private static final String NEW_KEY_PREFIX = "KGAT_";
	private static final int NOTE_MAX = 200;
	private static final int LOG_MAX = 200;

	private final ObjectMapper mapper = new ObjectMapper();
	private final ExternalApiCaller caller;
	private final String base;
	// Kaggle's newer address; removing a notebook exists only there.
	private final String service;

	@Autowired
	public KaggleClient(ExternalApiCaller caller, @Value("${WEALTH_KAGGLE_URL:https://www.kaggle.com/api/v1}") String base,
			@Value("${WEALTH_KAGGLE_SERVICE_URL:https://api.kaggle.com/v1}") String service) {
		this.caller = caller;
		this.base = base;
		this.service = service;
	}

	KaggleClient(ExternalApiCaller caller, String base) {
		this(caller, base, base);
	}

	public Result check(String account, String key) {
		return send("check", true, () -> request(account, key, "/kernels/list?user=" + encode(account) + "&pageSize=1").GET().build());
	}

	// The Kaggle user name a key belongs to, or empty when Kaggle does not say. A new-style key is accepted with any name, so the typed one proves nothing.
	public String owner(String account, String key) {
		try {
			HttpRequest request = request(account, key, "/hello").GET().build();
			return caller.send(new ExternalApiCaller.Call(PROVIDER, LABEL, "hello", request, true), reply -> {
				JsonNode json = reply.json();
				return answerOf(reply.status()) == Answer.OK ? cut(json.path("userName").asText(json.path("username").asText(""))) : "";
			});
		} catch (ExternalApiException | IllegalArgumentException e) {
			return "";
		}
	}

	// Saves the script as the user's private kernel <account>/<slug> and runs it with a graphics card and internet.
	public Result push(String account, String key, String slug, String title, String script) {
		ObjectNode body = mapper.createObjectNode();
		body.put("slug", account + "/" + slug);
		body.put("newTitle", title);
		body.put("text", script);
		body.put("language", "python");
		body.put("kernelType", "script");
		body.put("isPrivate", true);
		body.put("enableGpu", true);
		body.put("enableInternet", true);
		return send("push", false,
				() -> request(account, key, "/kernels/push").header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build());
	}

	public Status status(String account, String key, String slug) {
		try {
			HttpRequest request = request(account, key, "/kernels/status?userName=" + encode(account) + "&kernelSlug=" + encode(slug)).GET().build();
			return caller.send(new ExternalApiCaller.Call(PROVIDER, LABEL, "status", request, true), reply -> {
				JsonNode json = reply.json();
				return new Status(answerOf(reply.status()), json.path("status").asText("").toLowerCase(), cut(json.path("failureMessage").asText("")));
			});
		} catch (ExternalApiException | IllegalArgumentException e) {
			return new Status(Answer.UNREACHABLE, "", "");
		}
	}

	// The last lines the script printed on Kaggle, in one line; empty when Kaggle gives none. Anything that looks like a render key is hidden.
	public String log(String account, String key, String slug) {
		try {
			HttpRequest request = request(account, key, "/kernels/output?userName=" + encode(account) + "&kernelSlug=" + encode(slug)).GET().build();
			return caller.send(new ExternalApiCaller.Call(PROVIDER, LABEL, "log", request, true), reply -> {
				if (answerOf(reply.status()) != Answer.OK) {
					return "";
				}
				String raw = reply.json().path("log").asText("");
				StringBuilder text = new StringBuilder();
				try {
					// The log comes as a list of pieces, each with its text in "data".
					JsonNode pieces = mapper.readTree(raw);
					if (pieces.isArray()) {
						pieces.forEach(piece -> text.append(piece.path("data").asText("")));
					} else {
						text.append(raw);
					}
				} catch (com.fasterxml.jackson.core.JsonProcessingException e) {
					text.append(raw);
				}
				String clean = text.toString().replaceAll("rk_[A-Za-z0-9_-]{8,}", "rk_(hidden)").replaceAll("\\s+", " ").trim();
				return clean.length() > LOG_MAX ? clean.substring(clean.length() - LOG_MAX) : clean;
			});
		} catch (ExternalApiException | IllegalArgumentException e) {
			return "";
		}
	}

	// Removes the user's kernel <account>/<slug> together with every session Kaggle still holds for it. The next push makes it again.
	public Result delete(String account, String key, String slug) {
		ObjectNode body = mapper.createObjectNode();
		body.put("userName", account);
		body.put("kernelSlug", slug);
		return send("delete", false, () -> requestAt(service, account, key, "/kernels.KernelsApiService/DeleteKernel").header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(body.toString())).build());
	}

	private Result send(String endpoint, boolean retry, Supplier<HttpRequest> request) {
		try {
			return caller.send(new ExternalApiCaller.Call(PROVIDER, LABEL, endpoint, request.get(), retry), reply -> {
				JsonNode json = reply.json();
				// A push can come back 200 with the reason it was not accepted in "error".
				// The newer address puts its words in error.message.
				JsonNode said = json.path("error");
				String error = cut(said.isObject() ? said.path("message").asText("") : said.asText(""));
				Answer answer = answerOf(reply.status());
				if (answer == Answer.OK) {
					return new Result(error.isEmpty() ? Answer.OK : Answer.REFUSED, error);
				}
				return new Result(answer, error.isEmpty() ? cut(json.path("message").asText("")) : error);
			});
		} catch (ExternalApiException | IllegalArgumentException e) {
			return new Result(Answer.UNREACHABLE, "");
		}
	}

	private HttpRequest.Builder request(String account, String key, String path) {
		return requestAt(base, account, key, path);
	}

	private HttpRequest.Builder requestAt(String address, String account, String key, String path) {
		String proof = key.startsWith(NEW_KEY_PREFIX) ? "Bearer " + key : "Basic " + Base64.getEncoder().encodeToString((account + ":" + key).getBytes(StandardCharsets.UTF_8));
		return ExternalApiCaller.request(ExternalApiCaller.root(LABEL, address) + path).header("Authorization", proof);
	}

	private static Answer answerOf(int status) {
		if (status >= 200 && status < 300) {
			return Answer.OK;
		}
		return status == 401 || status == 403 ? Answer.KEY_REFUSED : Answer.REFUSED;
	}

	private static String encode(String text) {
		return URLEncoder.encode(text, StandardCharsets.UTF_8);
	}

	private static String cut(String text) {
		String clean = text == null ? "" : text.replaceAll("\\s+", " ").trim();
		return clean.length() > NOTE_MAX ? clean.substring(0, NOTE_MAX) : clean;
	}
}
