package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthJobQueueDao;
import com.wealth.bss.common.model.entity.WealthJobQueueEntity;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.model.dto.claudework.ClaudeWorkResultDto;

class ClaudeWorkServiceTest {

	private static final Instant NOW = Instant.parse("2026-12-06T07:00:00Z");

	private IfWealthJobQueueDao dao;
	private IfRequestContextService context;
	private ClaudeWorkServiceImple service;

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthJobQueueDao.class);
		context = mock(IfRequestContextService.class);
		service = new ClaudeWorkServiceImple(dao, context, Clock.fixed(NOW, ZoneId.of("Asia/Kolkata")));
	}

	private static WealthJobQueueEntity row(String id, String status, String worker, Instant startedAt, boolean stalled) {
		WealthJobQueueEntity row = new WealthJobQueueEntity();
		row.setId(id);
		row.setStatus(status);
		row.setWorker(worker);
		row.setInstruction("Report the date");
		row.setRequestedBy("admin");
		row.setAttempts(1);
		row.setStalled(stalled);
		row.setCreatedAt(Timestamp.from(NOW.minusSeconds(600)));
		row.setStartedAt(startedAt == null ? null : Timestamp.from(startedAt));
		return row;
	}

	@Test
	void theListChecksTheMenuAndCarriesTheCounts() {
		when(dao.countByHandler("claude_agent")).thenReturn(Map.of("pending", 2, "running", 1, "stalled", 1, "done", 7, "failed", 3, "doneLast24h", 4));
		when(dao.findByHandler("claude_agent", 100)).thenReturn(List.of());

		ClaudeWorkResultDto result = service.list();

		verify(context).requireMenu("settings-claude-work");
		assertEquals(2, result.getPending());
		assertEquals(1, result.getRunning());
		assertEquals(1, result.getStalled());
		assertEquals(7, result.getDone());
		assertEquals(3, result.getFailed());
		assertEquals(4, result.getDoneLast24h());
		assertEquals(0, result.getAgentsWorking());
		assertTrue(result.getItems().isEmpty());
	}

	@Test
	void aRunningItemIsAnAgentAndAStalledOneIsNot() {
		when(dao.countByHandler("claude_agent")).thenReturn(Map.of());
		WealthJobQueueEntity alive = row("a", "running", "pc-claude-1", NOW.minusSeconds(90), false);
		WealthJobQueueEntity gone = row("b", "running", "pc-claude-2", NOW.minusSeconds(4000), true);
		WealthJobQueueEntity waiting = row("c", "pending", null, null, false);
		when(dao.findByHandler("claude_agent", 100)).thenReturn(List.of(alive, gone, waiting));

		ClaudeWorkResultDto result = service.list();

		assertEquals(1, result.getAgentsWorking());
		assertEquals("pc-claude-1", result.getAgents().get(0).getName());
		assertEquals(90, result.getAgents().get(0).getRunningSeconds());
		assertEquals("Report the date", result.getAgents().get(0).getInstruction());
		assertEquals(List.of("running", "stalled", "pending"), result.getItems().stream().map(ClaudeWorkResultDto.Item::getStatus).toList());
		assertNull(result.getItems().get(2).getStartedAt());
	}

	@Test
	void twoItemsOfOneAgentCountAsOneAndAnUnnamedAgentIsCalledAgent() {
		when(dao.countByHandler("claude_agent")).thenReturn(Map.of());
		when(dao.findByHandler("claude_agent", 100)).thenReturn(List.of(row("a", "running", "pc-claude-1", NOW.minusSeconds(5), false), row("b", "running", "pc-claude-1", NOW.minusSeconds(8), false),
				row("c", "running", null, NOW.minusSeconds(3), false)));

		ClaudeWorkResultDto result = service.list();

		assertEquals(3, result.getAgents().size());
		assertEquals(2, result.getAgentsWorking());
		assertEquals("agent", result.getAgents().get(2).getName());
	}

	@Test
	void aLongResultIsCutToTheLimit() {
		when(dao.countByHandler("claude_agent")).thenReturn(Map.of());
		WealthJobQueueEntity done = row("a", "done", "pc-claude-1", NOW.minusSeconds(60), false);
		done.setResultText("x".repeat(2500));
		done.setFinishedAt(Timestamp.from(NOW));
		when(dao.findByHandler("claude_agent", 100)).thenReturn(List.of(done));

		ClaudeWorkResultDto.Item item = service.list().getItems().get(0);

		assertEquals(2001, item.getResult().length());
		assertTrue(item.getResult().endsWith("…"));
		assertEquals("2026-12-06T07:00:00Z", item.getFinishedAt());
	}
}
