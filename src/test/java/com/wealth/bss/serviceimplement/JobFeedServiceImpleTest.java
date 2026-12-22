package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthJobDao;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.jobs.JobFeedBatchDto;
import com.wealth.common.model.dto.jobs.JobFeedPostingDto;
import com.wealth.common.model.dto.jobs.JobFeedTargetDto;
import com.wealth.common.model.dto.jobs.JobProfileDto;

class JobFeedServiceImpleTest {

	private static final String KEY = "service-key-for-tests";

	private IfWealthJobDao dao;
	private JobFeedServiceImple service;

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthJobDao.class);
		service = new JobFeedServiceImple(dao, KEY);
	}

	private static JobProfileDto profile(String role, List<String> others, List<String> places) {
		JobProfileDto p = new JobProfileDto();
		p.setTargetRole(role);
		p.setOtherRoles(others);
		p.setLocations(places);
		return p;
	}

	private static JobFeedPostingDto posting(String id, String title, String url) {
		JobFeedPostingDto p = new JobFeedPostingDto();
		p.setSourceId(id);
		p.setTitle(title);
		p.setUrl(url);
		p.setCompany("Acme");
		p.setLocation("Chennai");
		p.setDescription("<p>Build <b>Java</b>   services</p>");
		p.setPostedOn("2026-12-20T08:00:00Z");
		return p;
	}

	private static JobFeedBatchDto batch(JobFeedPostingDto... postings) {
		JobFeedBatchDto b = new JobFeedBatchDto();
		b.setWhat("Java Developer");
		b.setPlace("Chennai");
		b.setPostings(List.of(postings));
		return b;
	}

	@Test
	void aWrongOrMissingKeyIsRefusedBeforeAnythingIsRead() {
		assertThrows(KarthiException.class, () -> service.targets("nope"));
		assertThrows(KarthiException.class, () -> service.targets(null));
		assertThrows(KarthiException.class, () -> service.ingest("nope", batch()));
		assertThrows(KarthiException.class, () -> new JobFeedServiceImple(dao, "").targets(""));
		verify(dao, never()).findAllTargets();
		verify(dao, never()).upsertPosting(any(), any(), any());
	}

	@Test
	void targetsAreDistinctPerTitleAndPlaceAndCapped() {
		when(dao.findAllTargets()).thenReturn(List.of(profile("Java Developer", List.of("Backend Engineer"), List.of("Chennai", "Pune")), profile("java developer", List.of(), List.of("chennai")),
				profile("Analyst", List.of(), List.of())));
		List<JobFeedTargetDto> out = service.targets(KEY);
		assertEquals(5, out.size());
		assertEquals("Analyst", out.get(4).getWhat());
		assertEquals("", out.get(4).getPlace());
		List<JobProfileDto> lots = new ArrayList<>();
		for (int i = 0; i < 60; i++) {
			lots.add(profile("Role " + i, List.of(), List.of()));
		}
		when(dao.findAllTargets()).thenReturn(lots);
		assertEquals(40, service.targets(KEY).size());
	}

	@Test
	void ingestStoresCleanPostingsAndDropsBadOnes() {
		JobFeedPostingDto good = posting("123", "Java Developer", "https://example.test/j/123");
		JobFeedPostingDto http = posting("124", "Java Developer", "http://example.test/j/124");
		JobFeedPostingDto noId = posting(" ", "Java Developer", "https://example.test/j/125");
		JobFeedPostingDto script = posting("126", "Java Developer", "javascript:alert(1)");
		assertEquals(1, service.ingest(KEY, batch(good, http, noId, script)));
		ArgumentCaptor<JobFeedPostingDto> saved = ArgumentCaptor.forClass(JobFeedPostingDto.class);
		verify(dao, times(1)).upsertPosting(eq("Java Developer"), eq("Chennai"), saved.capture());
		assertEquals("Build Java services", saved.getValue().getDescription());
		assertEquals("2026-12-20", saved.getValue().getPostedOn());
		verify(dao).pruneOldPostings();
	}

	@Test
	void aBadBatchIsRefused() {
		assertThrows(KarthiException.class, () -> service.ingest(KEY, null));
		JobFeedBatchDto noWhat = batch();
		noWhat.setWhat(" ");
		assertThrows(KarthiException.class, () -> service.ingest(KEY, noWhat));
		List<JobFeedPostingDto> many = new ArrayList<>();
		for (int i = 0; i < 101; i++) {
			many.add(posting("i" + i, "Java", "https://example.test/" + i));
		}
		JobFeedBatchDto big = batch();
		big.setPostings(many);
		assertThrows(KarthiException.class, () -> service.ingest(KEY, big));
	}
}
