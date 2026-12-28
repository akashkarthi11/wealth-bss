package com.wealth.bss.common.model.dao;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

// The posts of the Rupee Basics blog, as they were sent with an AI key.
public interface IfWealthBlogPostDao {

	// html is null in the list.
	record Post(String slug, String title, List<String> labels, String url, String videoId, boolean videoTall, Instant onlineAt, String html) {
	}

	// Every post without its text, newest first.
	List<Post> findAll();

	// One post with its text.
	Optional<Post> findOne(String slug);

	// A post without its text, with the size of the text in bytes and its SHA-256 in hex.
	record Listed(Post post, long htmlBytes, String htmlSha256) {
	}

	enum Saved {
		NEW, CHANGED, UNCHANGED
	}

	// Every post for an AI key, newest first.
	List<Listed> findListed();

	int count();

	// Writes the post under its slug; UNCHANGED when every field was already the same.
	Saved save(Post post);

	// False when there is no such post, or it is the last one.
	boolean remove(String slug);

	// The channel the blog belongs to: the oldest one. Null when there is no channel.
	String firstChannelId();
}
