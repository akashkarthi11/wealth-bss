package com.wealth.bss.config;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.model.dto.jobs.JobFeedPostingDto;

// Reads job links out of a Naukri or LinkedIn job alert email. Only links to naukri.com job pages and linkedin.com job views are taken; the tracking part of the address is cut off,
// so nothing personal is stored. Pure: no mailbox, no database.
public final class JobAlertParser {

	private static final Pattern ANCHOR = Pattern.compile("<a\\b[^>]*?href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</a>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
	private static final Pattern NAUKRI_PATH = Pattern.compile("^/job-listings-[a-z0-9-]*?-(\\d{6,})/?$");
	private static final Pattern LINKEDIN_PATH = Pattern.compile("^/(?:comm/)?jobs/view/(?:[a-z0-9-]*-)?(\\d{6,})/?$");
	private static final Set<String> BUTTON_WORDS = Set.of("apply", "apply now", "view job", "view jobs", "view", "see job", "see details", "view details", "quick apply", "easy apply", "see all jobs", "unsubscribe");
	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

	private JobAlertParser() {
	}

	// The jobs in one mail, each once. A mail from any other sender gives none.
	public static List<JobFeedPostingDto> parse(String from, String html, long receivedAtMs) {
		List<JobFeedPostingDto> out = new ArrayList<>();
		String sender = from == null ? "" : from.toLowerCase(Locale.ROOT);
		boolean naukriMail = sender.contains("naukri.com");
		boolean linkedinMail = sender.contains("linkedin.com");
		if (html == null || (!naukriMail && !linkedinMail)) {
			return out;
		}
		String posted = receivedAtMs > 0 ? Instant.ofEpochMilli(receivedAtMs).atZone(IST).toLocalDate().toString() : null;
		Map<String, JobFeedPostingDto> byId = new LinkedHashMap<>();
		Matcher m = ANCHOR.matcher(html);
		while (m.find() && byId.size() < WealthServiceConstants.JOB_ALERT_JOBS_MAX) {
			String href = m.group(1).replace("&amp;", "&").trim();
			String label = label(m.group(2));
			JobFeedPostingDto job = naukriMail ? naukri(href, label) : linkedin(href, label);
			if (job == null) {
				continue;
			}
			job.setPostedOn(posted);
			JobFeedPostingDto kept = byId.get(job.getSourceId());
			if (kept == null || (kept.getTitle().isEmpty() && !job.getTitle().isEmpty())) {
				byId.put(job.getSourceId(), job);
			}
		}
		for (JobFeedPostingDto job : byId.values()) {
			if (job.getTitle().isEmpty()) {
				job.setTitle("Job on " + (naukriMail ? "Naukri" : "LinkedIn"));
			}
			out.add(job);
		}
		return out;
	}

	private static JobFeedPostingDto naukri(String href, String label) {
		URI uri = uri(href);
		if (uri == null || !host(uri, "naukri.com")) {
			return null;
		}
		Matcher id = NAUKRI_PATH.matcher(uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT));
		if (!id.matches()) {
			return null;
		}
		return posting(WealthServiceConstants.JOB_SOURCE_NAUKRI_ALERT, id.group(1), label, "https://www.naukri.com" + uri.getPath().toLowerCase(Locale.ROOT));
	}

	private static JobFeedPostingDto linkedin(String href, String label) {
		URI uri = uri(href);
		if (uri == null || !host(uri, "linkedin.com")) {
			return null;
		}
		Matcher id = LINKEDIN_PATH.matcher(uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT));
		if (!id.matches()) {
			return null;
		}
		return posting(WealthServiceConstants.JOB_SOURCE_LINKEDIN_ALERT, id.group(1), label, "https://www.linkedin.com/jobs/view/" + id.group(1));
	}

	private static JobFeedPostingDto posting(String source, String id, String label, String url) {
		JobFeedPostingDto p = new JobFeedPostingDto();
		p.setSource(source);
		p.setSourceId(id);
		p.setTitle(label);
		p.setCompany("");
		p.setLocation("");
		p.setDescription("");
		p.setUrl(url);
		return p;
	}

	private static URI uri(String href) {
		try {
			URI u = new URI(href);
			return "https".equalsIgnoreCase(u.getScheme()) && u.getHost() != null ? u : null;
		} catch (URISyntaxException e) {
			return null;
		}
	}

	private static boolean host(URI uri, String domain) {
		String h = uri.getHost().toLowerCase(Locale.ROOT);
		return h.equals(domain) || h.endsWith("." + domain);
	}

	// The visible words of a link: tags removed, spaces folded; a button word or an overlong text counts as no title.
	private static String label(String inner) {
		String text = inner.replaceAll("<[^>]*>", " ").replace("&nbsp;", " ").replace("&amp;", "&").replaceAll("\\s+", " ").trim();
		return BUTTON_WORDS.contains(text.toLowerCase(Locale.ROOT)) || text.length() > WealthServiceConstants.JOB_FEED_TITLE_MAX_LENGTH ? "" : text;
	}
}
