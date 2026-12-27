package com.wealth.bss.daoimplement;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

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

	private static Post post(ResultSet rs, int row) throws SQLException {
		return new Post(rs.getString("SLUG"), rs.getString("TITLE"), labels(rs.getString("LABELS")), rs.getString("URL"), rs.getString("VIDEO_ID"), rs.getBoolean("VIDEO_TALL"),
				rs.getTimestamp("ONLINE_AT").toInstant(), rs.getString("HTML"));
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
