package com.wealth.bss.common.model.dao;

import java.util.List;

import com.wealth.common.model.dto.jobs.JobFeedPostingDto;
import com.wealth.common.model.dto.jobs.JobProfileDto;

// The Job search answers of one user.
public interface IfWealthJobDao {

	// The saved answers, or null when the user has none.
	JobProfileDto findProfile(String userId);

	void saveProfile(String userId, JobProfileDto profile);

	void deleteProfile(String userId);

	// Every saved profile with only its titles and places filled in.
	List<JobProfileDto> findAllTargets();

	// Saves or refreshes one posting found by the search (what, place); the feed's own id makes it unique.
	void upsertPosting(String what, String place, JobFeedPostingDto posting);

	// Removes postings not refreshed for 30 days.
	void pruneOldPostings();

	// Up to the given number of postings the user has not hidden, newest first.
	List<JobFeedPostingDto> findPostingsForUser(String userId, int limit);

	// Hides one posting for the user; a posting that does not exist is ignored.
	void hidePosting(String userId, String postingId);

	// Saves or refreshes one posting read from the user's own alert email; it is private to that user.
	void upsertAlertPosting(String userId, JobFeedPostingDto posting);

	// Deletes every posting that came from the user's own alert emails.
	void deleteUserPostings(String userId);
}
