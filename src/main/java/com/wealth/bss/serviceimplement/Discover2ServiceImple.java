package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthDiscover2Dao;
import com.wealth.bss.common.model.entity.WealthDiscover2StockEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfDiscover2Service;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.discover2.Discover2ListDto;
import com.wealth.common.model.dto.discover2.Discover2NoteDto;
import com.wealth.common.model.dto.discover2.Discover2SettingsDto;
import com.wealth.common.model.dto.discover2.Discover2SettingsRequestDto;
import com.wealth.common.model.dto.discover2.Discover2StockDto;
import com.wealth.common.model.dto.discover2.Discover2TopDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// AI Discover 2, the screen: the latest ranked list (from the newest finished scan) with the caller's own holdings compared, and where the running scan stands. Reading only.
@Service
public class Discover2ServiceImple implements IfDiscover2Service {

	private static final KarthiLogger LOGGER = new KarthiLogger(Discover2ServiceImple.class);
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private final IfRequestContextService requestContextService;
	private final IfWealthDiscover2Dao dao;
	private final IfWealthConnectionDao connectionDao;

	@Autowired
	public Discover2ServiceImple(IfRequestContextService requestContextService, IfWealthDiscover2Dao dao, IfWealthConnectionDao connectionDao) {
		this.requestContextService = requestContextService;
		this.dao = dao;
		this.connectionDao = connectionDao;
	}

	@Override
	public Discover2ListDto list() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_DISCOVER2);
		String userId = RequestHeaderUtil.getUserId();
		Discover2ListDto result = new Discover2ListDto();
		Map<String, Integer> counts = dao.countByStatus();
		int universe = counts.values().stream().mapToInt(Integer::intValue).sum();
		int researched = counts.getOrDefault("researched", 0);
		int collected = counts.getOrDefault("collected", 0) + counts.getOrDefault("researching", 0) + researched;
		int shortlisted = counts.getOrDefault("shortlisted", 0) + collected + counts.getOrDefault("excluded", 0) + counts.getOrDefault("unavailable", 0);
		result.setUniverse(universe);
		result.setCollected(collected);
		result.setShortlisted(shortlisted);
		result.setResearched(researched);
		result.setAgentReady(connectionDao.findAll().stream().anyMatch(row -> WealthServiceConstants.AI_AGENT_PROVIDER.equals(row.getProvider()) && row.isEnabled() && row.getCredentialEnc() != null));
		Map<String, Object> open = dao.findOpenScan();
		Map<String, Object> done = dao.findLatestDoneScan();
		Map<String, Object> shown = open != null ? open : dao.findLatestScan();
		result.setStatus(shown == null ? "none" : String.valueOf(shown.get("STATUS")));
		result.setNote(note(shown, shortlisted, collected, researched));
		result.setScanId(shown == null ? null : String.valueOf(shown.get("ID")));
		result.setUpdatedAt(done == null || done.get("FINISHED_AT") == null ? null : ((Timestamp) done.get("FINISHED_AT")).toInstant().toString());
		result.setTop(top(done, userId));
		List<Discover2StockDto> shortlist = new ArrayList<>();
		for (WealthDiscover2StockEntity s : dao.findShortlist()) {
			Discover2StockDto dto = new Discover2StockDto();
			dto.setSymbol(s.getSymbol());
			dto.setName(s.getName());
			dto.setSector(s.getIndustry());
			dto.setStatus(s.getStatus());
			dto.setScreenScore(s.getScreenScore());
			dto.setNote(s.getNote());
			shortlist.add(dto);
		}
		result.setShortlist(shortlist);
		return result;
	}

	@Override
	public Discover2SettingsDto settingsGet() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		return settingsInfo();
	}

	@Override
	public Discover2SettingsDto settingsUpdate(Discover2SettingsRequestDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		int size = request == null ? 0 : request.getShortlistSize();
		if (size < WealthServiceConstants.DISCOVER2_SHORTLIST_MIN || size > WealthServiceConstants.DISCOVER2_SHORTLIST_MAX) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		dao.saveSetting(WealthServiceConstants.DISCOVER2_SHORTLIST_KEY, size);
		LOGGER.info("AI Discover 2's shortlist size set: " + size);
		return settingsInfo();
	}

	@Override
	public Discover2SettingsDto settingsReset() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_ENVIRONMENT);
		dao.deleteSetting(WealthServiceConstants.DISCOVER2_SHORTLIST_KEY);
		LOGGER.info("AI Discover 2's shortlist size reset to the deployed one");
		return settingsInfo();
	}

	private Discover2SettingsDto settingsInfo() {
		Integer saved = dao.findSetting(WealthServiceConstants.DISCOVER2_SHORTLIST_KEY);
		Discover2SettingsDto dto = new Discover2SettingsDto();
		dto.setShortlistSize(saved == null ? WealthServiceConstants.DISCOVER2_SHORTLIST_DEFAULT : saved);
		dto.setMinShortlistSize(WealthServiceConstants.DISCOVER2_SHORTLIST_MIN);
		dto.setMaxShortlistSize(WealthServiceConstants.DISCOVER2_SHORTLIST_MAX);
		dto.setDefaultShortlistSize(WealthServiceConstants.DISCOVER2_SHORTLIST_DEFAULT);
		dto.setCustomised(saved != null && saved != WealthServiceConstants.DISCOVER2_SHORTLIST_DEFAULT);
		return dto;
	}

	private static String note(Map<String, Object> scan, int shortlisted, int collected, int researched) {
		if (scan == null) {
			return "The first scan has not started yet.";
		}
		return switch (String.valueOf(scan.get("STATUS"))) {
		case "collecting" -> "Collecting the evidence of the shortlist: " + collected + " of " + shortlisted + " done.";
		case "researching" -> "The nine research roles are going through the shortlist: " + researched + " of " + shortlisted + " done.";
		case "ranking" -> scan.get("NOTE") == null ? "The portfolio manager is ranking the researched shares." : String.valueOf(scan.get("NOTE"));
		case "failed" -> String.valueOf(scan.get("NOTE"));
		default -> scan.get("NOTE") == null ? "" : String.valueOf(scan.get("NOTE"));
		};
	}

	private List<Discover2TopDto> top(Map<String, Object> done, String userId) {
		List<Discover2TopDto> top = new ArrayList<>();
		if (done == null || done.get("TOP") == null) {
			return top;
		}
		JsonNode list;
		try {
			list = MAPPER.readTree(String.valueOf(done.get("TOP")));
		} catch (JsonProcessingException e) {
			LOGGER.warn("The stored AI Discover 2 list could not be read");
			return top;
		}
		for (JsonNode item : list) {
			Discover2TopDto dto = new Discover2TopDto();
			String symbol = item.path("ticker").asText("");
			dto.setRank(item.path("rank").asInt(top.size() + 1));
			dto.setSymbol(symbol);
			dto.setName(item.path("name").asText(symbol));
			dto.setSector(item.path("sector").asText(""));
			dto.setPrice(decimal(item.path("price")));
			dto.setThesis(item.path("thesis").asText(""));
			dto.setFinancialEvidence(strings(item.path("financialEvidence")));
			dto.setRisks(strings(item.path("risks")));
			dto.setNotAvailable(strings(item.path("notAvailable")));
			JsonNode scenario = item.path("scenario");
			dto.setBear(scenario.path("bear").asText(""));
			dto.setBase(scenario.path("base").asText(""));
			dto.setBull(scenario.path("bull").asText(""));
			dto.setAssumptions(scenario.path("assumptions").asText(""));
			dto.setFairValue(decimal(item.path("fairValue")));
			dto.setEntryPrice(decimal(item.path("entryPrice")));
			dto.setScore(decimal(item.path("score")));
			if (userId != null && !userId.isBlank()) {
				dto.setHeld(dao.isHeld(userId, symbol));
				dto.setSameSectorHeld(dto.getSector().isBlank() ? 0 : dao.countSameIndustryHeld(userId, dto.getSector(), symbol));
			}
			List<Discover2NoteDto> notes = new ArrayList<>();
			JsonNode stored = item.path("notes");
			for (Map.Entry<String, String> role : Discover2Roles.LABELS.entrySet()) {
				JsonNode n = stored.path(role.getKey());
				if (n.isMissingNode()) {
					continue;
				}
				Discover2NoteDto note = new Discover2NoteDto();
				note.setRole(role.getKey());
				note.setLabel(role.getValue());
				note.setAvailable(n.path("available").asBoolean(false));
				note.setScore(note.isAvailable() ? n.path("score").asInt(0) : null);
				note.setFinding(n.path("finding").asText(""));
				note.setConcern(n.path("concern").asText(""));
				notes.add(note);
			}
			dto.setNotes(notes);
			top.add(dto);
		}
		return top;
	}

	private static BigDecimal decimal(JsonNode node) {
		return node == null || node.isMissingNode() || node.isNull() || !node.isNumber() ? null : node.decimalValue();
	}

	private static List<String> strings(JsonNode node) {
		List<String> out = new ArrayList<>();
		if (node != null && node.isArray()) {
			node.forEach(n -> out.add(n.asText("")));
		}
		return out;
	}
}
