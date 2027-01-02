package com.wealth.bss.common.model.dao;

import java.util.List;

// Online graphics (Kaggle): a user's keys, one per person's Kaggle account, kept encrypted, and the sessions the app started with each.
public interface IfWealthRenderCloudDao {

	// provider: kaggle or modal. monthMinutes: this calendar month, India time. moneyMax: most dollars a month, Modal only.
	// usedMinutes: the last 7 days. runSeconds: the open session's age, -1 when none. silentSeconds: since its laptop row last called, -1 when never.
	record Cloud(String id, String userId, String account, String keyEnc, String hint, int hoursMax, boolean video, String state, String note, String laptopId, String createdAt,
			long usedMinutes, long runSeconds, long silentSeconds, String person, String provider, int moneyMax, long monthMinutes) {

		// A Kaggle key.
		public Cloud(String id, String userId, String account, String keyEnc, String hint, int hoursMax, boolean video, String state, String note, String laptopId, String createdAt,
				long usedMinutes, long runSeconds, long silentSeconds, String person) {
			this(id, userId, account, keyEnc, hint, hoursMax, video, state, note, laptopId, createdAt, usedMinutes, runSeconds, silentSeconds, person, "kaggle", 0, 0);
		}
	}

	record Run(String startedAt, String endedAt, String why, String card, String endedAs) {
	}

	record Work(String title, int part, int parts) {
	}

	// The user's Kaggle keys, oldest first.
	List<Cloud> findByUser(String userId);

	// The user's Modal worker keys, oldest first.
	List<Cloud> findModal(String userId);

	// One of the user's keys of either service, or null.
	Cloud findOne(String userId, String id);

	// Every active user's key, for the timed check.
	List<Cloud> findAll();

	void insert(String userId, String account, String keyEnc, String hint, int hoursMax, boolean video, String person);

	boolean replace(String userId, String id, String account, String keyEnc, String hint, int hoursMax, boolean video, String person);

	boolean saveSettings(String userId, String id, int hoursMax, boolean video, String person);

	void insertModal(String userId, String account, String keyEnc, String hint, int moneyMax, boolean video);

	boolean replaceModal(String userId, String id, String account, String keyEnc, String hint, int moneyMax, boolean video);

	boolean saveMoney(String userId, String id, int moneyMax, boolean video);

	void saveState(String id, String state, String note);

	// The Kaggle user name the key really belongs to; fails when another of the user's rows has it.
	void saveAccount(String id, String account);

	void saveLaptop(String id, String laptopId);

	boolean delete(String userId, String id);

	// False when a session is already open.
	boolean openRun(String id, String why);

	// The same for a session whose minutes count this many times against the money limit.
	boolean openRun(String id, String why, int costTimes);

	void closeRun(String id, String endedAs, String card);

	Run lastRun(String id);

	// How many parts of the user's open video no laptop took for five minutes.
	int waiting(String userId);

	// Those of them this account may take; laptopId is the account's laptop row, or null when it has none.
	int waitingFor(String userId, String laptopId);

	// Shots of an AI video this account may take and no laptop took.
	int shotsWaiting(String userId, String laptopId);

	// Waiting shots of the user's open AI video that are marked for the better model.
	int hardShotsWaiting(String userId);

	// Gives the laptop row a new key; false when the row is gone.
	boolean newKey(String userId, String laptopId, String name, String keyHash, String hint);

	String laptopHealth(String laptopId);

	// The part the laptop row renders now, or null.
	Work workingOn(String laptopId);

	// How many AI video trials of the user's characters wait for a device.
	int trialsWaiting(String userId);

	// Lets the laptop row take character work (an AI video trial), or not.
	void setDesign(String laptopId, boolean design);

	// True while the laptop row makes an AI video trial.
	boolean trialHeld(String laptopId);

	// Closes a trial the laptop row did not finish: done when a clip arrived, else failed, with the note.
	void closeHeldTrial(String laptopId, String note);
}
