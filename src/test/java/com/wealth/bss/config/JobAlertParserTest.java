package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.wealth.common.model.dto.jobs.JobFeedPostingDto;

// The sample mails are written by hand to the shape described in JobAlertParser, not copied from a real alert.
class JobAlertParserTest {

	private static final long RECEIVED = 1766361600000L;

	private static final String NAUKRI = "<html><body><a href=\"https://www.naukri.com/job-listings-java-developer-acme-chennai-3-to-6-years-221225001234?src=jobalert&amp;uid=SECRET&amp;sid=9\">Java Developer</a>"
			+ "<a href=\"https://www.naukri.com/job-listings-java-developer-acme-chennai-3-to-6-years-221225001234?src=jobalert\">Apply</a>"
			+ "<a href=\"https://www.naukri.com/job-listings-backend-engineer-beta-pune-221225005678\"><img src=\"x.png\"></a>"
			+ "<a href=\"https://www.naukri.com/mnjuser/profile\">Your profile</a><a href=\"http://www.naukri.com/job-listings-x-221225009999\">Insecure</a>"
			+ "<a href=\"https://evil.example.com/job-listings-x-221225009998\">Offsite</a></body></html>";

	@Test
	void naukriMailGivesEachJobOnceWithTheTrackingPartCutOff() {
		List<JobFeedPostingDto> jobs = JobAlertParser.parse("Naukri Jobmail <jobmail@naukri.com>", NAUKRI, RECEIVED);
		assertEquals(2, jobs.size());
		JobFeedPostingDto first = jobs.get(0);
		assertEquals("naukri-alert", first.getSource());
		assertEquals("221225001234", first.getSourceId());
		assertEquals("Java Developer", first.getTitle());
		assertEquals("https://www.naukri.com/job-listings-java-developer-acme-chennai-3-to-6-years-221225001234", first.getUrl());
		assertEquals("2025-12-22", first.getPostedOn());
		assertEquals("Job on Naukri", jobs.get(1).getTitle());
		assertTrue(jobs.stream().noneMatch(j -> j.getUrl().contains("SECRET") || j.getUrl().contains("?")));
	}

	@Test
	void linkedinMailGivesCanonicalJobViewLinks() {
		String html = "<a href=\"https://www.linkedin.com/comm/jobs/view/3912345678/?trackingId=abc&amp;refId=def\">Senior Java Engineer</a><a href=\"https://www.linkedin.com/jobs/view/3912345679\">View job</a>"
				+ "<a href=\"https://www.linkedin.com/in/someone\">A person</a>";
		List<JobFeedPostingDto> jobs = JobAlertParser.parse("LinkedIn Job Alerts <jobalerts-noreply@linkedin.com>", html, RECEIVED);
		assertEquals(2, jobs.size());
		assertEquals("linkedin-alert", jobs.get(0).getSource());
		assertEquals("https://www.linkedin.com/jobs/view/3912345678", jobs.get(0).getUrl());
		assertEquals("Senior Java Engineer", jobs.get(0).getTitle());
		assertEquals("Job on LinkedIn", jobs.get(1).getTitle());
	}

	@Test
	void aMailFromAnotherSenderOrWithoutHtmlGivesNothing() {
		assertTrue(JobAlertParser.parse("Someone <a@example.com>", NAUKRI, RECEIVED).isEmpty());
		assertTrue(JobAlertParser.parse("jobmail@naukri.com", null, RECEIVED).isEmpty());
		assertTrue(JobAlertParser.parse(null, NAUKRI, RECEIVED).isEmpty());
		assertTrue(JobAlertParser.parse("jobmail@naukri.com", "<p>no links</p>", 0).isEmpty());
	}
}
