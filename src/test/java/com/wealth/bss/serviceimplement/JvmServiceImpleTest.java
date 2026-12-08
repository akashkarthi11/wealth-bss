package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.admin.JvmCompactDto;
import com.wealth.common.model.dto.admin.JvmStatusDto;

class JvmServiceImpleTest {

	@Test
	void statusChecksTheMenuAndFillsTheFigures() {
		IfRequestContextService context = mock(IfRequestContextService.class);
		JvmStatusDto dto = new JvmServiceImple(context).status();
		verify(context).requireMenu(WealthServiceConstants.MENU_SETTINGS_JVM);
		assertTrue(dto.getHeapUsed() > 0);
		assertTrue(dto.getHeapCommitted() >= dto.getHeapUsed());
		assertTrue(dto.getThreads() > 0);
		assertNotNull(dto.getPools());
		assertTrue(dto.getPools().stream().anyMatch(p -> "heap".equals(p.getKind())));
		assertNotNull(dto.getBuffers());
		assertTrue(dto.getTakenAt() > 0);
	}

	@Test
	void statusIsRefusedWithoutTheMenu() {
		IfRequestContextService context = mock(IfRequestContextService.class);
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireMenu(WealthServiceConstants.MENU_SETTINGS_JVM);
		assertThrows(KarthiException.class, () -> new JvmServiceImple(context).status());
	}

	@Test
	void compactChecksTheMenuAndGivesTheFiguresBeforeAndAfter() {
		IfRequestContextService context = mock(IfRequestContextService.class);
		JvmCompactDto result = new JvmServiceImple(context).compact();
		verify(context).requireMenu(WealthServiceConstants.MENU_SETTINGS_JVM);
		assertNotNull(result.getBefore());
		assertNotNull(result.getAfter());
		assertTrue(result.getTookMs() >= 0);
		assertTrue(result.getAfter().getTakenAt() >= result.getBefore().getTakenAt());
		assertTrue(result.getAfter().getGcCount() > result.getBefore().getGcCount());
	}

	@Test
	void compactIsRefusedWithoutTheMenu() {
		IfRequestContextService context = mock(IfRequestContextService.class);
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireMenu(WealthServiceConstants.MENU_SETTINGS_JVM);
		assertThrows(KarthiException.class, () -> new JvmServiceImple(context).compact());
	}

	@Test
	void procKbReadsKilobytesAsBytesAndIgnoresAMissingKey(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("status");
		Files.writeString(file, "Name:\tjava\nVmRSS:\t  2048 kB\nVmSwap:\t     0 kB\n");
		assertEquals(2048L * 1024, JvmServiceImple.procKb(file, "VmRSS:"));
		assertEquals(0L, JvmServiceImple.procKb(file, "VmSwap:"));
		assertNull(JvmServiceImple.procKb(file, "MemTotal:"));
		assertNull(JvmServiceImple.procKb(dir.resolve("missing"), "VmRSS:"));
	}
}
