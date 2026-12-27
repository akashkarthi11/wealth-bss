package com.wealth.bss.serviceinterface;

import java.util.List;
import java.util.Map;

import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;

// The making and upload calls of an AI key: claim an idea, check the SEO, open the upload, finish, after public.
// The AI access service has already checked the key, the user and the channel, and writes the call log from the result.
public interface IfAiUploadService {

	// channel = the channel named in the call, already checked (the user's own, within the key, not paused); null when none was named.
	record Caller(String keyId, String keyName, String userId, VideoChannelDto channel) {
	}

	boolean handles(String call);

	// Never throws for a refusal: ok false, code "refused" and the reason in note.
	AiCallResultDto handle(Caller caller, AiCallRequestDto request);

	// One entry per call for the start answer: "call", "does", "send", "returns".
	List<Map<String, String>> help();
}
