package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthJobDao;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.jobs.JobProfileDto;
import com.wealth.common.model.dto.jobs.JobResumeRequestDto;
import com.wealth.common.model.dto.jobs.JobSearchDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class JobServiceImpleTest {

	private static final String USER = "11111111-1111-1111-1111-111111111111";

	private IfWealthJobDao dao;
	private com.wealth.bss.serviceinterface.IfGmailService gmail;
	private JobServiceImple service;

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthJobDao.class);
		gmail = mock(com.wealth.bss.serviceinterface.IfGmailService.class);
		service = new JobServiceImple(dao, gmail);
		RequestHeaderUtil.setUserId(USER);
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static JobProfileDto input() {
		JobProfileDto p = new JobProfileDto();
		p.setTargetRole("  Java   Developer ");
		p.setOtherRoles(List.of("java developer", "Backend Engineer", " ", "Backend engineer"));
		p.setSkills(List.of("Java", "java", "Kafka"));
		p.setLocations(List.of("Chennai", "Bengaluru"));
		p.setWorkMode("HYBRID");
		p.setExperienceYears(new BigDecimal("6"));
		return p;
	}

	@Test
	void saveCleansAnswersAndBuildsLinks() {
		JobSearchDto out = service.save(input());
		ArgumentCaptor<JobProfileDto> saved = forClass(JobProfileDto.class);
		verify(dao).saveProfile(eq(USER), saved.capture());
		assertEquals("Java Developer", saved.getValue().getTargetRole());
		assertEquals(List.of("Backend Engineer"), saved.getValue().getOtherRoles());
		assertEquals(List.of("Java", "Kafka"), saved.getValue().getSkills());
		assertEquals("hybrid", saved.getValue().getWorkMode());
		assertEquals(8, out.getLinks().size());
	}

	@Test
	void saveRefusesMissingTitleBadModeAndTooManyPlaces() {
		JobProfileDto none = input();
		none.setTargetRole(" ");
		assertThrows(KarthiException.class, () -> service.save(none));
		JobProfileDto mode = input();
		mode.setWorkMode("moon");
		assertThrows(KarthiException.class, () -> service.save(mode));
		JobProfileDto many = input();
		many.setLocations(List.of("a", "b", "c", "d", "e", "f"));
		assertThrows(KarthiException.class, () -> service.save(many));
		JobProfileDto years = input();
		years.setExperienceYears(new BigDecimal("61"));
		assertThrows(KarthiException.class, () -> service.save(years));
		assertThrows(KarthiException.class, () -> service.save(null));
		verify(dao, never()).saveProfile(any(), any());
	}

	@Test
	void getReturnsSavedAnswersWithLinksAndNothingBeforeFirstSave() {
		JobProfileDto p = input();
		p.setTargetRole("Analyst");
		p.setOtherRoles(List.of());
		p.setLocations(List.of());
		when(dao.findProfile(USER)).thenReturn(p);
		assertEquals(2, service.get().getLinks().size());
		when(dao.findProfile(USER)).thenReturn(null);
		JobSearchDto empty = service.get();
		assertTrue(empty.getLinks().isEmpty());
		assertEquals(null, empty.getProfile());
	}

	@Test
	void clearDeletesTheCallersRow() {
		service.clear();
		verify(dao).deleteProfile(USER);
	}

	@Test
	void resumeThatIsEmptyTooBigOrNotAPdfIsRefused() {
		JobResumeRequestDto empty = new JobResumeRequestDto();
		assertThrows(KarthiException.class, () -> service.parseResume(empty));
		assertThrows(KarthiException.class, () -> service.parseResume(null));
		JobResumeRequestDto big = new JobResumeRequestDto();
		big.setContentBase64("A".repeat(3_000_001));
		assertThrows(KarthiException.class, () -> service.parseResume(big));
		JobResumeRequestDto text = new JobResumeRequestDto();
		text.setContentBase64(java.util.Base64.getEncoder().encodeToString("hello".getBytes()));
		assertThrows(KarthiException.class, () -> service.parseResume(text));
		JobResumeRequestDto junk = new JobResumeRequestDto();
		junk.setContentBase64("%%%not base64%%%");
		assertThrows(KarthiException.class, () -> service.parseResume(junk));
	}

	@Test
	void getListsTheCollectedPostingsThatFitAndHideRefusesABadId() {
		JobProfileDto p = input();
		p.setTargetRole("Java Developer");
		p.setOtherRoles(List.of());
		when(dao.findProfile(USER)).thenReturn(p);
		com.wealth.common.model.dto.jobs.JobFeedPostingDto fit = new com.wealth.common.model.dto.jobs.JobFeedPostingDto();
		fit.setId("22222222-2222-2222-2222-222222222222");
		fit.setTitle("Java Developer");
		fit.setLocation("Chennai");
		fit.setDescription("Java Kafka");
		fit.setUrl("https://example.test/1");
		com.wealth.common.model.dto.jobs.JobFeedPostingDto miss = new com.wealth.common.model.dto.jobs.JobFeedPostingDto();
		miss.setId("33333333-3333-3333-3333-333333333333");
		miss.setTitle("Cook");
		miss.setUrl("https://example.test/2");
		when(dao.findPostingsForUser(eq(USER), org.mockito.ArgumentMatchers.anyInt())).thenReturn(List.of(fit, miss));
		JobSearchDto out = service.get();
		assertEquals(1, out.getPostings().size());
		assertEquals(fit.getId(), out.getPostings().get(0).getId());

		com.wealth.common.model.dto.IdRequestDto bad = new com.wealth.common.model.dto.IdRequestDto();
		bad.setId("not-a-uuid");
		assertThrows(KarthiException.class, () -> service.hide(bad));
		assertThrows(KarthiException.class, () -> service.hide(null));
		com.wealth.common.model.dto.IdRequestDto ok = new com.wealth.common.model.dto.IdRequestDto();
		ok.setId(fit.getId());
		service.hide(ok);
		verify(dao).hidePosting(USER, fit.getId());
	}

	@Test
	void alertMailsAreReadStoredPrivatelyAndClearRemovesThem() {
		String html = "<a href=\"https://www.naukri.com/job-listings-java-developer-acme-221225001234?uid=SECRET\">Java Developer</a>";
		when(gmail.readJobAlertMails(eq(USER), org.mockito.ArgumentMatchers.anyInt())).thenReturn(List.of(new com.wealth.bss.config.GmailClient.RawMail("jobmail@naukri.com", "Jobs", html, 1766361600000L),
				new com.wealth.bss.config.GmailClient.RawMail("other@example.com", "Hi", html, 1766361600000L)));
		com.wealth.common.model.dto.jobs.JobAlertResultDto out = service.fetchAlerts();
		assertEquals(2, out.getMails());
		assertEquals(1, out.getJobs());
		ArgumentCaptor<com.wealth.common.model.dto.jobs.JobFeedPostingDto> saved = forClass(com.wealth.common.model.dto.jobs.JobFeedPostingDto.class);
		verify(dao).upsertAlertPosting(eq(USER), saved.capture());
		assertEquals(USER + ":221225001234", saved.getValue().getSourceId());
		assertEquals("https://www.naukri.com/job-listings-java-developer-acme-221225001234", saved.getValue().getUrl());
		service.clear();
		verify(dao).deleteUserPostings(USER);
	}
}
