package com.wealth.bss.daoimplement;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthBlogPostDao.Post;
import com.wealth.bss.common.model.dao.IfWealthVideoBlogPostDao;
import com.wealth.bss.query.VideoBlogPostQueryConstants;
import com.wealth.common.model.dto.videoideas.ChannelBlogPostDto;

@Repository
public class WealthVideoBlogPostDaoImple extends WealthBaseDaoImple implements IfWealthVideoBlogPostDao {

	public WealthVideoBlogPostDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<ChannelBlogPostDto> findForChannel(String channelId) {
		return jdbcTemplate.query(VideoBlogPostQueryConstants.FIND_FOR_CHANNEL, (rs, n) -> {
			ChannelBlogPostDto post = new ChannelBlogPostDto();
			post.setTitle(rs.getString("TITLE"));
			post.setState(rs.getString("STATE"));
			post.setUrl(rs.getString("URL"));
			post.setVideoAt(rs.getString("VIDEO_AT"));
			post.setOnlineAt(rs.getString("ONLINE_AT"));
			post.setOnline(rs.getBoolean("ONLINE"));
			post.setLinkAdded(rs.getBoolean("LINK_ADDED"));
			post.setPoints(rs.getInt("POINTS"));
			return post;
		}, channelId);
	}

	@Override
	public Row findByUpload(String uploadId) {
		return jdbcTemplate.query(VideoBlogPostQueryConstants.FIND_BY_UPLOAD, (rs, n) -> new Row(rs.getString("ID"), rs.getString("STATE"), rs.getString("TITLE"), WealthVideoChannelDaoImple.words(rs.getString("LABELS")), rs.getString("HTML"),
				rs.getString("POST_ID"), rs.getString("URL"), instant(rs.getTimestamp("ONLINE_AT")), rs.getBoolean("LINK_ADDED")), uploadId).stream().findFirst().orElse(null);
	}

	private static Instant instant(Timestamp stamp) {
		return stamp == null ? null : stamp.toInstant();
	}

	@Override
	@Transactional
	public boolean saveCheck(String channelId, String uploadId, String state, String title, String labels, String html, String failed) {
		setActor(WealthVideoUploadDaoImple.ACTOR_AI_KEY);
		return jdbcTemplate.update(VideoBlogPostQueryConstants.SAVE_CHECK, channelId, uploadId, state, title, labels, html, failed) == 1;
	}

	@Override
	@Transactional
	public boolean saveText(String uploadId, String title, String labels, String html) {
		setActor(WealthVideoUploadDaoImple.ACTOR_AI_KEY);
		return jdbcTemplate.update(VideoBlogPostQueryConstants.SAVE_TEXT, title, labels, html, uploadId) == 1;
	}

	@Override
	@Transactional
	public void saveDraft(String id, String postId) {
		setActor(WealthVideoUploadDaoImple.ACTOR_AI_KEY);
		jdbcTemplate.update(VideoBlogPostQueryConstants.SAVE_DRAFT, postId, id);
	}

	@Override
	@Transactional
	public void saveSent(String id, String postId, String url, String slug, Instant onlineAt) {
		setActor(WealthVideoUploadDaoImple.ACTOR_AI_KEY);
		jdbcTemplate.update(VideoBlogPostQueryConstants.SAVE_SENT, postId, url, slug, Timestamp.from(onlineAt), id);
	}

	@Override
	@Transactional
	public void saveLinkAdded(String id) {
		setActor(WealthVideoUploadDaoImple.ACTOR_AI_KEY);
		jdbcTemplate.update(VideoBlogPostQueryConstants.SAVE_LINK_ADDED, id);
	}

	@Override
	public int countOnline(String channelId) {
		Integer count = jdbcTemplate.queryForObject(VideoBlogPostQueryConstants.COUNT_ONLINE, Integer.class, channelId);
		return count == null ? 0 : count;
	}

	@Override
	public List<Shown> findShown(String userId) {
		return jdbcTemplate.query(VideoBlogPostQueryConstants.FIND_SHOWN, (rs, n) -> shown(rs), userId);
	}

	@Override
	public Optional<Shown> findShownOne(String userId, String channelId, String slug) {
		return jdbcTemplate.query(VideoBlogPostQueryConstants.FIND_SHOWN_ONE, (rs, n) -> shown(rs), userId, channelId, slug).stream().findFirst();
	}

	@Override
	public String[] firstChannel() {
		return jdbcTemplate.query(VideoBlogPostQueryConstants.FIRST_CHANNEL, (rs, n) -> new String[] { rs.getString("ID"), rs.getString("TITLE") }).stream().findFirst().orElse(null);
	}

	private static Shown shown(ResultSet rs) throws SQLException {
		return new Shown(new Post(rs.getString("SLUG"), rs.getString("TITLE"), WealthVideoChannelDaoImple.words(rs.getString("LABELS")), rs.getString("URL"), rs.getString("VIDEO_ID"),
				rs.getBoolean("VIDEO_TALL"), rs.getTimestamp("ONLINE_AT").toInstant(), rs.getString("HTML")), rs.getString("CHANNEL_ID"), rs.getString("CHANNEL_TITLE"));
	}
}
