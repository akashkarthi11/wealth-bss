package com.wealth.bss.common.model.dao;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

// The videos an AI makes with its key: one claim per approved idea, from the claim to the upload and the first comment.
public interface IfWealthVideoUploadDao {

	// A claim as stored. tags, texts: JSON text. session: the upload address, encrypted (null when none is open).
	record Upload(String id, String channelId, String ideaId, String keyId, String keyName, String language, String format, String state, String title, String description, String tags,
			String texts, String thumbnailText, Boolean seoPassed, Instant publishAt, String session, int sessions, String videoId, String commentId, Instant touchedAt) {
	}

	// The texts of an SEO check and what it found; failed = the broken rules as JSON.
	record Check(String title, String description, String tags, String texts, String thumbnailText, boolean passed, String failed) {
	}

	// The idea's claim that is not given up; null when it has none.
	Upload findLive(String ideaId);

	// Claims an approved idea of the channel that has no claim; the claim's id, or null when the idea is not that or is claimed.
	String claim(String channelId, String ideaId, String keyId, String keyName, String language, Instant publishAt);

	// The channel's claims that hold no video yet.
	int countUnfinished(String channelId);

	// The days in India, from `from`, that hold a video of the channel other than this idea's.
	List<LocalDate> findTakenDays(String channelId, String ideaId, LocalDate from);

	void touch(String id);

	// false when the claim is no longer waiting for a check.
	boolean saveCheck(String id, Check check);

	// Keeps the upload address and the public time; false when the claim has no passed check.
	boolean saveSession(String id, String session, Instant publishAt);

	// The claim holds the video and its idea moves to uploaded; false when the claim was not open.
	boolean markUploaded(String id, String videoId);

	// false when the claim was not waiting for its first comment.
	boolean markDone(String id, String commentId);

	// false when the claim already holds a video or was given up.
	boolean release(String id);

	// The channel's claims without a video that nobody touched since the time given, oldest first.
	List<Upload> findStale(String channelId, Instant touchedBefore);
}
