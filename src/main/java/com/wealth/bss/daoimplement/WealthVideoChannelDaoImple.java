package com.wealth.bss.daoimplement;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.VideoChannelQueryConstants;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.videoideas.ChannelBlogSeoDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;

@Repository
public class WealthVideoChannelDaoImple extends WealthBaseDaoImple implements IfWealthVideoChannelDao {

	private static final ObjectMapper JSON = new ObjectMapper();
	private static final ObjectReader SEO = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false).readerFor(ChannelBlogSeoDto.class);
	private static final TypeReference<List<String>> WORDS = new TypeReference<>() {
	};

	public WealthVideoChannelDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<VideoChannelDto> findByUser(String userId) {
		return jdbcTemplate.query(VideoChannelQueryConstants.FIND_BY_USER, (rs, n) -> channel(rs), userId);
	}

	@Override
	public List<VideoChannelDto> findCards(String userId, LocalDate from) {
		return jdbcTemplate.query(VideoChannelQueryConstants.FIND_CARDS, (rs, n) -> {
			VideoChannelDto channel = channel(rs);
			channel.setIdeasToDecide(rs.getInt("TO_DECIDE"));
			channel.setNextVideoOn(rs.getString("NEXT_ON"));
			channel.setNextVideoAt(rs.getString("NEXT_AT"));
			return channel;
		}, java.sql.Date.valueOf(from), userId);
	}

	@Override
	@Transactional
	public String insert(String userId, VideoChannelDto channel) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.queryForObject(VideoChannelQueryConstants.INSERT, String.class, userId, channel.getTitle(), json(channel.getLanguages()), channel.getTopic(), json(channel.getSearchWords()),
				array(channel.getLongDays()), array(channel.getShortDays()), channel.getLongTime(), channel.getShortTime(), channel.getDescriptionLine(), channel.isCartoon(), countries(channel));
	}

	@Override
	@Transactional
	public boolean update(String userId, VideoChannelDto channel) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(VideoChannelQueryConstants.UPDATE, channel.getTitle(), json(channel.getLanguages()), channel.getTopic(), json(channel.getSearchWords()), array(channel.getLongDays()),
				array(channel.getShortDays()), channel.getLongTime(), channel.getShortTime(), channel.getDescriptionLine(), channel.isActive(), channel.isCartoon(), countries(channel), channel.getId(), userId) == 1;
	}

	// Null when none are given.
	private static String countries(VideoChannelDto channel) {
		return channel.getCountries().isEmpty() ? null : json(channel.getCountries());
	}

	private static String json(List<String> words) {
		try {
			return JSON.writeValueAsString(words);
		} catch (JsonProcessingException e) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
	}

	// [2, 5] as the array text {2,5}.
	static String array(List<Integer> days) {
		return days.stream().map(String::valueOf).collect(Collectors.joining(",", "{", "}"));
	}

	@Override
	public List<VideoChannelDto> findActive() {
		return jdbcTemplate.query(VideoChannelQueryConstants.FIND_ACTIVE, (rs, n) -> channel(rs));
	}

	@Override
	@Transactional
	public void saveYoutubeChannelId(String id, String youtubeChannelId) {
		setActor(WealthServiceConstants.ACTOR_CRON);
		jdbcTemplate.update(VideoChannelQueryConstants.SAVE_YOUTUBE_CHANNEL_ID, youtubeChannelId, id);
	}

	@Override
	public String findSignin(String userId, String id) {
		return jdbcTemplate.query(VideoChannelQueryConstants.FIND_SIGNIN, (rs, n) -> rs.getString("YOUTUBE_SIGNIN_ENC"), id, userId).stream().findFirst().orElse(null);
	}

	@Override
	public List<Signin> findSigninsDue(Instant checkedBefore) {
		return jdbcTemplate.query(VideoChannelQueryConstants.FIND_SIGNINS_DUE, (rs, n) -> new Signin(rs.getString("ID"), rs.getString("YOUTUBE_SIGNIN_ENC")), Timestamp.from(checkedBefore));
	}

	@Override
	@Transactional
	public void saveSigninCheck(String id, String status, String rights) {
		setActor(WealthServiceConstants.ACTOR_CRON);
		jdbcTemplate.update(VideoChannelQueryConstants.SAVE_SIGNIN_CHECK, status, rights, id);
	}

	@Override
	public List<NumbersSignin> findNumbersSignins() {
		return jdbcTemplate.query(VideoChannelQueryConstants.FIND_NUMBERS_SIGNINS,
				(rs, n) -> new NumbersSignin(rs.getString("ID"), rs.getString("YOUTUBE_CHANNEL_ID"), rs.getString("YOUTUBE_SIGNIN_ENC"), rs.getString("YOUTUBE_SIGNIN_RIGHTS")));
	}

	@Override
	@Transactional
	public void saveSigninRights(String id, String rights) {
		setActor(WealthServiceConstants.ACTOR_CRON);
		jdbcTemplate.update(VideoChannelQueryConstants.SAVE_SIGNIN_RIGHTS, rights, id);
	}

	@Override
	@Transactional
	public boolean saveConnect(String userId, String id, String youtubeChannelId, String stored, String rights) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		try {
			return jdbcTemplate.update(VideoChannelQueryConstants.SAVE_CONNECT, youtubeChannelId, stored, rights, id, userId, youtubeChannelId, youtubeChannelId) == 1;
		} catch (DuplicateKeyException e) {
			// Another channel took the same YouTube id in the same moment.
			return false;
		}
	}

	@Override
	@Transactional
	public boolean clearSignin(String userId, String id) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(VideoChannelQueryConstants.CLEAR_SIGNIN, id, userId) == 1;
	}

	@Override
	public BlogSignin findBlogSignin(String userId, String id) {
		return jdbcTemplate.query(VideoChannelQueryConstants.FIND_BLOG_SIGNIN, (rs, n) -> new BlogSignin(id, rs.getString("BLOG_SIGNIN_ENC"), rs.getString("BLOG_ID"), rs.getBoolean("BLOG_ON")), id, userId).stream().findFirst().orElse(null);
	}

	@Override
	public List<BlogSignin> findBlogSigninsDue(Instant checkedBefore) {
		return jdbcTemplate.query(VideoChannelQueryConstants.FIND_BLOG_SIGNINS_DUE, (rs, n) -> new BlogSignin(rs.getString("ID"), rs.getString("BLOG_SIGNIN_ENC"), rs.getString("BLOG_ID"), rs.getBoolean("BLOG_ON")), Timestamp.from(checkedBefore));
	}

	@Override
	@Transactional
	public void saveBlogSigninCheck(String id, String status) {
		setActor(WealthServiceConstants.ACTOR_CRON);
		jdbcTemplate.update(VideoChannelQueryConstants.SAVE_BLOG_SIGNIN_CHECK, status, id);
	}

	@Override
	@Transactional
	public boolean saveBlogConnect(String userId, String id, String stored, boolean keepBlog) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(VideoChannelQueryConstants.SAVE_BLOG_CONNECT, stored, keepBlog, keepBlog, keepBlog, id, userId) == 1;
	}

	@Override
	@Transactional
	public boolean saveBlog(String userId, String id, String blogId, String url, String name) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(VideoChannelQueryConstants.SAVE_BLOG, blogId, url, name, id, userId) == 1;
	}

	@Override
	@Transactional
	public boolean setBlogOn(String userId, String id, boolean on) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(VideoChannelQueryConstants.SET_BLOG_ON, on, id, userId) == 1;
	}

	@Override
	@Transactional
	public boolean clearBlog(String userId, String id) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(VideoChannelQueryConstants.CLEAR_BLOG, id, userId) == 1;
	}

	@Override
	@Transactional
	public void saveBlogSearch(String id, boolean search) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		jdbcTemplate.update(VideoChannelQueryConstants.SAVE_BLOG_SEARCH, search, id);
	}

	@Override
	public List<BlogSeoDue> findBlogSeoDue(Instant ranBefore) {
		return jdbcTemplate.query(VideoChannelQueryConstants.FIND_BLOG_SEO_DUE, (rs, n) -> new BlogSeoDue(rs.getString("ID"), rs.getString("USER_ID")), Timestamp.from(ranBefore));
	}

	@Override
	@Transactional
	public void saveBlogSeo(String id, String json) {
		setActor(WealthServiceConstants.ACTOR_CRON);
		jdbcTemplate.update(VideoChannelQueryConstants.SAVE_BLOG_SEO, json, id);
	}

	@Override
	public long[] removalLoad(String userId, String id) {
		return jdbcTemplate.query(VideoChannelQueryConstants.REMOVAL_LOAD, (rs, row) -> new long[] { rs.getLong("IDEAS"), rs.getLong("GUIDES"), rs.getLong("UPLOADS"),
				rs.getLong("OWN_KEYS"), rs.getLong("SHARED_KEYS"), rs.getLong("OLDEST") }, id, userId).stream().findFirst().orElse(null);
	}

	@Override
	@Transactional
	public boolean remove(String userId, String id) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		Long channels = jdbcTemplate.queryForObject(VideoChannelQueryConstants.REMOVE, (rs, row) -> rs.getLong("CHANNELS"), id, userId);
		return channels != null && channels == 1;
	}

	private static VideoChannelDto channel(ResultSet rs) throws SQLException {
		VideoChannelDto channel = new VideoChannelDto();
		channel.setId(rs.getString("ID"));
		channel.setTitle(rs.getString("TITLE"));
		channel.setYoutubeChannelId(rs.getString("YOUTUBE_CHANNEL_ID"));
		channel.setLanguages(words(rs.getString("LANGUAGES")));
		channel.setTopic(rs.getString("TOPIC"));
		channel.setSearchWords(words(rs.getString("SEARCH_WORDS")));
		channel.setCountries(words(rs.getString("COUNTRIES")));
		channel.setLongDays(days(rs.getString("LONG_DAYS")));
		channel.setShortDays(days(rs.getString("SHORT_DAYS")));
		channel.setLongTime(rs.getString("LONG_TIME"));
		channel.setShortTime(rs.getString("SHORT_TIME"));
		channel.setDescriptionLine(rs.getString("DESCRIPTION_LINE"));
		channel.setActive(rs.getBoolean("ACTIVE"));
		channel.setCartoon(rs.getBoolean("CARTOON"));
		channel.setYoutubeSignin(rs.getString("YOUTUBE_SIGNIN_STATUS"));
		channel.setYoutubeRights(rights(rs.getString("YOUTUBE_SIGNIN_RIGHTS")));
		channel.setYoutubeSigninAt(rs.getString("YOUTUBE_SIGNIN_AT"));
		channel.setYoutubeCheckedAt(rs.getString("YOUTUBE_SIGNIN_CHECKED_AT"));
		channel.setBlogOn(rs.getBoolean("BLOG_ON"));
		channel.setBlogId(rs.getString("BLOG_ID"));
		channel.setBlogUrl(rs.getString("BLOG_URL"));
		channel.setBlogName(rs.getString("BLOG_NAME"));
		channel.setBlogSignin(rs.getString("BLOG_SIGNIN_STATUS"));
		channel.setBlogSigninAt(rs.getString("BLOG_SIGNIN_AT"));
		channel.setBlogCheckedAt(rs.getString("BLOG_SIGNIN_CHECKED_AT"));
		channel.setBlogLaptop(rs.getBoolean("BLOG_LAPTOP"));
		channel.setBlogTopics(words(rs.getString("BLOG_TOPICS")));
		channel.setBlogSearch(rs.getBoolean("BLOG_SEARCH"));
		channel.setBlogSeo(seo(rs.getString("BLOG_SEO")));
		return channel;
	}

	// What the last SEO run kept; null when there was none or it cannot be read.
	static ChannelBlogSeoDto seo(String json) {
		try {
			return json == null || json.isBlank() ? null : SEO.readValue(json);
		} catch (JsonProcessingException e) {
			return null;
		}
	}

	// "upload manage" as a list; nothing kept = empty.
	static List<String> rights(String words) {
		return words == null || words.isBlank() ? new ArrayList<>() : new ArrayList<>(List.of(words.trim().split(" +")));
	}

	// A list that cannot be read counts as empty.
	static List<String> words(String json) {
		try {
			return json == null || json.isBlank() ? new ArrayList<>() : JSON.readValue(json, WORDS);
		} catch (JsonProcessingException e) {
			return new ArrayList<>();
		}
	}

	// "2,5" as weekdays; anything that is not 1 to 7 is left out.
	static List<Integer> days(String joined) {
		List<Integer> days = new ArrayList<>();
		for (String part : joined == null ? new String[0] : joined.split(",")) {
			if (part.trim().matches("[1-7]")) {
				days.add(Integer.valueOf(part.trim()));
			}
		}
		return days;
	}
}
