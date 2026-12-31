package com.wealth.bss.config;

import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.config.ExternalApiException.Code;

// Google Search Console, called with a token of the blog's own sign-in: the blog as a property, its sitemap, and what Google says about one page.
@Component
public class SearchConsoleClient {

	// The right the app asks for beside Blogger's: add the blog and its sitemap, and read Google's state of its pages.
	public static final String SCOPE = "https://www.googleapis.com/auth/webmasters";
	public static final String PROVIDER = "search-console";
	private static final String LABEL = "Google Search Console";
	private static final String SITES_ROOT = "https://www.googleapis.com";
	private static final String INSPECT_ROOT = "https://searchconsole.googleapis.com";
	private static final String SITES = "/webmasters/v3/sites/";
	private static final String INSPECT = "/v1/urlInspection/index:inspect";
	private static final String JSON_TYPE = "application/json; charset=UTF-8";
	private static final int UNAUTHORIZED = 401;
	private static final int FORBIDDEN = 403;
	private static final int TOO_MANY = 429;
	private static final Set<String> LIMIT_REASONS = Set.of("quotaExceeded", "dailyLimitExceeded", "rateLimitExceeded", "userRateLimitExceeded", "RATE_LIMIT_EXCEEDED");
	private static final Set<String> OFF_REASONS = Set.of("accessNotConfigured", "SERVICE_DISABLED");
	private static final ObjectMapper JSON = new ObjectMapper();

	private final ExternalApiCaller caller;
	private final String sitesRoot;
	private final String inspectRoot;

	@Autowired
	public SearchConsoleClient(ExternalApiCaller caller) {
		this(caller, SITES_ROOT, INSPECT_ROOT);
	}

	// A test points the calls at a local server.
	SearchConsoleClient(ExternalApiCaller caller, String sitesRoot, String inspectRoot) {
		this.caller = caller;
		this.sitesRoot = sitesRoot;
		this.inspectRoot = inspectRoot;
	}

	// Adds the blog to the signed-in account's Search Console and sends its sitemap. Safe to repeat.
	public void sendSitemap(String token, String site, String sitemap) {
		String path = SITES + encode(site);
		read("sites.add", signed(sitesRoot, path, token).PUT(BodyPublishers.noBody()).build());
		read("sitemaps.submit", signed(sitesRoot, path + "/sitemaps/" + encode(sitemap), token).PUT(BodyPublishers.noBody()).build());
	}

	// Google's words for one page of the blog, such as "Submitted and indexed"; empty when it gives none.
	public String coverage(String token, String site, String page) {
		String body = JSON.createObjectNode().put("inspectionUrl", page).put("siteUrl", site).toString();
		HttpRequest request = signed(inspectRoot, INSPECT, token).header("Content-Type", JSON_TYPE).POST(BodyPublishers.ofString(body)).build();
		return read("urlInspection.inspect", request).path("inspectionResult").path("indexStatusResult").path("coverageState").asText("");
	}

	private static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8);
	}

	// A request that carries the blog's token; a blank token is never sent.
	private static HttpRequest.Builder signed(String apiRoot, String path, String token) {
		if (token == null || token.isBlank()) {
			throw new ExternalApiException(Code.CONFIG_ERROR, "The blog sign-in is not usable");
		}
		return ExternalApiCaller.request(ExternalApiCaller.root(LABEL, apiRoot) + path).header("Authorization", "Bearer " + token);
	}

	// The answer to a call; only the status and the reason code of a refusal are read. CONFIG_ERROR = the API is off for the app's Google project.
	private JsonNode read(String endpoint, HttpRequest request) {
		return caller.send(new ExternalApiCaller.Call(PROVIDER, LABEL, endpoint, request, true), reply -> {
			if (reply.ok()) {
				return reply.json();
			}
			int status = reply.status();
			JsonNode error = reply.json().path("error");
			Set<String> reasons = new HashSet<>();
			error.path("errors").forEach(one -> reasons.add(one.path("reason").asText("")));
			error.path("details").forEach(one -> reasons.add(one.path("reason").asText("")));
			if (status == UNAUTHORIZED) {
				throw new ExternalApiException(Code.AUTH_REFUSED, status, "Google Search Console did not accept the sign-in");
			}
			if (status == FORBIDDEN && reasons.stream().anyMatch(OFF_REASONS::contains)) {
				throw new ExternalApiException(Code.CONFIG_ERROR, status, "The Search Console API is not switched on for the app's Google project");
			}
			if (status == TOO_MANY || status == FORBIDDEN && reasons.stream().anyMatch(LIMIT_REASONS::contains)) {
				throw new ExternalApiException(Code.SLOW_DOWN, status, "Google Search Console's limit is used up for now");
			}
			throw new ExternalApiException(status >= 500 ? Code.REMOTE_ERROR : Code.REFUSED, status, "Google Search Console answered HTTP " + status);
		});
	}
}
