package com.wealth.bss.daoimplement;

import java.util.List;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthMovieDao;
import com.wealth.bss.common.model.entity.WealthMovieEntity;
import com.wealth.bss.query.MovieQueryConstants;

@Repository
public class WealthMovieDaoImple extends WealthBaseDaoImple implements IfWealthMovieDao {

	public WealthMovieDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<WealthMovieEntity> findAll() {
		return jdbcTemplate.query(MovieQueryConstants.FIND_ALL, new BeanPropertyRowMapper<>(WealthMovieEntity.class));
	}

	@Override
	public WealthMovieEntity findById(String id) {
		List<WealthMovieEntity> rows = jdbcTemplate.query(MovieQueryConstants.FIND_BY_ID, new BeanPropertyRowMapper<>(WealthMovieEntity.class), id);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	public long usedBytes() {
		Long used = jdbcTemplate.queryForObject(MovieQueryConstants.USED_BYTES, Long.class);
		return used == null ? 0 : used;
	}

	@Override
	@Transactional
	public boolean archive(String id) {
		return change(MovieQueryConstants.ARCHIVE, id);
	}

	@Override
	@Transactional
	public boolean restore(String id) {
		return change(MovieQueryConstants.RESTORE, id);
	}

	@Override
	@Transactional
	public boolean markDeleted(String id) {
		return change(MovieQueryConstants.MARK_DELETED, id);
	}

	@Override
	public long countUploading() {
		Long count = jdbcTemplate.queryForObject(MovieQueryConstants.COUNT_UPLOADING, Long.class);
		return count == null ? 0 : count;
	}

	@Override
	public long countUploadingBy(String ownerId) {
		Long count = jdbcTemplate.queryForObject(MovieQueryConstants.COUNT_UPLOADING_BY, Long.class, ownerId);
		return count == null ? 0 : count;
	}

	@Override
	public List<WealthMovieEntity> findByOwner(String ownerId) {
		return jdbcTemplate.query(MovieQueryConstants.FIND_BY_OWNER, new BeanPropertyRowMapper<>(WealthMovieEntity.class), ownerId);
	}

	@Override
	@Transactional
	public String insertUploading(String ownerId, String title, String fileName, String contentType, long sizeBytes) {
		setActor((String) null);
		return jdbcTemplate.queryForObject(MovieQueryConstants.INSERT, String.class, ownerId, title, fileName, contentType, sizeBytes);
	}

	@Override
	public void setUploaded(String id, long bytes) {
		jdbcTemplate.update(MovieQueryConstants.SET_UPLOADED, bytes, id);
	}

	@Override
	@Transactional
	public boolean markReady(String id, Integer width, Integer height, String codec) {
		setActor((String) null);
		return jdbcTemplate.update(MovieQueryConstants.MARK_READY, width, height, codec, id) > 0;
	}

	@Override
	@Transactional
	public boolean markFailed(String id, String reason) {
		setActor((String) null);
		return jdbcTemplate.update(MovieQueryConstants.MARK_FAILED, reason, id) > 0;
	}

	@Override
	@Transactional
	public String insertLink(String ownerId, String title, String fileName, String url) {
		setActor((String) null);
		return jdbcTemplate.queryForObject(MovieQueryConstants.INSERT_LINK, String.class, ownerId, title, fileName, url);
	}

	@Override
	@Transactional
	public String insertYoutube(String ownerId, String title, String videoId, String url) {
		setActor((String) null);
		return jdbcTemplate.queryForObject(MovieQueryConstants.INSERT_YOUTUBE, String.class, ownerId, title, videoId, url);
	}

	@Override
	public void setSize(String id, long sizeBytes, long uploadedBytes) {
		jdbcTemplate.update(MovieQueryConstants.SET_SIZE, sizeBytes, uploadedBytes, id);
	}

	@Override
	public void setContentType(String id, String contentType) {
		jdbcTemplate.update(MovieQueryConstants.SET_CONTENT_TYPE, contentType, id);
	}

	@Override
	public boolean isPartyMember(String movieId, String userId) {
		Long count = jdbcTemplate.queryForObject(MovieQueryConstants.IS_MEMBER, Long.class, movieId, userId, userId);
		return count != null && count > 0;
	}

	private boolean change(String sql, String id) {
		setActor((String) null);
		return jdbcTemplate.update(sql, id) > 0;
	}
}
