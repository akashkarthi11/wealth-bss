package com.wealth.bss.config;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import com.wealth.common.model.dto.jobs.JobFeedPostingDto;
import com.wealth.common.model.dto.jobs.JobPostingDto;
import com.wealth.common.model.dto.jobs.JobProfileDto;

// Scores how well a collected posting fits a user's answers, 0 to 100: title 50, skills 30, place 10, freshness 10. Pure: no database, no AI.
public final class JobMatchScorer {

	private static final int TITLE_POINTS = 50;
	private static final int SKILL_POINTS = 30;
	private static final int PLACE_POINTS = 10;
	private static final int FRESH_POINTS = 10;
	private static final int SKILLS_FOR_FULL = 5;
	private static final int FRESH_DAYS = 7;
	private static final int OLD_DAYS = 14;
	private static final double TITLE_FLOOR = 0.5;
	private static final String ALERT_SUFFIX = "-alert";
	private static final int ALERT_MIN_SCORE = 60;
	private static final Set<String> STOP = Set.of("and", "of", "the", "for", "in", "at", "with", "a");

	private JobMatchScorer() {
	}

	// The best postings for the user, best first; a posting whose title shares less than half the words of any wanted title is left out.
	// A job from the user's own alert email is never left out and scores at least 60: they chose that alert.
	public static List<JobPostingDto> rank(JobProfileDto profile, List<JobFeedPostingDto> postings, LocalDate today, int minScore, int max) {
		List<JobPostingDto> out = new ArrayList<>();
		if (profile == null || profile.getTargetRole() == null) {
			return out;
		}
		for (JobFeedPostingDto p : postings) {
			boolean alert = p.getSource() != null && p.getSource().endsWith(ALERT_SUFFIX);
			double title = titleFit(profile, p.getTitle());
			if (title < TITLE_FLOOR && !alert) {
				continue;
			}
			int score = (int) Math.round(title * TITLE_POINTS) + skills(profile, p) + place(profile, p) + fresh(p, today);
			if (alert) {
				score = Math.max(score, ALERT_MIN_SCORE);
			}
			if (score >= minScore) {
				JobPostingDto view = new JobPostingDto();
				view.setId(p.getId());
				view.setSource(p.getSource());
				view.setTitle(p.getTitle());
				view.setCompany(p.getCompany());
				view.setLocation(p.getLocation());
				view.setPostedOn(p.getPostedOn());
				view.setUrl(p.getUrl());
				view.setScore(Math.min(100, score));
				out.add(view);
			}
		}
		out.sort(Comparator.comparingInt(JobPostingDto::getScore).reversed().thenComparing(JobPostingDto::getPostedOn, Comparator.nullsLast(Comparator.reverseOrder())));
		return out.size() > max ? new ArrayList<>(out.subList(0, max)) : out;
	}

	static double titleFit(JobProfileDto profile, String postingTitle) {
		List<String> wanted = new ArrayList<>();
		wanted.add(profile.getTargetRole());
		if (profile.getOtherRoles() != null) {
			wanted.addAll(profile.getOtherRoles());
		}
		String title = " " + words(postingTitle) + " ";
		double best = 0;
		for (String role : wanted) {
			List<String> tokens = List.of(words(role).split(" "));
			tokens = tokens.stream().filter(t -> !t.isEmpty() && !STOP.contains(t)).toList();
			if (tokens.isEmpty()) {
				continue;
			}
			long hit = tokens.stream().filter(t -> title.contains(" " + t + " ")).count();
			best = Math.max(best, (double) hit / tokens.size());
		}
		return best;
	}

	private static int skills(JobProfileDto profile, JobFeedPostingDto p) {
		List<String> skills = profile.getSkills();
		if (skills == null || skills.isEmpty()) {
			return SKILL_POINTS / 2;
		}
		String text = (p.getTitle() + " " + (p.getDescription() == null ? "" : p.getDescription())).toLowerCase(Locale.ROOT);
		long hit = skills.stream().filter(s -> Pattern.compile("(?<![a-z0-9])" + Pattern.quote(s.toLowerCase(Locale.ROOT)) + "(?![a-z0-9])").matcher(text).find()).count();
		return (int) Math.round(SKILL_POINTS * Math.min(1.0, (double) hit / Math.min(skills.size(), SKILLS_FOR_FULL)));
	}

	private static int place(JobProfileDto profile, JobFeedPostingDto p) {
		List<String> places = profile.getLocations();
		if (places == null || places.isEmpty()) {
			return PLACE_POINTS;
		}
		String where = p.getLocation() == null ? "" : p.getLocation().toLowerCase(Locale.ROOT);
		return places.stream().anyMatch(x -> where.contains(x.toLowerCase(Locale.ROOT))) ? PLACE_POINTS : 0;
	}

	private static int fresh(JobFeedPostingDto p, LocalDate today) {
		try {
			long days = ChronoUnit.DAYS.between(LocalDate.parse(p.getPostedOn()), today);
			return days <= FRESH_DAYS ? FRESH_POINTS : days <= OLD_DAYS ? FRESH_POINTS / 2 : 0;
		} catch (DateTimeParseException | NullPointerException e) {
			return 0;
		}
	}

	private static String words(String text) {
		return text == null ? "" : text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9+#]+", " ").trim();
	}
}
