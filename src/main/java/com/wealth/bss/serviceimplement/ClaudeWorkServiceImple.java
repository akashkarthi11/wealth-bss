package com.wealth.bss.serviceimplement;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthJobQueueDao;
import com.wealth.bss.common.model.entity.WealthJobQueueEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfClaudeWorkService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.claudework.ClaudeWorkAddRequestDto;
import com.wealth.common.model.dto.claudework.ClaudeWorkResultDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class ClaudeWorkServiceImple implements IfClaudeWorkService {

	private static final KarthiLogger LOGGER = new KarthiLogger(ClaudeWorkServiceImple.class);
	private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
	private static final String UNNAMED_AGENT = "agent";
	private static final String NO_USER = "00000000-0000-0000-0000-000000000000";

	private final IfWealthJobQueueDao jobQueueDao;
	private final IfRequestContextService requestContextService;
	private final Clock clock;

	@Autowired
	public ClaudeWorkServiceImple(IfWealthJobQueueDao jobQueueDao, IfRequestContextService requestContextService) {
		this(jobQueueDao, requestContextService, Clock.system(ZONE));
	}

	ClaudeWorkServiceImple(IfWealthJobQueueDao jobQueueDao, IfRequestContextService requestContextService, Clock clock) {
		this.jobQueueDao = jobQueueDao;
		this.requestContextService = requestContextService;
		this.clock = clock;
	}

	@Override
	public ClaudeWorkResultDto list() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_CLAUDE_WORK);
		LOGGER.info(WealthServiceConstants.ENTERING + "claude work list");
		ClaudeWorkResultDto result = new ClaudeWorkResultDto();
		Map<String, Integer> counts = jobQueueDao.countByHandler(WealthServiceConstants.CLAUDE_AGENT_HANDLER);
		result.setPending(counts.getOrDefault("pending", 0));
		result.setRunning(counts.getOrDefault("running", 0));
		result.setStalled(counts.getOrDefault("stalled", 0));
		result.setDone(counts.getOrDefault("done", 0));
		result.setFailed(counts.getOrDefault("failed", 0));
		result.setDoneLast24h(counts.getOrDefault("doneLast24h", 0));
		List<ClaudeWorkResultDto.Item> items = new ArrayList<>();
		List<ClaudeWorkResultDto.Agent> agents = new ArrayList<>();
		for (WealthJobQueueEntity row : jobQueueDao.findByHandler(WealthServiceConstants.CLAUDE_AGENT_HANDLER, WealthServiceConstants.CLAUDE_WORK_LIMIT)) {
			items.add(item(row));
			if ("running".equals(row.getStatus()) && !row.isStalled()) {
				agents.add(agent(row));
			}
		}
		result.setItems(items);
		result.setAgents(agents);
		result.setAgentsWorking((int) agents.stream().map(ClaudeWorkResultDto.Agent::getName).distinct().count());
		return result;
	}

	@Override
	public ClaudeWorkResultDto.Item add(ClaudeWorkAddRequestDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_CLAUDE_WORK);
		String instruction = request == null || request.getInstruction() == null ? "" : request.getInstruction().trim();
		if (instruction.isEmpty() || instruction.length() > WealthServiceConstants.CLAUDE_WORK_INSTRUCTION_MAX) {
			throw new KarthiException(BaseError.CLAUDE_WORK_INVALID);
		}
		Map<String, Integer> counts = jobQueueDao.countByHandler(WealthServiceConstants.CLAUDE_AGENT_HANDLER);
		int open = counts.getOrDefault("pending", 0) + counts.getOrDefault("running", 0) + counts.getOrDefault("stalled", 0);
		if (open >= WealthServiceConstants.CLAUDE_WORK_OPEN_MAX) {
			throw new KarthiException(BaseError.CLAUDE_WORK_QUEUE_FULL);
		}
		String userId = RequestHeaderUtil.getUserId();
		LOGGER.info(WealthServiceConstants.ENTERING + "claude work add");
		String id = jobQueueDao.insertClaudeWork(WealthServiceConstants.CLAUDE_AGENT_HANDLER, instruction, userId == null || userId.isBlank() ? NO_USER : userId);
		return item(jobQueueDao.findById(id));
	}

	private ClaudeWorkResultDto.Item item(WealthJobQueueEntity row) {
		ClaudeWorkResultDto.Item dto = new ClaudeWorkResultDto.Item();
		dto.setId(row.getId());
		dto.setInstruction(cut(row.getInstruction()));
		dto.setRequestedBy(row.getRequestedBy());
		dto.setWorker(row.getWorker());
		dto.setStatus(row.isStalled() ? "stalled" : row.getStatus());
		dto.setAttempts(row.getAttempts());
		dto.setCreatedAt(instant(row.getCreatedAt()));
		dto.setStartedAt(instant(row.getStartedAt()));
		dto.setFinishedAt(instant(row.getFinishedAt()));
		dto.setResult(cut(row.getResultText()));
		dto.setError(cut(row.getError()));
		return dto;
	}

	private ClaudeWorkResultDto.Agent agent(WealthJobQueueEntity row) {
		ClaudeWorkResultDto.Agent dto = new ClaudeWorkResultDto.Agent();
		dto.setName(row.getWorker() == null || row.getWorker().isBlank() ? UNNAMED_AGENT : row.getWorker());
		dto.setItemId(row.getId());
		dto.setInstruction(cut(row.getInstruction()));
		dto.setStartedAt(instant(row.getStartedAt()));
		dto.setRunningSeconds(row.getStartedAt() == null ? 0 : Math.max(0, Duration.between(row.getStartedAt().toInstant(), clock.instant()).getSeconds()));
		return dto;
	}

	private static String instant(Timestamp value) {
		return value == null ? null : value.toInstant().toString();
	}

	private static String cut(String text) {
		if (text == null) {
			return null;
		}
		return text.length() <= WealthServiceConstants.CLAUDE_WORK_TEXT_MAX ? text : text.substring(0, WealthServiceConstants.CLAUDE_WORK_TEXT_MAX) + "…";
	}
}
