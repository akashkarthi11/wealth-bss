package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.admin.DatabaseCopyJobSettingsDto;

// Service to service, not for users: no token (public in the Interceptor), the caller (the BFF) shows the shared service key (WEALTH_SERVICE_KEY). The BFF's hourly tick for the standby database copy.
@RequestMapping(WealthServiceConstants.INTERNAL_DATABASE_BASE)
public interface IfInternalDatabaseContract {

	// Number of tables copied to the standby, 0 when nothing ran (no standby set, serving from the standby, or a copy already running).
	@PostMapping(WealthServiceConstants.INTERNAL_DATABASE_COPY)
	ResponseEntity<ApiResponse<Integer, Void>> copy(@RequestHeader(value = WealthServiceConstants.HEADER_SERVICE_KEY, required = false) String serviceKey) throws KarthiException;

	// Rows of the AI agent's writes merged from the standby into the main (the BFF calls it every minute).
	@PostMapping(WealthServiceConstants.INTERNAL_DATABASE_PULL_AGENT)
	ResponseEntity<ApiResponse<Integer, Void>> pullAgent(@RequestHeader(value = WealthServiceConstants.HEADER_SERVICE_KEY, required = false) String serviceKey) throws KarthiException;

	// The saved cron for the BFF's copy tick, set on the Environment screen. Blank means no override: the BFF uses its own env cron.
	@PostMapping(WealthServiceConstants.INTERNAL_DATABASE_COPY_CRON)
	ResponseEntity<ApiResponse<DatabaseCopyJobSettingsDto, Void>> copyCron(@RequestHeader(value = WealthServiceConstants.HEADER_SERVICE_KEY, required = false) String serviceKey)
			throws KarthiException;
}
