package com.wealth.bss.daoimplement;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthDiscover2Dao;
import com.wealth.bss.common.model.entity.WealthDiscover2StockEntity;
import com.wealth.bss.query.Discover2QueryConstants;

@Repository
public class WealthDiscover2DaoImple extends WealthBaseDaoImple implements IfWealthDiscover2Dao {

	public WealthDiscover2DaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	private BeanPropertyRowMapper<WealthDiscover2StockEntity> stockMapper() {
		return new BeanPropertyRowMapper<>(WealthDiscover2StockEntity.class);
	}

	@Override
	@Transactional
	public int saveStocks(List<WealthDiscover2StockEntity> stocks) {
		if (stocks == null || stocks.isEmpty()) {
			return 0;
		}
		List<Object[]> rows = new ArrayList<>();
		for (WealthDiscover2StockEntity s : stocks) {
			rows.add(new Object[] { s.getSymbol(), s.getName(), s.getIndustry(), s.getIsin(), s.getClosePrice(), s.getHigh52w(), s.getLow52w(), s.getTurnoverLacs(), s.getDeliveryPct(), s.getTradedOn(), s.getScreenScore() });
		}
		jdbcTemplate.batchUpdate(Discover2QueryConstants.UPSERT_STOCK, rows);
		return rows.size();
	}

	@Override
	@Transactional
	public void startScan(int shortlistSize, BigDecimal minTurnoverLacs) {
		jdbcTemplate.update(Discover2QueryConstants.UNLIST_REST, minTurnoverLacs, shortlistSize);
		jdbcTemplate.update(Discover2QueryConstants.RESET_FOR_SCAN);
		jdbcTemplate.update(Discover2QueryConstants.SHORTLIST, minTurnoverLacs, shortlistSize);
	}

	private WealthDiscover2StockEntity one(String sql, Object... args) {
		try {
			return jdbcTemplate.queryForObject(sql, stockMapper(), args);
		} catch (EmptyResultDataAccessException e) {
			return null;
		}
	}

	@Override
	public WealthDiscover2StockEntity findNextToCollect() {
		return one(Discover2QueryConstants.FIND_NEXT_TO_COLLECT);
	}

	@Override
	public WealthDiscover2StockEntity findNextToResearch() {
		return one(Discover2QueryConstants.FIND_NEXT_TO_RESEARCH);
	}

	@Override
	public WealthDiscover2StockEntity find(String symbol) {
		return one(Discover2QueryConstants.FIND_ONE, symbol);
	}

	@Override
	public List<WealthDiscover2StockEntity> findByStatus(String status) {
		return jdbcTemplate.query(Discover2QueryConstants.FIND_BY_STATUS, stockMapper(), status);
	}

	@Override
	public List<WealthDiscover2StockEntity> findShortlist() {
		return jdbcTemplate.query(Discover2QueryConstants.FIND_SHORTLIST, stockMapper());
	}

	@Override
	public List<WealthDiscover2StockEntity> findAll() {
		return jdbcTemplate.query(Discover2QueryConstants.FIND_ALL, stockMapper());
	}

	@Override
	public void setStatus(String symbol, String status, String note) {
		jdbcTemplate.update(Discover2QueryConstants.SET_STATUS, status, note, symbol);
	}

	@Override
	public void markCollected(String symbol, String note) {
		jdbcTemplate.update(Discover2QueryConstants.MARK_COLLECTED, note, symbol);
	}

	@Override
	public void bumpAttempts(String symbol, String note) {
		jdbcTemplate.update(Discover2QueryConstants.BUMP_ATTEMPTS, note, symbol);
	}

	@Override
	public void putNote(String symbol, String role, String noteJson) {
		jdbcTemplate.update(Discover2QueryConstants.PUT_NOTE, role, noteJson, symbol);
	}

	@Override
	public void markResearched(String symbol) {
		jdbcTemplate.update(Discover2QueryConstants.MARK_RESEARCHED, symbol);
	}

	@Override
	public String ensureInstrument(String symbol, String name, String isin) {
		return jdbcTemplate.queryForObject(Discover2QueryConstants.ENSURE_INSTRUMENT, String.class, symbol, name, isin);
	}

	@Override
	public Integer findSetting(String key) {
		List<Integer> rows = jdbcTemplate.queryForList(Discover2QueryConstants.FIND_SETTING, Integer.class, key);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	public void saveSetting(String key, int value) {
		jdbcTemplate.update(Discover2QueryConstants.SAVE_SETTING, key, value);
	}

	@Override
	public void deleteSetting(String key) {
		jdbcTemplate.update(Discover2QueryConstants.DELETE_SETTING, key);
	}

	@Override
	public Map<String, Integer> countByStatus() {
		Map<String, Integer> counts = new HashMap<>();
		jdbcTemplate.query(Discover2QueryConstants.COUNT_BY_STATUS, rs -> {
			counts.put(rs.getString(1), rs.getInt(2));
		});
		return counts;
	}

	@Override
	public String insertScan(int universe, int shortlisted, String note) {
		return jdbcTemplate.queryForObject(Discover2QueryConstants.INSERT_SCAN, String.class, universe, shortlisted, note);
	}

	private Map<String, Object> scan(String sql) {
		List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	public Map<String, Object> findOpenScan() {
		return scan(Discover2QueryConstants.FIND_OPEN_SCAN);
	}

	@Override
	public Map<String, Object> findLatestScan() {
		return scan(Discover2QueryConstants.FIND_LATEST_SCAN);
	}

	@Override
	public Map<String, Object> findLatestDoneScan() {
		return scan(Discover2QueryConstants.FIND_LATEST_DONE_SCAN);
	}

	@Override
	public void setScanStatus(String scanId, String status, String note) {
		jdbcTemplate.update(Discover2QueryConstants.SET_SCAN_STATUS, status, note, scanId);
	}

	@Override
	public void finishScan(String scanId, String status, String note, String topJson) {
		jdbcTemplate.update(Discover2QueryConstants.FINISH_SCAN, status, note, topJson, scanId);
	}

	@Override
	public int countSameIndustryHeld(String userId, String industry, String symbol) {
		Integer n = jdbcTemplate.queryForObject(Discover2QueryConstants.COUNT_SAME_INDUSTRY_HELD, Integer.class, userId, industry, symbol);
		return n == null ? 0 : n;
	}

	@Override
	public boolean isHeld(String userId, String symbol) {
		Integer n = jdbcTemplate.queryForObject(Discover2QueryConstants.COUNT_HELD, Integer.class, userId, symbol);
		return n != null && n > 0;
	}
}
