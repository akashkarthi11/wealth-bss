package com.wealth.bss.serviceinterface;

import java.time.Instant;

import com.wealth.common.model.dto.videoideas.VideoChannelConnectDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoChannelsDto;

// A channel's own blog on Blogger: its Google sign-in, the chosen blog, the switch "blog post for each video" and the posts. Admin only.
public interface IfChannelBlogService {

	// A short-lived token for the channel's blog and the blog's id. It stays inside the server: never logged, never returned to a caller.
	record Access(String token, String blogId) {

		@Override
		public String toString() {
			return "Access";
		}
	}

	// Google's page for connecting the blog of one of the user's channels (id and redirectUri); a start not done says why in note.
	VideoChannelConnectDto connectUrl(VideoChannelConnectDto request);

	// Finishes a connect with what Google sent back. Done = savedId is the channel; several blogs in the account = blogs lists them to choose from.
	VideoChannelsDto connectFinish(VideoChannelConnectDto request);

	// With blogId: the posts go to that blog of the connected account. Without: the switch is set as blogOn says.
	VideoChannelsDto set(VideoChannelDto request);

	// The blogs of the connected Google account, asked of Blogger now, in blogs.
	VideoChannelsDto blogs(VideoChannelDto request);

	// The channel's videos on YouTube with the state of each one's post, in blogPosts.
	VideoChannelsDto posts(VideoChannelDto request);

	// Asks Google now whether the kept blog sign-in still works.
	VideoChannelsDto check(VideoChannelDto request);

	// Forgets the blog sign-in and the chosen blog, and switches the posts off. The blog itself is not touched.
	VideoChannelsDto forget(VideoChannelDto request);

	// From the hourly look: each blog sign-in is asked about once a day, and the page views of a blog that is on are counted then.
	void checkDue(Instant now);

	// For the AI calls: null when the channel keeps no working blog sign-in. A passing failure of Google comes as ExternalApiException.
	Access access(String userId, String channelId);
}
