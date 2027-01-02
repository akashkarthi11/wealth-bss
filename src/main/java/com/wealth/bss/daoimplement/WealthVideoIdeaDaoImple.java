package com.wealth.bss.daoimplement;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthVideoIdeaDao;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.VideoIdeaQueryConstants;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.videoideas.VideoIdeaDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaSourceDto;
import com.wealth.common.model.dto.videoideas.VideoIdeaTrendDto;

@Repository
public class WealthVideoIdeaDaoImple extends WealthBaseDaoImple implements IfWealthVideoIdeaDao {

	private static final ObjectMapper JSON = new ObjectMapper();
	private static final TypeReference<List<VideoIdeaSourceDto>> SOURCES = new TypeReference<>() {
	};

	public WealthVideoIdeaDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<VideoIdeaDto> findIdeas(String channelId, LocalDate since, int limit) {
		return jdbcTemplate.query(VideoIdeaQueryConstants.FIND_IDEAS, (rs, n) -> idea(rs), channelId, Date.valueOf(since), limit);
	}

	@Override
	public VideoIdeaDto findIdea(String id) {
		List<VideoIdeaDto> rows = jdbcTemplate.query(VideoIdeaQueryConstants.FIND_IDEA, (rs, n) -> idea(rs), id);
		return rows.isEmpty() ? null : rows.get(0);
	}

	private static VideoIdeaDto idea(ResultSet rs) throws SQLException {
		VideoIdeaDto idea = new VideoIdeaDto();
		idea.setId(rs.getString("ID"));
		idea.setChannelId(rs.getString("CHANNEL_ID"));
		idea.setTitle(rs.getString("TITLE"));
		idea.setAngle(rs.getString("ANGLE"));
		idea.setWhyNow(rs.getString("WHY_NOW"));
		idea.setFormat(rs.getString("FORMAT"));
		idea.setUrgency(rs.getString("URGENCY"));
		idea.setStatus(rs.getString("STATUS"));
		idea.setOrigin(rs.getString("ORIGIN"));
		idea.setFoundOn(rs.getString("FOUND_ON"));
		idea.setPlannedOn(rs.getString("PLANNED_ON"));
		idea.setVideoId(rs.getString("VIDEO_ID"));
		idea.setPublishAt(rs.getString("PUBLISH_AT"));
		try {
			String sources = rs.getString("SOURCES");
			idea.setSources(sources == null ? null : JSON.readValue(sources, SOURCES));
		} catch (JsonProcessingException e) {
			idea.setSources(null);
		}
		try {
			String trend = rs.getString("TREND");
			idea.setTrend(trend == null || trend.isBlank() ? null : JSON.readValue(trend, VideoIdeaTrendDto.class));
		} catch (JsonProcessingException e) {
			idea.setTrend(null);
		}
		return idea;
	}

	@Override
	public List<String> findCoveredTitles(String channelId, LocalDate since, int limit) {
		return jdbcTemplate.queryForList(VideoIdeaQueryConstants.FIND_COVERED_TITLES, String.class, channelId, Date.valueOf(since), limit);
	}

	@Override
	@Transactional
	public void insertIdea(String channelId, VideoIdeaDto idea, LocalDate foundOn) {
		setActor(WealthServiceConstants.ACTOR_CRON);
		String sources;
		String trend;
		try {
			sources = JSON.writeValueAsString(idea.getSources());
			trend = idea.getTrend() == null ? null : JSON.writeValueAsString(idea.getTrend());
		} catch (JsonProcessingException e) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		jdbcTemplate.update(VideoIdeaQueryConstants.INSERT_IDEA, channelId, idea.getTitle(), idea.getAngle(), idea.getWhyNow(), idea.getFormat(), idea.getUrgency(), sources, trend, Date.valueOf(foundOn));
	}

	@Override
	@Transactional
	public void insertOwnIdea(String channelId, String title, String angle, String format, LocalDate foundOn, LocalDate plannedOn) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		jdbcTemplate.update(VideoIdeaQueryConstants.INSERT_OWN_IDEA, channelId, title, angle, format, Date.valueOf(foundOn), plannedOn == null ? null : Date.valueOf(plannedOn));
	}

	@Override
	@Transactional
	public void expireIdeas(String channelId, LocalDate before) {
		setActor(WealthServiceConstants.ACTOR_CRON);
		jdbcTemplate.update(VideoIdeaQueryConstants.EXPIRE_IDEAS, channelId, Date.valueOf(before));
	}

	@Override
	@Transactional
	public boolean decide(String id, String from, String to, LocalDate plannedOn) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(VideoIdeaQueryConstants.DECIDE_IDEA, to, plannedOn == null ? null : Date.valueOf(plannedOn), id, from) == 1;
	}

	@Override
	public boolean editIdea(String id, String title, String angle) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(VideoIdeaQueryConstants.EDIT_IDEA, title, angle, id) == 1;
	}

	@Override
	public List<LocalDate> findPlannedDays(String channelId, LocalDate from) {
		return jdbcTemplate.queryForList(VideoIdeaQueryConstants.FIND_PLANNED_DAYS, String.class, channelId, Date.valueOf(from)).stream().map(LocalDate::parse).toList();
	}

	@Override
	@Transactional
	public String startRun(String channelId, LocalDate day) {
		setActor(WealthServiceConstants.ACTOR_CRON);
		List<String> ids = jdbcTemplate.queryForList(VideoIdeaQueryConstants.START_RUN, String.class, channelId, Date.valueOf(day), channelId);
		return ids.isEmpty() ? null : ids.get(0);
	}

	@Override
	@Transactional
	public void finishRun(String id, String status, int headlines, int kept, String note) {
		setActor(WealthServiceConstants.ACTOR_CRON);
		jdbcTemplate.update(VideoIdeaQueryConstants.FINISH_RUN, status, headlines, kept, note, id);
	}

	@Override
	@Transactional
	public void expireRuns(int seconds, String note) {
		setActor(WealthServiceConstants.ACTOR_CRON);
		jdbcTemplate.update(VideoIdeaQueryConstants.EXPIRE_RUNS, note, seconds);
	}

	@Override
	public Run findLastRun(String channelId) {
		List<Run> rows = jdbcTemplate.query(VideoIdeaQueryConstants.FIND_LAST_RUN,
				(rs, n) -> new Run(rs.getString("STATUS"), rs.getInt("HEADLINES"), rs.getInt("KEPT"), rs.getString("NOTE"), rs.getTimestamp("STARTED_AT").toInstant()), channelId);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	public DayRuns countRunsOn(String channelId, LocalDate day) {
		return jdbcTemplate.queryForObject(VideoIdeaQueryConstants.COUNT_RUNS_ON, (rs, n) -> {
			Timestamp last = rs.getTimestamp("LAST_AT");
			return new DayRuns(rs.getInt("GOOD"), rs.getInt("FAILED"), last == null ? null : last.toInstant());
		}, channelId, Date.valueOf(day));
	}
}
