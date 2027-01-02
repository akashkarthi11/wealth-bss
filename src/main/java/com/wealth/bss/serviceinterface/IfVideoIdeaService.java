package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaDecisionDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaDto;
import com.wealth.common.model.dto.videoideas.VideoIdeasDto;

// Video ideas for the owner's explainer channel: the AI agent gathers topics from the week's money news, an admin approves or rejects each one. Nothing is built or uploaded from here.
public interface IfVideoIdeaService {

	// One channel's ideas and its last gathering run (channelId = one of the caller's channels; none = the first). Admin only.
	VideoIdeasDto view(String channelId);

	// Starts a gathering run now, behind the request; the view comes back with the run marked as going, or with a note when it cannot start. Admin only.
	VideoIdeasDto gather(String channelId);

	// approve (gives the idea its planned day), reject, reopen or plan (the owner's own day for an approved idea), then the view. Admin only.
	VideoIdeasDto decide(VideoIdeaDecisionDto request);

	// The owner's own idea, straight onto the plan: on the day given, or the next free one. The view carries a note when nothing was saved. Admin only.
	VideoIdeasDto add(VideoIdeaDto request);

	// Call idea-edit: a new title and text (data ideaId, title, angle) for an idea still to decide or planned. ok false with a note when nothing was saved. Admin only.
	AiCallResultDto edit(AiCallRequestDto request);

	// The BFF's tick (shared service key): starts the day's run of every active channel once, from 07:00 India time. How many runs it started.
	int runDue(String serviceKey);
}
