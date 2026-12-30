package com.wealth.bss.daoimplement;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthChannelCountDao;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.ChannelCountQueryConstants;
import com.wealth.common.model.dto.videoideas.ChannelCountDto;

@Repository
public class WealthChannelCountDaoImple extends WealthBaseDaoImple implements IfWealthChannelCountDao {

	private static final ObjectMapper JSON = new ObjectMapper();
	private static final TypeReference<List<ChannelCountDto>> LINES = new TypeReference<>() {
	};

	public WealthChannelCountDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<Count> findSince(String channelId, LocalDate since) {
		return jdbcTemplate.query(ChannelCountQueryConstants.FIND_SINCE,
				(rs, n) -> new Count(rs.getString("SOURCE"), LocalDate.parse(rs.getString("DAY")), rs.getInt("ITEMS"), rs.getLong("VIEWS"), rs.getObject("LIKES", Long.class),
						rs.getObject("COMMENTS", Long.class), rs.getObject("SUBSCRIBERS", Long.class), rs.getObject("GOOGLE_CLICKS", Long.class), rs.getObject("GOOGLE_SHOWN", Long.class), lines(rs.getString("SEARCHES")),
						lines(rs.getString("ORIGINS")), rs.getTimestamp("COUNTED_AT").toInstant()),
				channelId, Date.valueOf(since));
	}

	// A list that cannot be read counts as not sent.
	static List<ChannelCountDto> lines(String json) {
		try {
			return json == null ? null : JSON.readValue(json, LINES);
		} catch (JsonProcessingException e) {
			return null;
		}
	}

	@Override
	public List<String> findPublicVideoIds(String channelId) {
		return jdbcTemplate.queryForList(ChannelCountQueryConstants.FIND_PUBLIC_VIDEO_IDS, String.class, channelId);
	}

	@Override
	@Transactional
	public void saveYoutube(String channelId, LocalDate day, int videos, long views, long likes, long comments, Long subscribers) {
		setActor(WealthServiceConstants.ACTOR_CRON);
		jdbcTemplate.update(ChannelCountQueryConstants.SAVE_YOUTUBE, channelId, Date.valueOf(day), videos, views, likes, comments, subscribers);
	}

	@Override
	@Transactional
	public void saveBlog(String channelId, LocalDate day, int posts, long views) {
		setActor(WealthServiceConstants.ACTOR_CRON);
		jdbcTemplate.update(ChannelCountQueryConstants.SAVE_BLOG, channelId, Date.valueOf(day), posts, views);
	}

	@Override
	@Transactional
	public boolean saveYoutubeLists(String channelId, String searches, String origins) {
		setActor(WealthServiceConstants.ACTOR_CRON);
		return jdbcTemplate.update(ChannelCountQueryConstants.SAVE_YOUTUBE_LISTS, searches, origins, channelId, channelId) == 1;
	}
}
