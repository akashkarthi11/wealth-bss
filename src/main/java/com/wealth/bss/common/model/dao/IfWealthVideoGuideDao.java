package com.wealth.bss.common.model.dao;

import java.util.List;

import com.wealth.common.model.dto.videoideas.VideoGuideDto;

// The guides an AI reads for a channel (restrictions, creator, seo, viewer_test, lessons). Every save is a new version and older ones are kept.
public interface IfWealthVideoGuideDao {

	// The version in use of each kind the channel has, with its text.
	List<VideoGuideDto> findCurrent(String channelId);

	// Every version of one kind, newest first, without the text.
	List<VideoGuideDto> findVersions(String channelId, String kind);

	// One version with its text, or null.
	VideoGuideDto findVersion(String channelId, String kind, int version);

	// Saves the text as the next version of the kind; the version it got.
	int insertNext(String channelId, String kind, String body, String savedBy);

	// Saves the text as version 1 when the channel has no version 1 of the kind yet.
	void insertFirst(String channelId, String kind, String body, String savedBy);

	// The user's oldest other channel that has guides, or null.
	String findSourceChannel(String userId, String channelId);

	// The user's display name; null when none is kept.
	String findUserName(String userId);
}
