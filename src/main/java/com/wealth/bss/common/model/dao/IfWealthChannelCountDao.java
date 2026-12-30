package com.wealth.bss.common.model.dao;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.wealth.common.model.dto.videoideas.ChannelCountDto;

// The daily totals of a YouTube channel and its blog.
public interface IfWealthChannelCountDao {

	// One source's totals on one day; a null list was not counted that day.
	record Count(String source, LocalDate day, int items, long views, Long likes, Long comments, Long subscribers, Long googleClicks, Long googleShown, List<ChannelCountDto> searches, List<ChannelCountDto> origins,
			Instant countedAt) {
	}

	// The channel's counts since the day given, oldest first.
	List<Count> findSince(String channelId, LocalDate since);

	// The YouTube ids of the channel's uploaded videos whose public time has come.
	List<String> findPublicVideoIds(String channelId);

	// Saves the day's YouTube totals; a later count of the same day replaces the earlier one. Null subscribers = not known this time, the day keeps what it had.
	void saveYoutube(String channelId, LocalDate day, int videos, long views, long likes, long comments, Long subscribers);

	// Saves the day's count of the channel's own blog: posts online and all page views so far.
	void saveBlog(String channelId, LocalDate day, int posts, long views);

	// Puts the search phrases and origins (JSON lists of label and count) on the channel's newest YouTube count; false when it has none yet.
	boolean saveYoutubeLists(String channelId, String searches, String origins);
}
