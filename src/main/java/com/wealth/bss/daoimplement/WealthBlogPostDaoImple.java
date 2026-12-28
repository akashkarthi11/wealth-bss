package com.wealth.bss.daoimplement;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthBlogPostDao;
import com.wealth.bss.query.BlogPostQueryConstants;

@Repository
public class WealthBlogPostDaoImple extends WealthBaseDaoImple implements IfWealthBlogPostDao {

	private static final ObjectMapper JSON = new ObjectMapper();
	private static final TypeReference<List<String>> WORDS = new TypeReference<>() {
	};

	public WealthBlogPostDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<Post> findAll() {
		return jdbcTemplate.query(BlogPostQueryConstants.FIND_ALL, WealthBlogPostDaoImple::post);
	}

	@Override
	public Optional<Post> findOne(String slug) {
		return jdbcTemplate.query(BlogPostQueryConstants.FIND_ONE, WealthBlogPostDaoImple::post, slug).stream().findFirst();
	}

	@Override
	public List<Listed> findListed() {
		return jdbcTemplate.query(BlogPostQueryConstants.FIND_LISTED, (rs, row) -> new Listed(post(rs, row, false), rs.getLong("HTML_BYTES"), rs.getString("HTML_SHA256")));
	}

	@Override
	public int count() {
		Integer count = jdbcTemplate.queryForObject(BlogPostQueryConstants.COUNT, Integer.class);
		return count == null ? 0 : count;
	}

	@Override
	@Transactional
	public Saved save(Post post) {
		setActor(WealthVideoUploadDaoImple.ACTOR_AI_KEY);
		List<Boolean> written = jdbcTemplate.query(BlogPostQueryConstants.SAVE, (rs, row) -> rs.getBoolean("INSERTED"), post.slug(), post.title(), json(post.labels()), post.url(), post.videoId(),
				post.videoTall(), Timestamp.from(post.onlineAt()), post.html());
		return written.isEmpty() ? Saved.UNCHANGED : Boolean.TRUE.equals(written.get(0)) ? Saved.NEW : Saved.CHANGED;
	}

	@Override
	@Transactional
	public boolean remove(String slug) {
		setActor(WealthVideoUploadDaoImple.ACTOR_AI_KEY);
		return jdbcTemplate.update(BlogPostQueryConstants.REMOVE, slug) > 0;
	}

	@Override
	public String firstChannelId() {
		return jdbcTemplate.query(BlogPostQueryConstants.FIRST_CHANNEL, (rs, row) -> rs.getString("ID")).stream().filter(id -> id != null).findFirst().orElse(null);
	}

	private static String json(List<String> labels) {
		try {
			return JSON.writeValueAsString(labels == null ? List.of() : labels);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException(e);
		}
	}

	private static Post post(ResultSet rs, int row) throws SQLException {
		return post(rs, row, true);
	}

	private static Post post(ResultSet rs, int row, boolean withHtml) throws SQLException {
		return new Post(rs.getString("SLUG"), rs.getString("TITLE"), labels(rs.getString("LABELS")), rs.getString("URL"), rs.getString("VIDEO_ID"), rs.getBoolean("VIDEO_TALL"),
				rs.getTimestamp("ONLINE_AT").toInstant(), withHtml ? rs.getString("HTML") : null);
	}

	// Topics that cannot be read count as none.
	private static List<String> labels(String json) {
		try {
			return json == null ? List.of() : JSON.readValue(json, WORDS);
		} catch (JsonProcessingException e) {
			return List.of();
		}
	}
}
