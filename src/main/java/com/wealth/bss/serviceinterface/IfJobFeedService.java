package com.wealth.bss.serviceinterface;

import java.util.List;

import com.wealth.common.model.dto.jobs.JobFeedBatchDto;
import com.wealth.common.model.dto.jobs.JobFeedTargetDto;

// The nightly job feed, driven by the BFF with the shared service key: which searches to run, and the postings each one found.
public interface IfJobFeedService {

	// The distinct title and place pairs of every saved profile, at most 40. SERVICE_KEY_REJECTED for a wrong key.
	List<JobFeedTargetDto> targets(String presentedKey);

	// Stores the postings of one search and drops postings older than 30 days; returns how many were stored. INVALID_REQUEST for a bad batch.
	int ingest(String presentedKey, JobFeedBatchDto batch);
}
