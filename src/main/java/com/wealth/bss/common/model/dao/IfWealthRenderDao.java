package com.wealth.bss.common.model.dao;

import java.util.List;

// The laptops that help render videos, and the jobs cut into parts. Only the SHA-256 of a laptop's key is stored.
public interface IfWealthRenderDao {

	record Laptop(String id, String name, String hint, String createdAt, String lastUsedAt, String revokedAt, boolean online, String health) {
	}

	record Key(String id, String userId, String name, boolean cut, boolean userActive, String userRole) {
	}

	record Job(String id, String title, int parts, int width, int blur, String status, String ideaId, String joinIn, long soundBytes, long videoBytes, String joinNote) {
	}

	record Part(int part, String laptopId, String laptop, String state, long bytes, String sha256) {
	}

	record Done(String laptopId, String title, int part, int parts, String state, long bytes, String at) {
	}

	List<Laptop> findLaptops(String userId);

	String insertLaptop(String userId, String name, String keyHash, String hint);

	boolean revokeLaptop(String userId, String id);

	// The laptop's unfinished parts go back to waiting; how many.
	int releaseParts(String userId, String laptopId);

	// Removes the laptop for good.
	boolean deleteLaptop(String userId, String id);

	Key findByHash(String keyHash);

	void touch(String id);

	void saveHealth(String id, String health);

	List<Done> findHistory(String userId);

	// The user's one open job, or null.
	Job findOpenJob(String userId);

	List<Part> findParts(String jobId);

	// ideaId is the planned video the job is for, or empty; the job takes that video's pictures a second, else 60.
	String insertJob(String userId, String title, int parts, int width, int blur, String ideaId);

	// Pictures a second of a job; 60 when the job is not found.
	int jobFps(String jobId);

	void saveJobFps(String jobId, int fps);

	// One job of this user, whatever its status, or null.
	Job findJob(String userId, String jobId);

	boolean ownsIdea(String userId, String ideaId);

	void saveSound(String jobId, long bytes);

	// The open job becomes joined; false when it was no longer open.
	boolean saveJoined(String jobId, long bytes);

	void saveJoinNote(String jobId, String note);

	// Ends joined videos that are no longer needed, and any of this planned video (may be empty); the ids ended.
	List<String> closeJoined(String userId, String ideaId);

	// Closes the user's open job with this status; the ids closed.
	List<String> closeOpenJobs(String userId, String status);

	// The part number now held by the laptop, or 0 when there is none to take. anyRate: its program films other rates than 60.
	int claim(String userId, String laptopId, boolean anyRate);

	boolean holds(String jobId, int part, String laptopId);

	void beat(String jobId, int part, String laptopId, long bytes);

	void sent(String jobId, int part, String laptopId, String sha256, long bytes);
}
