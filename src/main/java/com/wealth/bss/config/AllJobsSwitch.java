package com.wealth.bss.config;

import org.springframework.stereotype.Component;

import com.wealth.common.logger.KarthiLogger;

// The overall jobs switch. Off: the internal job endpoints start nothing, whatever each job's own switch says. wealth_settings keeps it (EnvironmentSettings reads it at boot and saves each change).
@Component
public class AllJobsSwitch {

	private static final KarthiLogger LOGGER = new KarthiLogger(AllJobsSwitch.class);

	private volatile boolean on = true;

	public boolean isOn() {
		return on;
	}

	public void set(boolean next) {
		this.on = next;
		LOGGER.info("All jobs switch set by an admin: " + (next ? "on" : "off"));
	}
}
