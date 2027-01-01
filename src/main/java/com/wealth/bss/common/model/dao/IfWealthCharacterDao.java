package com.wealth.bss.common.model.dao;

import java.util.List;

// The characters a designer laptop builds: what was asked, each version and its files.
public interface IfWealthCharacterDao {

	record Jobs(String laptopId, boolean render, boolean design) {
	}

	record Character(String id, String name, String details) {
	}

	record Version(String characterId, int version, String state, String changes, String note, String progress, String laptop, String at) {
	}

	record FileInfo(String characterId, int version, String kind, String mime, int size) {
	}

	record Piece(String mime, int size, byte[] bytes) {
	}

	record Link(String characterId, String channelId) {
	}

	record Motion(String id, String name, int size) {
	}

	record Model(String characterId, int form, String name, int size, String madeWith, String credit, String at) {
	}

	// Complete models only.
	List<Model> findModels(String userId);

	// Replaces the form's model with the first part of a new one.
	void startModel(String characterId, int form, String name, int size, String madeWith, String credit, byte[] bytes);

	boolean addModelPart(String characterId, int form, int part, int size, long at, byte[] bytes);

	boolean deleteModel(String characterId, int form);

	boolean setModelMade(String characterId, int form, String madeWith, String credit);

	byte[] modelPart(String characterId, int form, int part);

	List<Motion> findMotions(String userId);

	// A new file, or one of the same name started again.
	void saveMotion(String userId, String name, int size, byte[] bytes);

	boolean appendMotion(String userId, String name, int size, long at, byte[] bytes);

	boolean deleteMotion(String userId, String motionId);

	Piece readMotion(String userId, String motionId, long from, int length);

	List<Jobs> findJobs(String userId);

	// Which channels use which character.
	List<Link> findChannels(String userId);

	// Only the user's own character and channel are ever linked or unlinked.
	void setChannel(String userId, String characterId, String channelId, boolean on);

	boolean setJobs(String userId, String laptopId, boolean render, boolean design);

	List<Character> findCharacters(String userId);

	List<Version> findVersions(String userId);

	List<FileInfo> findFiles(String userId);

	String insertCharacter(String userId, String name, String details, String laptopId);

	void updateDetails(String userId, String characterId, String details);

	void updateCharacter(String userId, String characterId, String name, String details);

	// One of the owner's reference images, such as "ref2".
	boolean deleteReference(String userId, String characterId, String kind);

	// Reference images that do not guide an AI video, each as "<character id>:<kind>".
	List<String> findAiOff(String userId);

	// Whether one reference image guides an AI video; false when there is no such image.
	boolean saveForAi(String userId, String characterId, String kind, boolean on);

	void insertVersion(String characterId, int version, String state, String changes);

	boolean move(String userId, String characterId, int version, String from, String to);

	boolean takeBack(String userId, String characterId);

	int release(String userId, String laptopId);

	boolean delete(String userId, String characterId);

	// "characterId:version" now held by the laptop, or null when nothing is waiting.
	String claim(String userId, String laptopId);

	boolean holds(String characterId, int version, String laptopId);

	void progress(String characterId, int version, String laptopId, String text);

	boolean finish(String characterId, int version, String laptopId, String note);

	void saveFile(String characterId, int version, String kind, String mime, byte[] bytes);

	boolean appendFile(String characterId, int version, String kind, long at, byte[] bytes);

	long fileSize(String characterId, int version, String kind);

	// A piece of one file of this user's character, or null.
	Piece readFile(String userId, String characterId, int version, String kind, long from, int length);

	// An AI video trial of a character. result is the JSON the laptop measured; clips are the numbers of the clips that arrived.
	record Trial(String characterId, String state, String progress, String note, String result, String laptop, String at, List<Integer> clips) {
	}

	List<Trial> findTrials(String userId);

	// A fresh waiting trial, its old clips gone; false when the character is not the user's or a laptop is making its trial.
	boolean startTrial(String userId, String characterId);

	boolean dropTrial(String userId, String characterId);

	// The character whose trial this laptop now makes, or null when none waits.
	String claimTrial(String userId, String laptopId);

	boolean holdsTrial(String characterId, String laptopId);

	void trialProgress(String characterId, String laptopId, String progress);

	boolean finishTrial(String characterId, String laptopId, String state, String note, String result);

	// A waiting trial of this user's character, taken by an outside service and not a laptop; false when none waits.
	boolean claimServiceTrial(String userId, String characterId, String progress);

	void serviceTrialProgress(String characterId, String progress);

	boolean finishServiceTrial(String characterId, String state, String note, String result);

	void saveTrialClip(String characterId, int n, byte[] bytes);

	boolean appendTrialClip(String characterId, int n, long at, byte[] bytes);

	long trialClipSize(String characterId, int n);

	// A piece of one trial clip of this user's character, or null.
	Piece readTrialClip(String userId, String characterId, int n, long from, int length);
}
