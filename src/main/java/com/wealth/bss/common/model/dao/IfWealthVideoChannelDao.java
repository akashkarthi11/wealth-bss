package com.wealth.bss.common.model.dao;

import java.util.List;

import com.wealth.common.model.dto.videoideas.VideoChannelDto;

// The YouTube channels of the users. Ideas, runs and counts belong to a channel.
public interface IfWealthVideoChannelDao {

	// The user's channels, oldest first.
	List<VideoChannelDto> findByUser(String userId);

	// Every active channel of an active user, oldest first: the daily run and the counts go through them.
	List<VideoChannelDto> findActive();

	// Keeps the id YouTube names for the channel; a channel that has one keeps it.
	void saveYoutubeChannelId(String id, String youtubeChannelId);
}
