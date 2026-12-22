package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.wealth.common.model.dto.jobs.JobFeedPostingDto;
import com.wealth.common.model.dto.jobs.JobPostingDto;
import com.wealth.common.model.dto.jobs.JobProfileDto;

class JobMatchScorerTest {

	private static final LocalDate TODAY = LocalDate.of(2026, 12, 22);

	private static JobProfileDto profile() {
		JobProfileDto p = new JobProfileDto();
		p.setTargetRole("Java Developer");
		p.setSkills(List.of("Java", "Kafka", "Docker"));
		p.setLocations(List.of("Chennai"));
		return p;
	}

	private static JobFeedPostingDto posting(String id, String title, String place, String description, String posted) {
		JobFeedPostingDto p = new JobFeedPostingDto();
		p.setId(id);
		p.setTitle(title);
		p.setLocation(place);
		p.setDescription(description);
		p.setPostedOn(posted);
		p.setUrl("https://example.test/" + id);
		return p;
	}

	@Test
	void aFullMatchScoresHighAndOrdersFirst() {
		JobFeedPostingDto best = posting("a", "Senior Java Developer", "Chennai, Tamil Nadu", "Java, Kafka and Docker services", "2026-12-21");
		JobFeedPostingDto weaker = posting("b", "Java Developer", "Pune", "Spring only", "2026-12-01");
		List<JobPostingDto> out = JobMatchScorer.rank(profile(), List.of(weaker, best), TODAY, 40, 30);
		assertEquals(2, out.size());
		assertEquals("a", out.get(0).getId());
		assertEquals(100, out.get(0).getScore());
		assertTrue(out.get(1).getScore() < out.get(0).getScore());
	}

	@Test
	void aTitleThatSharesLessThanHalfTheWordsIsLeftOut() {
		JobFeedPostingDto other = posting("c", "Java Sales Manager", "Chennai", "Java Kafka Docker", "2026-12-21");
		JobFeedPostingDto unrelated = posting("d", "Accountant", "Chennai", "Java Kafka Docker", "2026-12-21");
		assertEquals(1, JobMatchScorer.rank(profile(), List.of(other, unrelated), TODAY, 0, 30).size());
	}

	@Test
	void otherTitlesCountAndNoSkillsOrPlacesAreNeutral() {
		JobProfileDto p = new JobProfileDto();
		p.setTargetRole("Backend Engineer");
		p.setOtherRoles(List.of("Data Analyst"));
		JobFeedPostingDto analyst = posting("e", "Junior Data Analyst", "Anywhere", "", null);
		List<JobPostingDto> out = JobMatchScorer.rank(p, List.of(analyst), TODAY, 0, 30);
		assertEquals(1, out.size());
		assertEquals(75, out.get(0).getScore());
	}

	@Test
	void theMinimumScoreAndTheCapApply() {
		List<JobFeedPostingDto> many = new java.util.ArrayList<>();
		for (int i = 0; i < 5; i++) {
			many.add(posting("p" + i, "Java Developer", "Chennai", "Java", "2026-12-21"));
		}
		assertEquals(3, JobMatchScorer.rank(profile(), many, TODAY, 40, 3).size());
		assertTrue(JobMatchScorer.rank(profile(), many, TODAY, 101, 30).isEmpty());
		assertTrue(JobMatchScorer.rank(null, many, TODAY, 0, 30).isEmpty());
	}

	@Test
	void titleFitIgnoresPunctuationCaseAndStopWords() {
		JobProfileDto p = new JobProfileDto();
		p.setTargetRole("Head of Sales");
		assertEquals(1.0, JobMatchScorer.titleFit(p, "HEAD, Sales (India)"));
	}

	@Test
	void aJobFromTheUsersOwnAlertIsNeverLeftOutAndScoresAtLeastSixty() {
		JobFeedPostingDto alert = posting("z", "Totally different words", "", "", null);
		alert.setSource("naukri-alert");
		List<JobPostingDto> out = JobMatchScorer.rank(profile(), List.of(alert), TODAY, 40, 30);
		assertEquals(1, out.size());
		assertTrue(out.get(0).getScore() >= 60);
		assertEquals("naukri-alert", out.get(0).getSource());
		JobFeedPostingDto feed = posting("y", "Totally different words", "", "", null);
		assertTrue(JobMatchScorer.rank(profile(), List.of(feed), TODAY, 40, 30).isEmpty());
	}
}
