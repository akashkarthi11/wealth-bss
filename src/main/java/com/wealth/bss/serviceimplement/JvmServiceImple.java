package com.wealth.bss.serviceimplement;

import java.lang.management.BufferPoolMXBean;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfJvmService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.admin.JvmCompactDto;
import com.wealth.common.model.dto.admin.JvmPoolDto;
import com.wealth.common.model.dto.admin.JvmStatusDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class JvmServiceImple implements IfJvmService {

	private static final KarthiLogger LOGGER = new KarthiLogger(JvmServiceImple.class);
	private static final Path PROC_STATUS = Path.of("/proc/self/status");
	private static final Path PROC_MEMINFO = Path.of("/proc/meminfo");
	private static final long KB = 1024L;

	private final IfRequestContextService requestContextService;

	public JvmServiceImple(IfRequestContextService requestContextService) {
		this.requestContextService = requestContextService;
	}

	@Override
	public JvmStatusDto status() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_JVM);
		return read();
	}

	// One run at a time: a second request waits for the first to finish.
	@Override
	public synchronized JvmCompactDto compact() {
		String methodName = "compact";
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_JVM);
		LOGGER.info(WealthServiceConstants.ENTERING + methodName + " | by=" + RequestHeaderUtil.getUserId());
		JvmCompactDto result = new JvmCompactDto();
		result.setBefore(read());
		long started = System.nanoTime();
		// Asked for on purpose: a full collection packs the heap and lets Java hand unused heap back to the server.
		System.gc();
		result.setTookMs((System.nanoTime() - started) / 1_000_000);
		result.setAfter(read());
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | heapHeldBefore=" + result.getBefore().getHeapCommitted() + " heapHeldAfter="
				+ result.getAfter().getHeapCommitted() + " tookMs=" + result.getTookMs());
		return result;
	}

	private static JvmStatusDto read() {
		JvmStatusDto dto = new JvmStatusDto();
		MemoryUsage heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
		MemoryUsage nonHeap = ManagementFactory.getMemoryMXBean().getNonHeapMemoryUsage();
		dto.setHeapUsed(heap.getUsed());
		dto.setHeapCommitted(heap.getCommitted());
		dto.setHeapMax(heap.getMax());
		dto.setNonHeapUsed(nonHeap.getUsed());
		dto.setNonHeapCommitted(nonHeap.getCommitted());
		dto.setUptimeSeconds(ManagementFactory.getRuntimeMXBean().getUptime() / 1000);
		dto.setThreads(ManagementFactory.getThreadMXBean().getThreadCount());
		dto.setPeakThreads(ManagementFactory.getThreadMXBean().getPeakThreadCount());
		dto.setLoadedClasses(ManagementFactory.getClassLoadingMXBean().getLoadedClassCount());
		long count = 0;
		long time = 0;
		for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
			count += Math.max(0, gc.getCollectionCount());
			time += Math.max(0, gc.getCollectionTime());
		}
		dto.setGcCount(count);
		dto.setGcTimeMs(time);
		dto.setPools(pools());
		dto.setBuffers(buffers());
		dto.setProcessRss(procKb(PROC_STATUS, "VmRSS:"));
		dto.setProcessSwap(procKb(PROC_STATUS, "VmSwap:"));
		dto.setSystemTotal(procKb(PROC_MEMINFO, "MemTotal:"));
		dto.setSystemAvailable(procKb(PROC_MEMINFO, "MemAvailable:"));
		dto.setTakenAt(System.currentTimeMillis());
		return dto;
	}

	private static List<JvmPoolDto> pools() {
		List<JvmPoolDto> result = new ArrayList<>();
		for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
			MemoryUsage usage = pool.getUsage();
			if (usage == null) {
				continue;
			}
			JvmPoolDto row = new JvmPoolDto();
			row.setName(pool.getName());
			row.setKind(pool.getType() == MemoryType.HEAP ? "heap" : "non-heap");
			row.setUsed(usage.getUsed());
			row.setCommitted(usage.getCommitted());
			row.setMax(usage.getMax());
			result.add(row);
		}
		return result;
	}

	// Direct and mapped buffers: memory the heap figures do not show.
	private static List<JvmPoolDto> buffers() {
		List<JvmPoolDto> result = new ArrayList<>();
		for (BufferPoolMXBean pool : ManagementFactory.getPlatformMXBeans(BufferPoolMXBean.class)) {
			JvmPoolDto row = new JvmPoolDto();
			row.setName(pool.getName());
			row.setKind("buffer");
			row.setUsed(pool.getMemoryUsed());
			row.setCommitted(pool.getTotalCapacity());
			row.setMax(-1);
			result.add(row);
		}
		return result;
	}

	// One "Key:   123 kB" line of a /proc file, in bytes. Null when the file or the key is not there (not Linux).
	static Long procKb(Path file, String key) {
		try {
			for (String line : Files.readAllLines(file)) {
				if (line.startsWith(key)) {
					String number = line.substring(key.length()).replaceAll("[^0-9]", "");
					return number.isEmpty() ? null : Long.parseLong(number) * KB;
				}
			}
		} catch (java.io.IOException | RuntimeException e) {
			return null;
		}
		return null;
	}
}
