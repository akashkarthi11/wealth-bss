package com.wealth.bss.common.model.dao;

import java.time.Instant;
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

	// A channel and its YouTube sign-in as stored (encrypted).
	record Signin(String channelId, String stored) {
	}

	// The stored sign-in of the user's own channel; null when it is not theirs or none is kept.
	String findSignin(String userId, String id);

	// The sign-ins Google accepted last time that were not checked since the time given.
	List<Signin> findSigninsDue(Instant checkedBefore);

	// Saves what a check found (ok or ended) and the time; rights null = keep the saved ones.
	void saveSigninCheck(String id, String status, String rights);

	// A channel whose sign-in has the numbers right: its id, its YouTube id, the stored sign-in (encrypted) and its rights words.
	record NumbersSignin(String channelId, String youtubeChannelId, String stored, String rights) {
	}

	// The accepted sign-ins with the numbers right, of active channels of active users that know their YouTube id.
	List<NumbersSignin> findNumbersSignins();

	// Saves the rights words alone, when a part of the sign-in stopped working; the state and the last check stay.
	void saveSigninRights(String id, String rights);

	// Keeps a new sign-in (encrypted) for the user's own channel as accepted, with its rights and the YouTube id it belongs to.
	// false when the channel is not theirs, already has another YouTube id, or another channel has this one.
	boolean saveConnect(String userId, String id, String youtubeChannelId, String stored, String rights);

	// Forgets the sign-in of the user's own channel; false when there was none.
	boolean clearSignin(String userId, String id);

	// The stored blog sign-in (encrypted) of a channel with the blog chosen for it (null = none chosen).
	record BlogSignin(String channelId, String stored, String blogId, boolean on) {
	}

	// The blog sign-in of the user's own channel; null when it is not theirs or none is kept.
	BlogSignin findBlogSignin(String userId, String id);

	// The blog sign-ins Google accepted last time that were not checked since the time given.
	List<BlogSignin> findBlogSigninsDue(Instant checkedBefore);

	// Saves what a check of the blog sign-in found (ok or ended) and the time.
	void saveBlogSigninCheck(String id, String status);

	// Keeps a new blog sign-in (encrypted) for the user's own channel as accepted; keepBlog false = the chosen blog is forgotten. false when the channel is not theirs.
	boolean saveBlogConnect(String userId, String id, String stored, boolean keepBlog);

	// The blog the channel's posts go to; false when the channel is not theirs or keeps no blog sign-in.
	boolean saveBlog(String userId, String id, String blogId, String url, String name);

	// The switch "blog post for each video" of the user's own channel.
	boolean setBlogOn(String userId, String id, boolean on);

	// Forgets the blog sign-in and the chosen blog of the user's own channel; false when there was none.
	boolean clearBlog(String userId, String id);

	// Whether the channel's kept blog sign-in also reaches Google Search.
	void saveBlogSearch(String id, boolean search);

	// A connected blog whose SEO run is due, with the user it belongs to.
	record BlogSeoDue(String channelId, String userId) {
	}

	// Due: no run yet, the last run before the time given, or a post that went online since.
	List<BlogSeoDue> findBlogSeoDue(Instant ranBefore);

	// Keeps what an SEO run found (JSON) and the time of the run.
	void saveBlogSeo(String id, String json);

	// What hangs on the user's own channel, in this order: ideas, guide versions, upload records, AI keys made only for it, keys shared with
	// other channels, and 1 when it is the oldest channel of all (else 0). null when it is not the user's channel.
	long[] removalLoad(String userId, String id);

	// Removes the user's own channel with all that hangs on it and the AI keys made only for it; keys shared with other channels lose it.
	// One statement, so it is all or nothing. false when the channel was already gone.
	boolean remove(String userId, String id);
}
