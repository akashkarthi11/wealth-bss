package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.model.dto.videoideas.AiKeyDto;
import com.wealth.common.model.dto.videoideas.AiKeysDto;

// AI access to the video part: the named keys of a user (admins only for now), and the one call an AI makes with a key.
// A key reaches the video part only, never banks, investments or other money data.
public interface IfAiAccessService {

	// The AI access screen: the user's keys.
	AiKeysDto view();

	// Makes a key from name and channelIds (empty = every channel). newKey holds it this one time; a key not made says why in note.
	AiKeysDto create(AiKeyDto request);

	// Cuts the key with this id; it stops working at once.
	AiKeysDto revoke(AiKeyDto request);

	// Deletes the key with this id for good, cut or not, with the log of its calls.
	AiKeysDto remove(AiKeyDto request);

	// The keys and the newest calls; with an id, the calls of that key only.
	AiKeysDto calls(AiKeyDto request);

	// One call of an AI. Never throws for a refusal: the result's code says ok, key_invalid, too_many, channel_refused, unknown_call or refused.
	AiCallResultDto call(AiCallRequestDto request);
}
