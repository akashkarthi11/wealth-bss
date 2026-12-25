package com.wealth.bss.serviceinterface;

import java.util.List;
import java.util.function.BooleanSupplier;

import com.wealth.common.model.dto.admin.IndstocksSaveRequestDto;
import com.wealth.common.model.dto.admin.IndstocksStatusDto;

// The signed-in user's own INDstocks token: save, test, status, remove. Every call is for the caller's own token.
public interface IfIndstocksService extends IfBrokerHoldingsService {

	IndstocksStatusDto status();

	IndstocksStatusDto save(IndstocksSaveRequestDto request);

	IndstocksStatusDto test();

	boolean remove();

	// One task per user: sign in again when the token is from before the last 7 in the morning (automatic sign-in saved), or fetch the holdings when the last fetch is older than the interval.
	List<BooleanSupplier> dueTasks(int intervalMinutes);
}
