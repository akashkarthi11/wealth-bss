package com.wealth.bss.common.model.dao;

import java.util.List;

// The shots of an AI video, and its job: each part of the job is one shot, made as a clip by a laptop.
public interface IfWealthVideoShotDao {

	// A planned video that is still to be made. fps and lengthSeconds 0 = none of its own. language: the channel's first.
	record Idea(String id, String channelId, String title, String story, String format, String makeAs, int fps, int lengthSeconds, boolean voice, List<String> characters, boolean charactersSet,
			String language, String languages, String topic, String channel) {
	}

	// who: at most two character ids. form: which form of the first one. say: the voice's words, may be empty.
	// quality: "high" for a shot that needs the better model, else "low".
	record Shot(int n, int seconds, List<String> who, int form, String action, String say, String quality) {
		public Shot(int n, int seconds, List<String> who, int form, String action, String say) {
			this(n, seconds, who, form, action, say, "low");
		}
	}

	record Job(String id, String status, int parts, int fps, long videoBytes, String joinNote) {
	}

	// One shot of a job. tries: how often it failed. note: the laptop's last word on it.
	record Part(int part, String laptop, String state, long bytes, int tries, String note) {
	}

	record Claimed(String jobId, int part) {
	}

	// kind: the newest job's kind, or empty. failed: shots that wait for the owner. uploadBy: who holds the upload.
	record Brief(String ideaId, int shots, int seconds, boolean voice, String kind, int failed, String uploadNote, String uploadBy, String youtubeId) {
	}

	// One shot's words for the voice. voice: the owner wants a voice.
	record Line(int n, int seconds, String say, boolean voice, String language) {
	}

	record Upload(String state, String keyId, String youtubeId, String note) {
	}

	// "Make by itself" of a planned video: whether it is on, and what its last step said.
	record Auto(boolean on, String note) {
	}

	// A planned video whose next step is due. fails: how many steps in a row did not work.
	record AutoDue(String userId, String ideaId, int fails) {
	}

	// Null when the video is not the user's or no longer planned.
	Idea findIdea(String userId, String ideaId);

	List<Shot> findShots(String ideaId);

	// Puts these shots in place of the old ones; they are numbered from 1 in the order given.
	void saveShots(String ideaId, List<Shot> shots);

	boolean saveVoice(String userId, String ideaId, boolean voice);

	// A new AI job with one part for each shot, or null when the user already has an open job.
	String insertJob(String userId, String ideaId, String title, int parts, int fps);

	// The newest open or joined AI job of a planned video, or null.
	Job findJob(String userId, String ideaId);

	List<Part> findParts(String jobId);

	boolean closeJob(String userId, String jobId);

	// A joined AI video becomes open again; false when it is not joined or another job is open.
	boolean reopenJob(String userId, String jobId);

	// The shot now held by the laptop, or null when none is to be made.
	Claimed claim(String userId, String laptopId);

	boolean progress(String jobId, int part, String laptopId, String note);

	// The shot goes back to waiting and counts one failure more.
	boolean fail(String jobId, int part, String laptopId, String note);

	// The failed shots go out again; how many.
	int retry(String jobId);

	void remake(String jobId, int part);

	// cartoon or ai; cartoon when the job is not found.
	String jobKind(String jobId);

	// The planned video a job is for, or empty.
	String jobIdea(String jobId);

	List<Line> findLines(String jobId);

	List<Brief> findBriefs(String userId);

	void saveUploadNote(String ideaId, String note);

	// The live upload of a planned video, or null.
	Upload findUpload(String ideaId);

	Auto findAuto(String userId, String ideaId);

	// Switching it on or off starts its count and its note afresh.
	boolean saveAuto(String userId, String ideaId, boolean on);

	// At most five planned videos whose last step is five minutes old, every user's.
	List<AutoDue> findAutoDue();

	// What a step ended with. ok clears the failure count; off switches "make by itself" off.
	void autoStep(String ideaId, String note, boolean ok, boolean off);
}
