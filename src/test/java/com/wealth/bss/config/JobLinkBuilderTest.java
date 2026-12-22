package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.wealth.common.model.dto.jobs.JobLinkDto;
import com.wealth.common.model.dto.jobs.JobProfileDto;

class JobLinkBuilderTest {

	private static JobProfileDto profile(String role, String... places) {
		JobProfileDto p = new JobProfileDto();
		p.setTargetRole(role);
		p.setLocations(List.of(places));
		p.setWorkMode("any");
		return p;
	}

	@Test
	void naukriLinkHasSlugPlaceAndExperience() {
		JobProfileDto p = profile("Java Developer", "Chennai");
		p.setExperienceYears(new BigDecimal("5.4"));
		List<JobLinkDto> links = JobLinkBuilder.build(p);
		assertEquals(2, links.size());
		assertEquals("naukri", links.get(0).getSite());
		assertEquals("https://www.naukri.com/java-developer-jobs-in-chennai?experience=5", links.get(0).getUrl());
	}

	@Test
	void linkedinLinkIsEncodedAndFollowsWorkMode() {
		JobProfileDto p = profile("C++ Engineer", "New Delhi");
		p.setWorkMode("remote");
		JobLinkDto linkedin = JobLinkBuilder.build(p).get(1);
		assertEquals("https://www.linkedin.com/jobs/search/?keywords=C%2B%2B+Engineer&location=New+Delhi&f_WT=2", linkedin.getUrl());
	}

	@Test
	void noPlaceGivesOneCardPerTitleAndSite() {
		JobProfileDto p = profile("Analyst");
		p.setOtherRoles(List.of("Data Analyst"));
		List<JobLinkDto> links = JobLinkBuilder.build(p);
		assertEquals(4, links.size());
		assertEquals("https://www.naukri.com/analyst-jobs", links.get(0).getUrl());
		assertTrue(links.get(1).getUrl().endsWith("&location=India"));
		assertEquals("Data Analyst", links.get(2).getTitle());
	}

	@Test
	void missingTitleGivesNoLinks() {
		assertTrue(JobLinkBuilder.build(null).isEmpty());
		assertTrue(JobLinkBuilder.build(profile(" ")).isEmpty());
	}

	@Test
	void slugKeepsOnlyWordsAndNeverEmpty() {
		assertEquals("c-developer", JobLinkBuilder.slug("  C# / Developer! "));
		assertEquals("jobs", JobLinkBuilder.slug("***"));
	}
}
