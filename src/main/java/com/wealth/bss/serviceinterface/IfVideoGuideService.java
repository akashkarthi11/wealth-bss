package com.wealth.bss.serviceinterface;

import java.util.List;

import com.wealth.common.model.dto.videoideas.VideoGuideDto;
import com.wealth.common.model.dto.videoideas.VideoGuidesDto;

// The guides an AI reads for a channel: restrictions, creator, seo, viewer_test and lessons. Saving makes a new version; older ones are kept.
public interface IfVideoGuideService {

	// What adding a lesson did: the new version of the lessons guide, or version null and why not in note.
	record Lesson(Integer version, String note) {
	}

	// The Guides screen, admins only: the guides of the channel asked for (none sent = the first), and the versions of the kind asked for.
	VideoGuidesDto view(VideoGuideDto request);

	// Saves the text as a new version of the kind. A save not done says why in note.
	VideoGuidesDto save(VideoGuideDto request);

	// Puts an older version back: its text is saved as a new version.
	VideoGuidesDto restore(VideoGuideDto request);

	// For an AI key: the four guides in use, in a fixed order. The caller has checked that the channel is the user's.
	// A channel without guides gets them here first: a copy of the user's oldest channel that has some, else the app's starter texts.
	List<VideoGuideDto> current(String userId, String channelId);

	// For an AI key: adds one dated line to the lessons guide as a new version, saved under the key's name.
	Lesson addLesson(String userId, String channelId, String keyName, String text);
}
