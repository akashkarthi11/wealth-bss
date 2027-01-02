package com.wealth.bss.serviceinterface;

import java.util.List;

import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;

// Online graphics (Kaggle) on the Render laptops screen: the owner's key, and the sessions the app starts when video parts wait.
public interface IfRenderCloudService {

	// The owner's calls: view, save, settings, test, stop, remove.
	AiCallResultDto owner(AiCallRequestDto request);

	// The timed check of every key: start a session for waiting parts, and close one that ended.
	void tick();

	// An account as a device a planned video can be ticked for. id is its laptop row, or the account's own id while it has none.
	// online: a session is working now. starts: the app can start one when parts wait.
	record Device(String id, String name, boolean online, boolean starts) {
	}

	List<Device> devices(String userId);

	// Modal as the maker of AI shots. state: ready, starting, working or problem; starts: the app may start it now; note: why not, or what it said last.
	record ShotMaker(String state, boolean starts, String note, long usedCents, long maxCents) {
	}

	// Null when the user has no Modal account.
	ShotMaker shotMaker(String userId);

	// The laptop row that stands for the account among a planned video's ticked devices, made when there is none; null when the id is no account of the user.
	String deviceFor(String userId, String id);
}
