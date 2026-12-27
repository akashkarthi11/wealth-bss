package com.wealth.bss.common.model.dao;

import java.time.LocalDate;
import java.util.List;

import com.wealth.common.model.dto.videoideas.VideoChannelDto;

// The YouTube channels of the users. Ideas, runs and counts belong to a channel.
public interface IfWealthVideoChannelDao {

	// The user's channels, oldest first.
	List<VideoChannelDto> findByUser(String userId);

	// As findByUser, each with its ideas still to decide and its next planned video from the day given.
	List<VideoChannelDto> findCards(String userId, LocalDate from);

	// A new channel of the user; its id.
	String insert(String userId, VideoChannelDto channel);

	// Saves the settings and the active mark of the user's own channel; false when it is not theirs.
	boolean update(String userId, VideoChannelDto channel);

	// Every active channel of an active user, oldest first: the daily run and the counts go through them.
	List<VideoChannelDto> findActive();

	// Keeps the id YouTube names for the channel; a channel that has one keeps it.
	void saveYoutubeChannelId(String id, String youtubeChannelId);
}
