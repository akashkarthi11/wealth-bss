package com.wealth.bss.common.model.dao;

import java.util.List;

// How and where each planned video is made: the channel's AI video switch and a planned video's choices.
public interface IfWealthVideoMakeDao {

	record Channel(String id, String title, boolean cartoon, boolean aiVideo) {
	}

	// A planned video with its choices, its upload state and its newest render job; times are India time, empty text = none.
	// fps 0 = no rate of its own. characters count only when charactersSet. story is empty without characters. lengthSeconds 0 = as long as the story needs.
	record Video(String id, String channelId, String title, String format, String plannedOn, String makeAs, List<String> filmOn, String filmAt, boolean filmDue, String joinIn, boolean aiMark,
			String uploadState, String jobId, String jobStatus, int parts, long soundBytes, long videoBytes, String joinedAt, String joinNote, int fps, List<String> characters,
			boolean charactersSet, String story, int lengthSeconds) {
	}

	// A character on one channel it is used on. built: a 3D model exists. aiRefs: reference images that guide an AI video.
	record Cast(String id, String name, String channelId, boolean built, int aiRefs) {
	}

	// Parts of one job that a laptop holds in one state; laptop is empty for parts nobody took.
	record Share(String laptop, String state, int parts) {
	}

	List<Channel> findChannels(String userId);

	boolean saveAiVideo(String userId, String channelId, boolean on);

	List<Video> findVideos(String userId);

	// One planned video of this user, or null.
	Video findVideo(String userId, String ideaId);

	// filmAt is India time as yyyy-MM-ddTHH:mm, or null; false when the video is not the user's or no longer planned.
	boolean saveChoices(String userId, String ideaId, String makeAs, List<String> filmOn, String filmAt, String joinIn, boolean aiMark);

	// fps 0 clears the video's own rate; false when the video is not the user's or no longer planned.
	boolean saveFps(String userId, String ideaId, int fps);

	// seconds 0 clears the video's own length; false when the video is not the user's or no longer planned.
	boolean saveLength(String userId, String ideaId, int seconds);

	// set false = the characters are found by name again.
	boolean saveCast(String userId, String ideaId, List<String> characters, boolean set);

	List<Cast> findCast(String userId);

	List<Share> findShares(String jobId);

	// Whether the video is uploaded with YouTube's AI mark.
	boolean aiMark(String ideaId);
}
