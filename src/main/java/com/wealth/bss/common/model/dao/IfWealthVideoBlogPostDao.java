package com.wealth.bss.common.model.dao;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.wealth.bss.common.model.dao.IfWealthBlogPostDao.Post;
import com.wealth.common.model.dto.videoideas.ChannelBlogPostDto;

// The blog posts the app sends to a channel's own blog, one per uploaded video.
public interface IfWealthVideoBlogPostDao {

	String STATE_FAILED = "failed";
	String STATE_CHECKED = "checked";
	String STATE_SENT = "sent";

	// A post as stored. postId without the state sent = a draft on Blogger.
	record Row(String id, String state, String title, List<String> labels, String html, String postId, String url, Instant onlineAt, boolean linkAdded) {
	}

	// A sent post for the Blog screen, with the channel it belongs to.
	record Shown(Post post, String channelId, String channelTitle) {
	}

	// The channel's videos on YouTube, newest first, each with the state of its post.
	List<ChannelBlogPostDto> findForChannel(String channelId);

	Row findByUpload(String uploadId);

	// Keeps the result of a check; false when the post is already on the blog (its row is not replaced).
	boolean saveCheck(String channelId, String uploadId, String state, String title, String labels, String html, String failed);

	// Keeps a new, passed text for a post that is already on the blog.
	boolean saveText(String uploadId, String title, String labels, String html);

	void saveDraft(String id, String postId);

	void saveSent(String id, String postId, String url, String slug, Instant onlineAt);

	void saveLinkAdded(String id);

	int countOnline(String channelId);

	// Every sent post of the user's own channels, newest first, carrying only its first paragraph.
	List<Shown> findShown(String userId);

	Optional<Shown> findShownOne(String userId, String channelId, String slug);

	// The oldest channel of this Wealth, whose blog the laptop writes: its id and title; null when there is no channel.
	String[] firstChannel();
}
