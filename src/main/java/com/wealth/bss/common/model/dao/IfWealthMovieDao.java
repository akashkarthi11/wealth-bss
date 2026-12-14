package com.wealth.bss.common.model.dao;

import java.util.List;

import com.wealth.bss.common.model.entity.WealthMovieEntity;

public interface IfWealthMovieDao {

	// Every movie that is not deleted, newest first.
	List<WealthMovieEntity> findAll();

	// One movie by id, or null.
	WealthMovieEntity findById(String id);

	// Bytes held by movies that still have a file (uploading, ready, archived).
	long usedBytes();

	// Ready to archived; false when the movie was not ready.
	boolean archive(String id);

	// Archived to ready; false when the movie was not archived.
	boolean restore(String id);

	// Marks a ready, archived or failed movie deleted; false when it was in another state.
	boolean markDeleted(String id);

	// How many movies are being uploaded right now.
	long countUploading();

	// How many movies this user has being uploaded right now.
	long countUploadingBy(String ownerId);

	// The movies one user owns (not deleted), newest first.
	List<WealthMovieEntity> findByOwner(String ownerId);

	// Adds a movie in the uploading state for the signed-in user; returns its new id.
	String insertUploading(String ownerId, String title, String fileName, String contentType, long sizeBytes);

	// Records how many bytes of an uploading movie are on the disk.
	void setUploaded(String id, long bytes);

	// Uploading to ready, with what the file showed (width, height and codec may be empty).
	boolean markReady(String id, Integer width, Integer height, String codec);

	// Uploading to failed, with the reason shown in the list.
	boolean markFailed(String id, String reason);

	// Adds a movie fetched from a link, in the uploading state; returns its new id.
	String insertLink(String ownerId, String title, String fileName, String url);

	// Adds a YouTube video as a ready movie with no file; the video id is kept in the file name; returns its new id.
	String insertYoutube(String ownerId, String title, String videoId, String url);

	// Records the real size once a link download knows it (size and bytes saved).
	void setSize(String id, long sizeBytes, long uploadedBytes);

	void setContentType(String id, String contentType);

	// True when the user is on the allow-list of an open party that plays this movie.
	boolean isPartyMember(String movieId, String userId);
}
