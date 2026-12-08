package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.admin.JvmCompactDto;
import com.wealth.common.model.dto.admin.JvmStatusDto;

// Admin only: needs the Settings > JVM memory menu.
public interface IfJvmService {

	// What the Java process holds now: heap, non-heap, each memory area, threads, garbage collection, and the server's own memory figures.
	JvmStatusDto status();

	// Runs one full garbage collection now and gives the figures before and after it. Only the heap can shrink.
	JvmCompactDto compact();
}
