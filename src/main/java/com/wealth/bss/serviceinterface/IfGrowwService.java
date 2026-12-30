package com.wealth.bss.serviceinterface;

import java.util.List;
import java.util.function.BooleanSupplier;

import com.wealth.common.model.dto.admin.GrowwSaveRequestDto;
import com.wealth.common.model.dto.admin.GrowwStatusDto;

// The signed-in user's own Groww connection: save, test and fetch, status, remove. Every call is for the caller's own details.
public interface IfGrowwService {

	GrowwStatusDto status();

	GrowwStatusDto save(GrowwSaveRequestDto request);

	GrowwStatusDto test();

	boolean remove();

	// One task per user: sign in again when the token is from before the last 6 in the morning (API key and TOTP secret saved), or fetch the holdings when the last fetch is older than the interval.
	List<BooleanSupplier> dueTasks(int intervalMinutes);
}
