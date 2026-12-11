package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.discover2.Discover2ListDto;
import com.wealth.common.model.dto.discover2.Discover2SettingsDto;
import com.wealth.common.model.dto.discover2.Discover2SettingsRequestDto;

// Not public: the interceptor needs a valid token, and the service checks the menu.
@RequestMapping(WealthServiceConstants.DISCOVER2_BASE)
public interface IfDiscover2ServiceContract {

	@PostMapping(WealthServiceConstants.DISCOVER2_LIST)
	ResponseEntity<ApiResponse<Discover2ListDto, Void>> list() throws KarthiException;

	@PostMapping(WealthServiceConstants.DISCOVER2_SETTINGS_GET)
	ResponseEntity<ApiResponse<Discover2SettingsDto, Void>> settingsGet() throws KarthiException;

	@PostMapping(WealthServiceConstants.DISCOVER2_SETTINGS_UPDATE)
	ResponseEntity<ApiResponse<Discover2SettingsDto, Void>> settingsUpdate(@RequestBody Discover2SettingsRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.DISCOVER2_SETTINGS_RESET)
	ResponseEntity<ApiResponse<Discover2SettingsDto, Void>> settingsReset() throws KarthiException;
}
