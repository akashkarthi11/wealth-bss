package com.wealth.bss.common.model.dao;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

// The posts of the Rupee Basics blog, as the owner's laptop sent them.
public interface IfWealthBlogPostDao {

	// html is null in the list.
	record Post(String slug, String title, List<String> labels, String url, String videoId, boolean videoTall, Instant onlineAt, String html) {
	}

	// Every post without its text, newest first.
	List<Post> findAll();

	// One post with its text.
	Optional<Post> findOne(String slug);
}
