package com.wealth.bss.config;

import java.net.http.HttpRequest;
import java.util.function.Function;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wealth.bss.config.KaggleClient.Answer;
import com.wealth.bss.config.KaggleClient.Result;

// The render worker on one user's Modal account: is the worker key good, start a session, stop every session.
// The worker key goes only in the Authorization header and is never logged. Every call is counted as outside usage (provider modal).
@Component
public class ModalClient {

	private static final String PROVIDER = "modal";
	private static final String LABEL = "Modal";
	private static final int NOTE_MAX = 200;

	private final ObjectMapper mapper = new ObjectMapper();
	private final ExternalApiCaller caller;
	private final String base;

	// base: the worker's address with %s where the workspace name goes.
	public ModalClient(ExternalApiCaller caller, @Value("${WEALTH_MODAL_URL:https://%s--wealth-render-worker.modal.run}") String base) {
		this.caller = caller;
		this.base = base;
	}

	public Result check(String account, String key) {
		return send("hello", true, account, key, builder -> builder.GET().build(), "/hello");
	}

	// Starts one session: the worker renders waiting parts with the render key and stops by itself after idle minutes without work.
	public Result start(String account, String key, String site, String renderKey, int idleMinutes) {
		return start(account, key, site, renderKey, idleMinutes, "parts", false);
	}

	// The same for a session that makes the shots of AI videos with the small Wan model.
	public Result startShots(String account, String key, String site, String renderKey, int idleMinutes) {
		return start(account, key, site, renderKey, idleMinutes, "shots", false);
	}

	// The same on the larger card, which can hold the better model for shots marked high.
	public Result startShotsBig(String account, String key, String site, String renderKey, int idleMinutes) {
		return start(account, key, site, renderKey, idleMinutes, "shots", true);
	}

	private Result start(String account, String key, String site, String renderKey, int idleMinutes, String work, boolean high) {
		ObjectNode body = mapper.createObjectNode();
		body.put("site", site);
		body.put("key", renderKey);
		body.put("idle", idleMinutes);
		body.put("work", work);
		if (high) {
			body.put("high", true);
		}
		return send("start", false, account, key, builder -> builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(), "/start");
	}

	// Stops every session of the worker at once, so no machine stays on.
	public Result stop(String account, String key) {
		return send("stop", true, account, key, builder -> builder.POST(HttpRequest.BodyPublishers.noBody()).build(), "/stop");
	}

	// True when the worker answers that no machine of it is on.
	public boolean idle(String account, String key) {
		return "idle".equals(send("status", true, account, key, builder -> builder.GET().build(), "/status").note());
	}

	private Result send(String endpoint, boolean retry, String account, String key, Function<HttpRequest.Builder, HttpRequest> build, String path) {
		try {
			String root = ExternalApiCaller.root(LABEL, String.format(base, account.toLowerCase()));
			HttpRequest request = build.apply(ExternalApiCaller.request(root + path).header("Authorization", "Bearer " + key));
			return caller.send(new ExternalApiCaller.Call(PROVIDER, LABEL, endpoint, request, retry), reply -> {
				JsonNode json = reply.json();
				String note = cut(json.path("note").asText(json.path("detail").asText("")));
				if (reply.ok()) {
					return json.path("ok").asBoolean(false) ? new Result(Answer.OK, json.has("running") ? json.path("running").asInt(1) == 0 ? "idle" : "on" : "") : new Result(Answer.REFUSED, note);
				}
				return new Result(reply.status() == 401 || reply.status() == 403 ? Answer.KEY_REFUSED : Answer.REFUSED, note);
			});
		} catch (ExternalApiException | IllegalArgumentException e) {
			return new Result(Answer.UNREACHABLE, "");
		}
	}

	private static String cut(String text) {
		String clean = text == null ? "" : text.replaceAll("\\s+", " ").trim();
		return clean.length() > NOTE_MAX ? clean.substring(0, NOTE_MAX) : clean;
	}
}
