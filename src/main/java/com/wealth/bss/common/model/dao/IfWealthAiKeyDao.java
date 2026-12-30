package com.wealth.bss.common.model.dao;

import java.time.Instant;
import java.util.List;

import com.wealth.common.model.dto.videoideas.AiKeyCallDto;
import com.wealth.common.model.dto.videoideas.AiKeyDto;

// The keys AI tools use for the video part, and the log of the calls made with them. Only the SHA-256 of a key is stored.
public interface IfWealthAiKeyDao {

	// A key found by its hash. allChannels = the key works for every channel of the user; else only for channelIds.
	record Key(String id, String userId, String name, boolean allChannels, List<String> channelIds, boolean cut, boolean userActive, String userRole) {
	}

	// The user's keys, those still working first; callsToday counts from `todayStart`.
	List<AiKeyDto> findByUser(String userId, Instant todayStart);

	// A new key of the user; channelIds empty = every channel. Its id.
	String insert(String userId, String name, String keyHash, String hint, List<String> channelIds);

	// Cuts the user's own key; false when it is not theirs or was cut before.
	boolean revoke(String userId, String id);

	// Deletes the user's own key with the log of its calls; false when it is not theirs or is gone.
	boolean remove(String userId, String id);

	// The key with this hash, or null.
	Key findByHash(String keyHash);

	void touch(String id);

	// One line of the log; channelId and ideaId may be null.
	void insertCall(String keyId, String channelId, String ideaId, String call, boolean ok, String note);

	// The newest 200 calls of the user's keys; keyId null = every key.
	List<AiKeyCallDto> findCalls(String userId, String keyId);

	// How often the key did this call, refusals left out, since the time given.
	int countCalls(String keyId, String call, Instant since);

	// Removes log lines older than the time given; how many.
	int deleteCallsBefore(Instant before);
}
