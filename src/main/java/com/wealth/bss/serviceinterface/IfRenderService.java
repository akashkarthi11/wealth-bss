package com.wealth.bss.serviceinterface;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.model.dto.videoideas.AiKeyDto;

// Render laptops: the owner adds and cuts them; a laptop calls with its key to take, send and collect parts of a video.
public interface IfRenderService {

	AiCallResultDto view();

	AiCallResultDto create(AiKeyDto request);

	AiCallResultDto revoke(AiKeyDto request);

	AiCallResultDto remove(AiKeyDto request);

	AiCallResultDto call(AiCallRequestDto request);

	// A piece of a video joined in the app (bytes as base64, and size), for its owner; null when there is none.
	Map<String, Object> videoPiece(String userId, String jobId, long offset) throws IOException;

	// Removes joined videos that are no longer needed, and any of this planned video (may be empty).
	void tidy(String userId, String ideaId) throws IOException;

	// A piece of one shot's clip of an AI job that is open or joined, for its owner; null when there is none.
	Map<String, Object> clipPiece(String userId, String jobId, int part, long offset) throws IOException;

	// Removes the files of an AI job that was stopped.
	void dropFiles(String jobId) throws IOException;

	// Removes one shot's clip, so it can be made again; the joined video goes too.
	void dropClip(String jobId, int part) throws IOException;

	// Joins an AI job when every shot is here; asked after the owner changed the job.
	void joinIfReady(String userId, String jobId);

	// The joined video's file, or null when there is none.
	Path videoFile(String userId, String jobId);
}
