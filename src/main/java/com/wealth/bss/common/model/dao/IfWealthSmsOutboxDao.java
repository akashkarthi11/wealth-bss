package com.wealth.bss.common.model.dao;

import java.sql.Timestamp;
import java.util.List;

import com.wealth.bss.common.model.entity.WealthSmsOutboxEntity;

public interface IfWealthSmsOutboxDao {

	// Queues a message; returns its id.
	String insert(String userId, String personId, String toNumber, String body, String kind, Timestamp prevRemindedAt);

	// How many messages the user queued since dayStart that are still waiting, being sent or sent (cancelled and failed do not count).
	int countSince(String userId, Timestamp dayStart);

	// How many of the user phones can send SMS, are not off, and reported recently (since the given time, widened to twice the phone check-in interval, at most 150 minutes).
	int countSendingPhones(String userId, Timestamp since);

	// Notes whether the phone app can send SMS (null leaves it unknown).
	void setCanSend(String deviceId, Boolean canSend);

	// Hands up to limit queued messages to the phone, oldest first; two phones never get the same message.
	List<WealthSmsOutboxEntity> take(String userId, String deviceId, int limit);

	// The phone says the message went out. False when it is not that phone's taken message.
	boolean markSent(String userId, String deviceId, String id);

	// The phone says the message failed; the row is returned (person, previous reminder time) so the day can be given back, or null when it is not that phone's taken message.
	WealthSmsOutboxEntity markFailed(String userId, String deviceId, String id, String error);

	// The owner takes a queued message back; the row is returned, or null when it is no longer queued.
	WealthSmsOutboxEntity cancel(String userId, String id);

	// Taken messages the phone did not confirm for too long: the first time they go back to queued, then they fail. Returns the ones that failed.
	List<WealthSmsOutboxEntity> reapStale(String userId, Timestamp before);

	// The newest message of each person with how many of theirs are still waiting.
	List<WealthSmsOutboxEntity> findLatestPerPerson(String userId);

	// Per phone: messages sent since dayStart (queued) and the last send time (sentAt), one row per phone that has sent any (id is the phone).
	List<WealthSmsOutboxEntity> findSendStats(String userId, Timestamp dayStart);
}
