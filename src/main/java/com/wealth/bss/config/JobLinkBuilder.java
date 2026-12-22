package com.wealth.bss.config;

import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.wealth.common.model.dto.jobs.JobLinkDto;
import com.wealth.common.model.dto.jobs.JobProfileDto;

// Builds the Naukri and LinkedIn search addresses from a user's answers. Pure: nothing is fetched from either site.
public final class JobLinkBuilder {

	public static final String SITE_NAUKRI = "naukri";
	public static final String SITE_LINKEDIN = "linkedin";
	private static final String NAUKRI = "https://www.naukri.com/";
	private static final String LINKEDIN = "https://www.linkedin.com/jobs/search/?keywords=";
	private static final String LINKEDIN_DEFAULT_PLACE = "India";

	private JobLinkBuilder() {
	}

	// One card per title x place x site: the main title first, then the others; no place gives one card per title and site.
	public static List<JobLinkDto> build(JobProfileDto p) {
		List<JobLinkDto> links = new ArrayList<>();
		if (p == null || p.getTargetRole() == null || p.getTargetRole().isBlank()) {
			return links;
		}
		List<String> titles = new ArrayList<>();
		titles.add(p.getTargetRole());
		if (p.getOtherRoles() != null) {
			titles.addAll(p.getOtherRoles());
		}
		List<String> places = p.getLocations() == null || p.getLocations().isEmpty() ? List.of("") : p.getLocations();
		for (String title : titles) {
			for (String place : places) {
				links.add(card(SITE_NAUKRI, title, place, naukri(title, place, p)));
				links.add(card(SITE_LINKEDIN, title, place, linkedin(title, place, p)));
			}
		}
		return links;
	}

	static String naukri(String title, String place, JobProfileDto p) {
		StringBuilder url = new StringBuilder(NAUKRI).append(slug(title)).append("-jobs");
		if (!place.isBlank()) {
			url.append("-in-").append(slug(place));
		}
		if (p.getExperienceYears() != null) {
			url.append("?experience=").append(p.getExperienceYears().setScale(0, RoundingMode.HALF_UP).toPlainString());
		}
		return url.toString();
	}

	static String linkedin(String title, String place, JobProfileDto p) {
		StringBuilder url = new StringBuilder(LINKEDIN).append(encode(title)).append("&location=").append(encode(place.isBlank() ? LINKEDIN_DEFAULT_PLACE : place));
		String mode = p.getWorkMode() == null ? "" : p.getWorkMode();
		switch (mode) {
		case "onsite" -> url.append("&f_WT=1");
		case "remote" -> url.append("&f_WT=2");
		case "hybrid" -> url.append("&f_WT=3");
		default -> {
		}
		}
		return url.toString();
	}

	// Lower case words joined by "-", the shape Naukri uses in its own addresses.
	static String slug(String text) {
		String s = text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
		return s.isEmpty() ? "jobs" : s;
	}

	private static String encode(String text) {
		return URLEncoder.encode(text, StandardCharsets.UTF_8);
	}

	private static JobLinkDto card(String site, String title, String place, String url) {
		JobLinkDto card = new JobLinkDto();
		card.setSite(site);
		card.setTitle(title);
		card.setLocation(place);
		card.setUrl(url);
		return card;
	}
}
