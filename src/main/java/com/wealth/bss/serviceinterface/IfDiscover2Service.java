package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.discover2.Discover2ListDto;
import com.wealth.common.model.dto.discover2.Discover2SettingsDto;
import com.wealth.common.model.dto.discover2.Discover2SettingsRequestDto;

// AI Discover 2, the screen: any signed-in user with the menu sees where the scan stands and the latest ranked list, with the caller's own holdings compared.
public interface IfDiscover2Service {

	Discover2ListDto list();

	// Admin (menu settings-environment): the shortlist size, saved or the deployed default.
	Discover2SettingsDto settingsGet();

	// Admin: saves the shortlist size (5 to 100); the next scan uses it.
	Discover2SettingsDto settingsUpdate(Discover2SettingsRequestDto request);

	// Admin: back to the deployed default.
	Discover2SettingsDto settingsReset();
}
