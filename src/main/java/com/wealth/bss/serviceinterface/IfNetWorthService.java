package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.account.NetWorthHistoryDto;
import com.wealth.common.model.dto.account.NetWorthHistoryRequestDto;

public interface IfNetWorthService {

	// The caller's saved days for the range (1M, 3M, 6M, 1Y or ALL), oldest first. INVALID_REQUEST for any other range.
	NetWorthHistoryDto history(NetWorthHistoryRequestDto request);

	// Saves today's net worth (IST) for every user with an active account; a user that fails is skipped and logged. Returns how many were saved.
	int snapshotAll();
}
